#!/usr/bin/env python3
"""Build the GuabItems resource pack from real product photos.

Most beer photos are front-of-pack images from Open Food Facts
(https://world.openfoodfacts.org, CC BY-SA 3.0, contributed by its
photographers). Baileys uses the CC0 Wikimedia Commons photo
"BaileysIrishCream.JPG". The pack icon is the house pint.

Beer items are modern 1.21.4+ item definitions that point at generated 3D
models: each brand texture is cut out of its photo, then every run of
4-pixel-tall rows with the same silhouette becomes a cuboid whose width
follows the alpha silhouette and whose depth is 1.5-4 model units. Wide runs
are split into three depth zones (shallow edge, deep centre, shallow edge) so
the can/bottle reads round instead of as a flat card. The flat fallback
(dark backdrop + frame) is only used when a photo has no clean background to
remove; the build prints which textures took that path.

This tool is deliberately not part of the Gradle build: media stays on the VM.
Run it from the repo root with Pillow and numpy installed:

    sudo tools/build-guab-items-pack.py

The minimal base assets (``pack.mcmeta`` and the red-carpet override) live in
``pack/items`` and are committed, so a fresh checkout can build without the
live server. Pass ``--items-base`` with a legacy ``guab-items.zip`` to use an
existing pack as the base instead. The rickroll base still comes from the live
server or ``--rickroll-base``; it is only re-zipped so its frames and audio
survive.

The server now delivers the two packs stacked (guab-items first, then
rickroll), so this tool no longer duplicates the beer, icon, HUD font
or custom sounds into rickroll.zip. Those assets live only in the guab-items
pack; rickroll.zip carries just its frames, rickroll.ogg/sounds.json and pack
metadata. ``build-rickroll-pack.sh`` is the source of that pack.

It rebuilds the standalone guab-items pack, validates both finished ZIPs, and
updates the rickroll pack.properties SHA-1 atomically (or prints the exact
command when the file is not writable). It also prints the SHA-1 for
server.properties.

The HUD font and custom sounds live in pack/hud. Regenerate those source
assets with tools/build-guab-hud-assets.py (Pillow + numpy + ffmpeg), then run
this script to copy them into the guab-items zip only. Run this script after
build-rickroll-pack.sh so the rickroll SHA-1 matches the current frames.
"""

from __future__ import annotations

import argparse
import hashlib
import io
import json
import os
import re
import shlex
import shutil
import tempfile
import urllib.request
import zipfile
from collections import deque
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw, ImageFont

USER_AGENT = "GuabMinecraft/1.0 (private Paper server; pack build tool)"
ROOT = Path(__file__).resolve().parent.parent
HUD_SOURCE = ROOT / "pack" / "hud"
ITEMS_BASE_SOURCE = ROOT / "pack" / "items"

BRAND_IMAGES = {
    "stella": "https://images.openfoodfacts.org/images/products/789/114/910/1900/2.400.jpg",
    "carling": "https://images.openfoodfacts.org/images/products/501/003/804/9440/3.400.jpg",
    "fosters": "https://images.openfoodfacts.org/images/products/541/026/391/2432/front_fr.6.400.jpg",
    "sanmiguel": "https://images.openfoodfacts.org/images/products/841/065/500/0980/front_fr.9.400.jpg",
    "peroni": "https://images.openfoodfacts.org/images/products/80067955/front_fr.36.400.jpg",
    "moretti": "https://images.openfoodfacts.org/images/products/000/008/011/4024/front_en.32.400.jpg",
    "heineken": "https://images.openfoodfacts.org/images/products/520/126/100/6038/front_en.5.400.jpg",
    "corona": "https://images.openfoodfacts.org/images/products/501/437/901/4457/2.400.jpg",
    "budweiser": "https://images.openfoodfacts.org/images/products/006/206/733/5341/8.400.jpg",
    "johnsmiths": "https://images.openfoodfacts.org/images/products/503/576/664/1223/front_en.3.400.jpg",
    "strongbow": "https://images.openfoodfacts.org/images/products/503/576/604/9463/front_en.3.400.jpg",
    "thatchers": "https://images.openfoodfacts.org/images/products/502/062/800/3318/front_en.3.400.jpg",
    "londonpride": "https://images.openfoodfacts.org/images/products/501/188/500/3647/front_en.9.400.jpg",
    "guinness": "https://images.openfoodfacts.org/images/products/500/021/310/1223/19.400.jpg",
    "baileys_lime": (
        "https://thumb.wikimedia.org/wikipedia/commons/thumb/e/e4/"
        "BaileysIrishCream.JPG/330px-BaileysIrishCream.JPG"
    ),
}
# Alpha values below this are treated as empty when finding the silhouette.
ALPHA_THRESHOLD = 24
# Increasing tolerances for the border flood fill.  The first colour that
# leaves a plausible subject is used; a later tolerance is only preferred when
# it removes more obvious background (subject area <= 75% of the photo).
CUTOUT_TOLERANCES = (32, 44, 56, 72, 88, 104)
# Keep the largest connected component plus any detached part at least this
# fraction of its size (e.g. a lime wedge beside a bottle).
COMPONENT_KEEP_RATIO = 0.10
# Fixed ZIP timestamp: makes the SHA-1 values reproducible across rebuilds.
ZIP_DATE_TIME = (2000, 1, 1, 0, 0, 0)

# Vanilla block-item display transforms, raised about 25% over the previous
# values so the small extruded bottles still read clearly in the inventory and
# in both hands.  The 16-unit model stays inside the GUI slot and the first-
# person view: 0.92 * ~16 units is still under the 16px slot, and the 4-unit
# depth gives the held can clearance from the camera.
ITEM_DISPLAY = {
    "gui": {"rotation": [25, 210, 0], "scale": [0.92, 0.92, 0.92]},
    "ground": {
        "rotation": [0, 0, 0],
        "translation": [0, 3, 0],
        "scale": [0.36, 0.36, 0.36],
    },
    "fixed": {"rotation": [0, 0, 0], "scale": [0.72, 0.72, 0.72]},
    "on_shelf": {"rotation": [0, 180, 0], "scale": [1, 1, 1]},
    "thirdperson_righthand": {
        "rotation": [75, 45, 0],
        "translation": [0, 2.5, 0],
        "scale": [0.55, 0.55, 0.55],
    },
    "thirdperson_lefthand": {
        "rotation": [75, -45, 0],
        "translation": [0, 2.5, 0],
        "scale": [0.55, 0.55, 0.55],
    },
    "firstperson_righthand": {
        "rotation": [0, 45, 0],
        "scale": [0.58, 0.58, 0.58],
    },
    "firstperson_lefthand": {
        "rotation": [0, 225, 0],
        "scale": [0.58, 0.58, 0.58],
    },
}

# Horizontal depth profile for a wide row: (start fraction, end fraction,
# depth factor).  The two outer strips step back so the front face has three
# depth zones; the label continues across the steps instead of being a flat
# card.  Narrow rows (bottle necks) stay a single full-depth cuboid.
BEVEL_EDGE_FRACTION = 0.24
BEVEL_EDGE_DEPTH = 0.62
BEVEL_MIN_WIDTH = 2.5


def download(url: str) -> bytes:
    request = urllib.request.Request(url, headers={"User-Agent": USER_AGENT})
    with urllib.request.urlopen(request, timeout=60) as response:
        return response.read()


def border_median(image: Image.Image):
    """Return the median opaque border colour, or None for an empty image."""
    rgba = image.convert("RGBA")
    width, height = rgba.size
    pixels = rgba.load()
    samples = []
    for x in range(width):
        for y in (0, height - 1):
            red, green, blue, alpha = pixels[x, y]
            if alpha > 8:
                samples.append((red, green, blue))
    for y in range(height):
        for x in (0, width - 1):
            red, green, blue, alpha = pixels[x, y]
            if alpha > 8:
                samples.append((red, green, blue))
    if not samples:
        return None
    return tuple(
        int(sorted(sample[channel] for sample in samples)[len(samples) // 2])
        for channel in range(3)
    )


def remove_flat_background(
        image: Image.Image, background, tolerance: int = 32) -> Image.Image:
    """Flood-fill the border-connected pixels close to ``background`` to alpha 0."""
    image = image.convert("RGBA")
    width, height = image.size
    pixels = image.load()
    seen = bytearray(width * height)
    queue = deque()

    def matches(x: int, y: int) -> bool:
        red, green, blue, alpha = pixels[x, y]
        return (
            alpha > 8
            and abs(red - background[0]) <= tolerance
            and abs(green - background[1]) <= tolerance
            and abs(blue - background[2]) <= tolerance
        )

    for x in range(width):
        for y in (0, height - 1):
            if not seen[y * width + x] and matches(x, y):
                seen[y * width + x] = 1
                queue.append((x, y))
    for y in range(height):
        for x in (0, width - 1):
            if not seen[y * width + x] and matches(x, y):
                seen[y * width + x] = 1
                queue.append((x, y))

    while queue:
        x, y = queue.popleft()
        red, green, blue, _ = pixels[x, y]
        pixels[x, y] = (red, green, blue, 0)
        for nx, ny in ((x + 1, y), (x - 1, y), (x, y + 1), (x, y - 1)):
            if 0 <= nx < width and 0 <= ny < height:
                index = ny * width + nx
                if not seen[index] and matches(nx, ny):
                    seen[index] = 1
                    queue.append((nx, ny))
    return image


def largest_connected_component(
        image: Image.Image, alpha_threshold: int = ALPHA_THRESHOLD,
        keep_ratio: float = COMPONENT_KEEP_RATIO):
    """Drop specks and return (image, opaque area fraction, bbox)."""
    rgba = image.convert("RGBA")
    alpha = np.asarray(rgba)[:, :, 3]
    mask = alpha >= alpha_threshold
    height, width = mask.shape
    labels = np.zeros((height, width), dtype=np.int32)
    sizes = [0]
    next_label = 0

    for y in range(height):
        for x in range(width):
            if not mask[y, x] or labels[y, x] != 0:
                continue
            next_label += 1
            labels[y, x] = next_label
            queue = deque([(x, y)])
            count = 0
            while queue:
                current_x, current_y = queue.popleft()
                count += 1
                for nx, ny in (
                        (current_x + 1, current_y),
                        (current_x - 1, current_y),
                        (current_x, current_y + 1),
                        (current_x, current_y - 1)):
                    if 0 <= nx < width and 0 <= ny < height:
                        if mask[ny, nx] and labels[ny, nx] == 0:
                            labels[ny, nx] = next_label
                            queue.append((nx, ny))
            sizes.append(count)

    if next_label == 0:
        return rgba, 0.0, None

    largest = max(sizes[1:])
    keep_threshold = max(8, int(largest * keep_ratio))
    keep_lookup = np.zeros(len(sizes), dtype=bool)
    for index, size in enumerate(sizes):
        if index and size >= keep_threshold:
            keep_lookup[index] = True
    keep = keep_lookup[labels]

    result = rgba.copy()
    result_array = np.array(result)
    result_array[:, :, 3] = np.where(keep, result_array[:, :, 3], 0)
    result = Image.fromarray(result_array, "RGBA")

    ys, xs = np.nonzero(keep)
    bbox = (
        int(xs.min()),
        int(ys.min()),
        int(xs.max()) + 1,
        int(ys.max()) + 1,
    )
    return result, float(keep.sum()) / (width * height), bbox


def corner_opacity(image: Image.Image, bbox, alpha_threshold: int = ALPHA_THRESHOLD):
    """Opaque fraction of the four 10% corners of ``bbox``."""
    x0, y0, x1, y1 = bbox
    width = max(1, x1 - x0)
    height = max(1, y1 - y0)
    corner_width = max(1, width // 10)
    corner_height = max(1, height // 10)
    alpha = np.asarray(image.convert("RGBA"))[:, :, 3]
    corners = (
        alpha[y0:y0 + corner_height, x0:x0 + corner_width],
        alpha[y0:y0 + corner_height, x1 - corner_width:x1],
        alpha[y1 - corner_height:y1, x0:x0 + corner_width],
        alpha[y1 - corner_height:y1, x1 - corner_width:x1],
    )
    return [float((corner >= alpha_threshold).mean()) for corner in corners]


def rim_shade(image: Image.Image) -> Image.Image:
    """Add a one-pixel inner rim so a cutout reads as a solid object.

    The left/top contour catches a little light and the right/bottom contour
    falls into shadow.  Only the outermost opaque pixel is touched, so the
    brand label and the photo's interior colours survive untouched.
    """
    rgba = np.asarray(image.convert("RGBA")).astype(np.float32)
    alpha = rgba[:, :, 3]
    solid = alpha >= 128
    if not solid.any():
        return image

    padded = np.pad(solid, 1, constant_values=False)
    left = padded[1:-1, :-2]
    right = padded[1:-1, 2:]
    top = padded[:-2, 1:-1]
    bottom = padded[2:, 1:-1]

    light = np.zeros_like(alpha)
    light += np.where(solid & ~left, 0.18, 0.0)
    light += np.where(solid & ~top, 0.10, 0.0)
    light = np.clip(light, 0.0, 0.26)
    dark = np.zeros_like(alpha)
    dark += np.where(solid & ~right, 0.20, 0.0)
    dark += np.where(solid & ~bottom, 0.14, 0.0)
    dark = np.clip(dark, 0.0, 0.28)

    rgb = rgba[:, :, :3]
    rgb = rgb * (1.0 - dark[..., None]) + np.array([16, 12, 9]) * dark[..., None]
    rgb = rgb * (1.0 - light[..., None]) + np.array([255, 250, 235]) * light[..., None]
    result = np.dstack((np.clip(rgb, 0, 255), alpha)).astype(np.uint8)
    return Image.fromarray(result, "RGBA")


def cutout_subject(image: Image.Image, *, max_border_edges=None):
    """Find the product silhouette or return None when the photo is unsuitable.

    ``max_border_edges`` lets the generic pint photo be stricter: if its
    largest component still touches three or four image borders, it is almost
    certainly the bar background rather than the glass, so the caller should
    use the fallback texture instead.
    """
    rgba = image.convert("RGBA")
    background = border_median(rgba)
    if background is None:
        return None

    width, height = rgba.size
    best = None
    for tolerance in CUTOUT_TOLERANCES:
        candidate = remove_flat_background(rgba, background, tolerance)
        candidate, area, bbox = largest_connected_component(candidate)
        if bbox is None:
            continue
        x0, y0, x1, y1 = bbox
        box_width = x1 - x0
        box_height = y1 - y0

        margin_x = max(1, width * 0.02)
        margin_y = max(1, height * 0.02)
        if not (x0 - margin_x <= width / 2 <= x1 + margin_x):
            continue
        if not (y0 - margin_y <= height / 2 <= y1 + margin_y):
            continue
        if not 0.03 <= area <= 0.96:
            continue
        if area > 0.90 and box_width >= 0.99 * width and box_height >= 0.99 * height:
            continue
        if max_border_edges is not None:
            edges = sum((
                x0 <= 1,
                y0 <= 1,
                x1 >= width - 1,
                y1 >= height - 1,
            ))
            if edges > max_border_edges:
                continue
        # If all four corners are opaque, the "cutout" is still the photo
        # rectangle (a boxed product or retained background).  Prefer the
        # current dark-backdrop fallback and report it at build time.
        if all(value >= 0.75 for value in corner_opacity(candidate, bbox)):
            continue

        best = (tolerance, candidate, area, bbox)
        if area <= 0.75:
            break
    return best


def compose_texture(image: Image.Image, size: int = 64, *, max_border_edges=None):
    """Cut the subject out, pad it by at least 1px and centre it on a 64x64 canvas."""
    cutout = cutout_subject(image, max_border_edges=max_border_edges)
    if cutout is not None:
        tolerance, subject, area, bbox = cutout
        subject = subject.crop(bbox)
        # Leave at least one transparent pixel on every side.
        subject.thumbnail((size - 2, size - 2), Image.LANCZOS)
        canvas = Image.new("RGBA", (size, size), (0, 0, 0, 0))
        canvas.alpha_composite(
            subject, ((size - subject.width) // 2, (size - subject.height) // 2))
        # Keep the atlas in the cutout pass: semi-transparent edge pixels would
        # push the whole sprite into the translucent pass and make stacked
        # faces sort badly in the GUI.
        canvas.putalpha(
            canvas.getchannel("A").point(lambda alpha: 255 if alpha >= 128 else 0))
        canvas = rim_shade(canvas)
        return canvas, {
            "cutout": True,
            "tolerance": tolerance,
            "area": area,
            "bbox": bbox,
        }

    canvas = Image.new("RGBA", (size, size), (30, 30, 36, 255))
    ImageDraw.Draw(canvas).rectangle(
        (0, 0, size - 1, size - 1), outline=(90, 78, 52, 255))
    source = image.convert("RGBA")
    source.thumbnail((size - 6, size - 6), Image.LANCZOS)
    canvas.alpha_composite(
        source, ((size - source.width) // 2, (size - source.height) // 2))
    return canvas, {"cutout": False}


def product_texture(data: bytes, size: int = 64):
    return compose_texture(Image.open(io.BytesIO(data)), size)


# Used only when a brand photo has no usable cutout: a clean, brand-coloured
# can/bottle with the name on the label still looks better than extruding a
# rectangle of someone's table.
BRAND_LABELS = {
    "fosters": ("Foster's", (12, 62, 150), (235, 42, 52), "can"),
    "johnsmiths": ("John Smith's", (18, 44, 78), (226, 184, 74), "can"),
    "strongbow": ("Strongbow", (24, 22, 22), (206, 38, 52), "can"),
    "thatchers": ("Thatchers Gold", (226, 194, 74), (34, 82, 50), "can"),
    "londonpride": ("London Pride", (126, 24, 34), (226, 194, 122), "bottle"),
}
LABEL_FONT = "/usr/share/fonts/truetype/dejavu/DejaVuSansCondensed-Bold.ttf"
LABEL_FONT_FALLBACK = "/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf"
LABEL_CREAM = (246, 240, 224, 255)
# Brands whose OFF photos are scene shots rather than cutouts.  They get a
# clean procedural label instead of an extruded rectangle of background.
LABEL_FALLBACK = {"johnsmiths", "strongbow", "thatchers", "londonpride"}
# Manual line breaks keep long names large enough to read instead of shrinking
# the whole label to a three-pixel smear.
BRAND_LABEL_LINES = {
    "fosters": ("FOSTER'S",),
    "johnsmiths": ("JOHN", "SMITH'S"),
    "strongbow": ("STRONG", "BOW"),
    "thatchers": ("THATCHERS", "GOLD"),
    "londonpride": ("LONDON", "PRIDE"),
}


def _label_lines(name: str, limit: int = 10):
    words = name.upper().split()
    lines = []
    current = ""
    for word in words:
        candidate = f"{current} {word}".strip()
        if len(candidate) <= limit or not current:
            current = candidate
        else:
            lines.append(current)
            current = word
    if current:
        lines.append(current)
    return lines[:2]


def _luminance(colour) -> float:
    return 0.299 * colour[0] + 0.587 * colour[1] + 0.114 * colour[2]


def _label_ink(base, accent):
    """Pick the darker brand colour so text stays readable on the cream band."""
    ink = base if _luminance(base) <= _luminance(accent) else accent
    if _luminance(ink) > 130:
        ink = tuple(int(channel * 0.38) for channel in ink)
    return (*ink, 255)


def _fit_label_font(draw: ImageDraw.ImageDraw, lines, max_width: int,
                    max_height: int):
    for path in (LABEL_FONT, LABEL_FONT_FALLBACK):
        try:
            if not Path(path).is_file():
                continue
            for size in range(10, 2, -1):
                font = ImageFont.truetype(path, size)
                boxes = [draw.textbbox((0, 0), line, font=font) for line in lines]
                widths = [box[2] - box[0] for box in boxes]
                heights = [box[3] - box[1] for box in boxes]
                total_height = sum(heights) + max(0, len(lines) - 1)
                if max(widths) <= max_width and total_height <= max_height:
                    return font
        except OSError:
            continue
    return ImageFont.load_default()


def _draw_label_text(canvas: Image.Image, lines, rect, ink) -> None:
    """Centre the text in ``rect`` and clip it to that rectangle."""
    x0, y0, x1, y1 = rect
    width = x1 - x0 + 1
    height = y1 - y0 + 1
    layer = Image.new("RGBA", (width, height), (0, 0, 0, 0))
    draw = ImageDraw.Draw(layer)
    # Leave two pixels between the text and the label's one-pixel border so
    # the outer letters never look clipped by the frame.
    font = _fit_label_font(draw, lines, width - 5, height - 5)
    boxes = [draw.textbbox((0, 0), line, font=font) for line in lines]
    heights = [box[3] - box[1] for box in boxes]
    total = sum(heights) + max(0, len(lines) - 1)
    y = max(2, (height - total) // 2)
    for line, box, line_height in zip(lines, boxes, heights):
        x = max(2, (width - (box[2] - box[0])) // 2 - box[0])
        draw.text((x, y - box[1]), line, font=font, fill=ink)
        y += line_height + 1
    canvas.alpha_composite(layer, (x0, y0))


def brand_label_texture(brand: str, size: int = 64) -> Image.Image:
    """Draw a clean branded can/bottle when the photo cutout is unusable."""
    name, base, accent, shape = BRAND_LABELS[brand]
    canvas = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    draw = ImageDraw.Draw(canvas)
    ink = _label_ink(base, accent)
    border = tuple(int(channel * 0.58) for channel in base)

    if shape == "bottle":
        # Body, tapered shoulder, neck and cap.  Keeping the shoulder as a
        # polygon makes the row extrusion read as a bottle, not a steppy box.
        draw.rectangle((19, 23, 45, 58), fill=base)
        draw.polygon([(19, 24), (45, 24), (37, 15), (27, 15)], fill=base)
        draw.rectangle((27, 9, 37, 16), fill=base)
        draw.rectangle((26, 4, 38, 9), fill=accent)
        draw.line((23, 20, 23, 54), fill=(255, 255, 255, 80), width=1)
        label = (21, 30, 43, 49)
        draw.rounded_rectangle(label, radius=1, fill=LABEL_CREAM, outline=border)
    else:
        # Draw the accent first and the body over it, so the top band follows
        # the rounded can shoulders instead of squaring them off.  The wide
        # label keeps even "Thatchers" large enough to read at item scale.
        draw.rounded_rectangle((16, 7, 48, 58), radius=5, fill=accent)
        draw.rounded_rectangle((16, 12, 48, 58), radius=5, fill=base)
        draw.rectangle((16, 50, 48, 58), fill=tuple(int(c * 0.82) for c in base))
        draw.line((20, 15, 20, 52), fill=(255, 255, 255, 80), width=1)
        label = (17, 23, 47, 48)
        draw.rounded_rectangle(label, radius=1, fill=LABEL_CREAM, outline=border)

    lines = BRAND_LABEL_LINES.get(brand, tuple(_label_lines(name)))
    _draw_label_text(canvas, lines, label, ink)
    canvas.putalpha(
        canvas.getchannel("A").point(lambda alpha: 255 if alpha >= 128 else 0))
    return rim_shade(canvas)


def procedural_pint(size: int = 64) -> Image.Image:
    """Draw a clean pint glass for the generic Guab/house pint.

    Used when the real pint photo cannot be cut out; a framed bar scene would
    extrude into an ugly rectangular slab.
    """
    canvas = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    draw = ImageDraw.Draw(canvas)
    # Nonics-style glass: wider at the rim, tapering to the base.
    glass = [(18, 6), (46, 6), (40, 58), (24, 58)]
    draw.polygon(glass, fill=(205, 226, 235, 255))
    # Beer, leaving a glass edge visible.
    beer = [(21, 13), (43, 13), (37, 55), (27, 55)]
    draw.polygon(beer, fill=(214, 151, 42, 255))
    # Foam head.
    draw.polygon([(21, 10), (43, 10), (43, 15), (21, 15)], fill=(250, 246, 232, 255))
    draw.ellipse((20, 8, 44, 14), fill=(255, 252, 242, 255))
    # Glass highlights and base.
    draw.line((20, 8, 23, 56), fill=(240, 250, 255, 255), width=2)
    draw.line((44, 8, 38, 56), fill=(170, 196, 207, 255), width=2)
    draw.line((24, 59, 40, 59), fill=(170, 196, 207, 255), width=2)
    # A few bubbles.
    for x, y, r in ((31, 30, 1), (36, 42, 1), (29, 47, 1), (34, 22, 1)):
        draw.ellipse((x - r, y - r, x + r, y + r), fill=(240, 196, 110, 255))
    # Condensation on the glass edge and a warmer foam/beer seam.
    for x, y in ((22, 26), (24, 38), (42, 30), (40, 44)):
        draw.point((x, y), fill=(236, 248, 255, 255))
    draw.line((22, 15, 42, 15), fill=(246, 216, 156, 255), width=1)
    # Keep the sprite in the cutout pass.
    canvas.putalpha(canvas.getchannel("A").point(lambda alpha: 255 if alpha >= 128 else 0))
    return rim_shade(canvas)


def pint_texture(size: int = 64):
    """The house pint is always drawn: real pint photos have bar backgrounds."""
    return procedural_pint(size), {"cutout": True, "procedural": True}


def describe_texture(info) -> str:
    if info.get("procedural"):
        return "procedural pint glass (drawn)"
    if info.get("label"):
        return "procedural branded label (photo had no usable cutout)"
    if info["cutout"]:
        return (
            f"cutout tolerance={info['tolerance']} "
            f"area={info['area']:.0%} bbox={info['bbox']}"
        )
    return "FALLBACK dark backdrop + frame (silhouette will look rectangular)"


def row_spans(image: Image.Image):
    """Return (row, first opaque pixel, one-past-last opaque pixel) per 4px row."""
    if image.size != (64, 64):
        raise ValueError(f"beer texture must be 64x64, got {image.size}")
    alpha = np.asarray(image.convert("RGBA"))[:, :, 3]
    spans = []
    for row in range(16):
        block = alpha[row * 4:(row + 1) * 4, :]
        opaque_columns = np.where((block >= ALPHA_THRESHOLD).any(axis=0))[0]
        if opaque_columns.size:
            first = int(opaque_columns[0])
            last = int(opaque_columns[-1]) + 1
            if last > first:
                spans.append((row, first, last))
    return spans


def row_runs(image: Image.Image):
    """Return merged (start_row, first_px, last_px, height_rows) runs.

    Consecutive 4px rows with an identical silhouette become one cuboid.  That
    keeps the element count low enough to spend it on the depth bevel instead
    of on dozens of duplicate boxes down a straight can body.
    """
    runs = []
    for row, first, last in row_spans(image):
        if (runs
                and runs[-1][0] + runs[-1][3] == row
                and runs[-1][1] == first
                and runs[-1][2] == last):
            start, run_first, run_last, height = runs[-1]
            runs[-1] = (start, run_first, run_last, height + 1)
        else:
            runs.append((row, first, last, 1))
    return runs


def build_beer_model(texture: Image.Image, texture_ref: str) -> dict:
    """Extrude the silhouette into beveled cuboids.

    Every run of 4px rows becomes one to three boxes.  Wide runs use three
    depth zones: a full-depth centre with shallower left and right edges.  The
    front (and back) label is one continuous texture across all three, so the
    can reads round from the side without the label breaking up.  Narrow runs
    (bottle necks, can rims) stay a single box.
    """
    runs = row_runs(texture)
    if not runs:
        raise ValueError(f"texture {texture_ref} has no opaque pixels to extrude")

    elements = []
    for start, first, last, height in runs:
        span = last - first
        width = span / 4.0
        # Half the row width reads as a round can/bottle without turning a
        # narrow bottle into a box.  Depth is centred on z=8.
        base_depth = round(min(4.0, max(1.5, span * 0.5)), 3)
        x0 = first / 4.0
        x1 = last / 4.0
        y0 = 16 - (start + height)
        y1 = 16 - start
        # Model UVs are always in 0..16 space, regardless of the PNG
        # resolution: the 64px texture maps to 16 units, so one texel is 0.25.
        uv_first = round(first * 16 / 64, 3)
        uv_last = round(last * 16 / 64, 3)
        uv_top = round(start * 4 * 16 / 64, 3)
        uv_bottom = round((start + height) * 4 * 16 / 64, 3)

        def slice_uv(fraction_start: float, fraction_end: float):
            return (
                round(uv_first + (uv_last - uv_first) * fraction_start, 3),
                round(uv_first + (uv_last - uv_first) * fraction_end, 3),
            )

        if width >= BEVEL_MIN_WIDTH:
            segments = (
                (0.0, BEVEL_EDGE_FRACTION, BEVEL_EDGE_DEPTH),
                (BEVEL_EDGE_FRACTION, 1.0 - BEVEL_EDGE_FRACTION, 1.0),
                (1.0 - BEVEL_EDGE_FRACTION, 1.0, BEVEL_EDGE_DEPTH),
            )
        else:
            segments = ((0.0, 1.0, 1.0),)

        for fraction_start, fraction_end, depth_factor in segments:
            depth = round(base_depth * depth_factor, 3)
            z0 = round(8.0 - depth / 2.0, 3)
            z1 = round(8.0 + depth / 2.0, 3)
            segment_x0 = round(x0 + width * fraction_start, 3)
            segment_x1 = round(x0 + width * fraction_end, 3)
            segment_uv0, segment_uv1 = slice_uv(fraction_start, fraction_end)
            # North looks at the model from the other side, so its horizontal
            # UV order is reversed: the world-left segment shows the right
            # slice.  Without this the three depth zones would scramble the
            # label on the north face even though each box looks right alone.
            mirror_uv0, mirror_uv1 = slice_uv(
                1.0 - fraction_end, 1.0 - fraction_start)
            # The caps only need a thin strip of the run, otherwise a tall
            # merged body would paint the whole label onto the can's top.
            cap = min(1.0, uv_bottom - uv_top)
            label_uv = [segment_uv0, uv_top, segment_uv1, uv_bottom]
            # North is the readable front; the GUI transform can also show the
            # south or an east/west side, so all four vertical faces carry the
            # label.  Each segment maps its own horizontal slice, keeping the
            # artwork continuous across the depth steps.
            faces = {
                "north": {"texture": "#beer",
                          "uv": [mirror_uv0, uv_top, mirror_uv1, uv_bottom]},
                "south": {"texture": "#beer", "uv": label_uv},
                # Wrap the same art around the sides instead of stretching one
                # edge column, so the can reads as printed all the way round.
                "east": {"texture": "#beer", "uv": label_uv},
                "west": {"texture": "#beer", "uv": label_uv},
                "up": {
                    "texture": "#beer",
                    "uv": [segment_uv0, uv_top, segment_uv1,
                           round(uv_top + cap, 3)],
                },
                "down": {
                    "texture": "#beer",
                    "uv": [mirror_uv0, round(uv_bottom - cap, 3),
                           mirror_uv1, uv_bottom],
                },
            }
            elements.append({
                "from": [segment_x0, y0, z0],
                "to": [segment_x1, y1, z1],
                "faces": faces,
            })

    return {
        "gui_light": "side",
        "textures": {
            "beer": texture_ref,
            "particle": texture_ref,
        },
        "elements": elements,
        "display": ITEM_DISPLAY,
    }


def item_definition(model_ref: str) -> dict:
    return {"model": {"type": "minecraft:model", "model": model_ref}}


def write_json(path: Path, data) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(
        json.dumps(data, indent=2, sort_keys=True) + "\n", encoding="utf-8")


def split_resource_location(reference: str):
    namespace, separator, path = reference.partition(":")
    if not separator:
        return "minecraft", reference
    return namespace, path


def texture_path(pack_root: Path, reference: str) -> Path:
    namespace, path = split_resource_location(reference)
    return pack_root / "assets" / namespace / "textures" / f"{path}.png"


def model_path(pack_root: Path, reference: str) -> Path:
    namespace, path = split_resource_location(reference)
    return pack_root / "assets" / namespace / "models" / f"{path}.json"


def collect_model_references(value, found=None):
    """Recursively collect string values stored under a ``model`` key."""
    if found is None:
        found = []
    if isinstance(value, dict):
        for key, item in value.items():
            if key == "model" and isinstance(item, str):
                found.append(item)
            collect_model_references(item, found)
    elif isinstance(value, list):
        for item in value:
            collect_model_references(item, found)
    return found


def validate_pack(pack_root: Path) -> None:
    """Fail loudly before zipping when a pack contains broken references."""
    errors = []

    for item_file in sorted(pack_root.glob("assets/*/items/**/*.json")):
        try:
            definition = json.loads(item_file.read_text(encoding="utf-8"))
        except (OSError, json.JSONDecodeError) as error:
            errors.append(f"{item_file}: cannot read item definition: {error}")
            continue
        references = list(dict.fromkeys(collect_model_references(definition)))
        for reference in references:
            namespace, _ = split_resource_location(reference)
            namespace_models = pack_root / "assets" / namespace / "models"
            if namespace != "guab" and not namespace_models.is_dir():
                # Vanilla model; its file lives in the client jar, not the pack.
                continue
            target = model_path(pack_root, reference)
            if not target.is_file():
                errors.append(
                    f"{item_file}: model {reference} is missing ({target})")

    for model_file in sorted(pack_root.glob("assets/*/models/**/*.json")):
        try:
            model = json.loads(model_file.read_text(encoding="utf-8"))
        except (OSError, json.JSONDecodeError) as error:
            errors.append(f"{model_file}: cannot read model: {error}")
            continue

        textures = model.get("textures", {})
        if textures and not isinstance(textures, dict):
            errors.append(f"{model_file}: textures must be an object")
            textures = {}
        for key, reference in textures.items():
            if not isinstance(reference, str):
                errors.append(f"{model_file}: texture {key!r} is not a string")
                continue
            if reference.startswith("#"):
                if reference[1:] not in textures:
                    errors.append(
                        f"{model_file}: texture {key!r} aliases missing key "
                        f"{reference}")
                continue
            namespace, _ = split_resource_location(reference)
            namespace_textures = pack_root / "assets" / namespace / "textures"
            if namespace != "guab" and not namespace_textures.is_dir():
                # Vanilla texture; its file lives in the client jar.
                continue
            target = texture_path(pack_root, reference)
            if not target.is_file():
                errors.append(
                    f"{model_file}: texture {key!r} -> {reference} is missing "
                    f"({target})")

        for element_index, element in enumerate(model.get("elements", [])):
            if not isinstance(element, dict):
                errors.append(
                    f"{model_file}: element {element_index} is not an object")
                continue
            for end in ("from", "to"):
                coordinates = element.get(end)
                if not isinstance(coordinates, list) or len(coordinates) != 3:
                    errors.append(
                        f"{model_file}: element {element_index} {end} is not "
                        f"three coordinates")
                    continue
                for coordinate in coordinates:
                    if (not isinstance(coordinate, (int, float))
                            or isinstance(coordinate, bool)
                            or not np.isfinite(coordinate)):
                        errors.append(
                            f"{model_file}: element {element_index} {end} has "
                            f"non-numeric coordinate {coordinate!r}")
                    elif not 0 <= coordinate <= 16:
                        errors.append(
                            f"{model_file}: element {element_index} {end} "
                            f"coordinate {coordinate} is outside 0..16")
            faces = element.get("faces", {})
            if faces and not isinstance(faces, dict):
                errors.append(
                    f"{model_file}: element {element_index} faces is not an object")
                continue
            for face_name, face in faces.items():
                if not isinstance(face, dict):
                    errors.append(
                        f"{model_file}: element {element_index} face "
                        f"{face_name!r} is not an object")
                    continue
                face_texture = face.get("texture")
                if isinstance(face_texture, str) and face_texture.startswith("#"):
                    if face_texture[1:] not in textures:
                        errors.append(
                            f"{model_file}: element {element_index} face "
                            f"{face_name!r} references missing texture key "
                            f"{face_texture}")
                uv = face.get("uv")
                if uv is None:
                    continue
                if not isinstance(uv, list) or len(uv) != 4:
                    errors.append(
                        f"{model_file}: element {element_index} face "
                        f"{face_name!r} uv is not four numbers")
                    continue
                for value in uv:
                    if (not isinstance(value, (int, float))
                            or isinstance(value, bool)
                            or not np.isfinite(value)):
                        errors.append(
                            f"{model_file}: element {element_index} face "
                            f"{face_name!r} has non-numeric uv {value!r}")
                    elif not 0 <= value <= 16:
                        errors.append(
                            f"{model_file}: element {element_index} face "
                            f"{face_name!r} uv {value} is outside 0..16")

    if errors:
        details = "\n  ".join(errors)
        raise ValueError(
            f"resource pack validation failed for {pack_root}:\n  {details}")


def write_previews(pack_root: Path, destination: Path) -> None:
    """Write a flat front-face preview with a depth-offset silhouette."""
    destination.mkdir(parents=True, exist_ok=True)
    written = 0
    for model_file in sorted((pack_root / "assets/guab/models/item").glob("*.json")):
        model = json.loads(model_file.read_text(encoding="utf-8"))
        elements = model.get("elements")
        if not elements:
            continue
        textures = model.get("textures", {})
        reference = textures.get("beer") or textures.get("particle")
        if not isinstance(reference, str) or reference.startswith("#"):
            reference = next(
                (value for value in textures.values()
                 if isinstance(value, str) and not value.startswith("#")),
                None,
            )
        if not reference:
            continue
        source = texture_path(pack_root, reference)
        if not source.is_file():
            continue

        front = Image.open(source).convert("RGBA")
        max_depth = max(
            float(element["to"][2]) - float(element["from"][2])
            for element in elements)
        scale = 4
        offset = max(1, int(round(max_depth * 4 * scale * 0.5)))
        width = front.width * scale + offset
        height = front.height * scale + offset
        canvas = Image.new("RGBA", (width, height), (28, 28, 34, 255))

        scaled = front.resize((front.width * scale, front.height * scale),
                              Image.NEAREST)
        shadow = Image.new("RGBA", scaled.size, (12, 12, 16, 220))
        shadow.putalpha(
            scaled.getchannel("A").point(lambda alpha: min(200, alpha)))
        canvas.alpha_composite(shadow, (offset, offset))
        canvas.alpha_composite(scaled, (0, 0))
        canvas.save(destination / f"{model_file.stem}.png", optimize=True)
        written += 1
    print(f"wrote {written} previews to {destination}")


def write_zip(folder: Path, destination: Path) -> None:
    """Write a reproducible ZIP: sorted entries, fixed timestamps, fixed modes."""
    with zipfile.ZipFile(
            destination, "w", zipfile.ZIP_DEFLATED, compresslevel=9) as archive:
        for base, directories, files in os.walk(folder):
            directories.sort()
            files.sort()
            for name in files:
                full = Path(base) / name
                relative = full.relative_to(folder).as_posix()
                info = zipfile.ZipInfo(relative, date_time=ZIP_DATE_TIME)
                info.compress_type = zipfile.ZIP_DEFLATED
                info.create_system = 3
                info.external_attr = 0o644 << 16
                archive.writestr(
                    info, full.read_bytes(),
                    compress_type=zipfile.ZIP_DEFLATED, compresslevel=9)


def sha1(path: Path) -> str:
    return hashlib.sha1(path.read_bytes()).hexdigest()


FRAME_ENTRY = re.compile(r"^assets/[^/]+/items/frame/(\d{4,})\.json$")


def validate_written_zip(path: Path) -> None:
    """Re-open a finished ZIP and fail if it is corrupt or structurally wrong."""
    with zipfile.ZipFile(path) as archive:
        broken = archive.testzip()
        if broken:
            raise ValueError(f"{path}: corrupt ZIP entry {broken}")
        names = archive.namelist()
        if "pack.mcmeta" not in names:
            raise ValueError(f"{path}: pack.mcmeta is missing")
        try:
            metadata = json.loads(archive.read("pack.mcmeta"))
        except json.JSONDecodeError as error:
            raise ValueError(f"{path}: pack.mcmeta is not valid JSON: {error}") from error
        if "pack" not in metadata:
            raise ValueError(f"{path}: pack.mcmeta has no pack object")
        for name in names:
            parts = Path(name).parts
            if name.startswith("/") or "\\" in name or ".." in parts:
                raise ValueError(f"{path}: unsafe entry path {name!r}")
        if not any(name.startswith("assets/") for name in names):
            raise ValueError(f"{path}: ZIP has no assets/ entries")


def frame_count_in_zip(path: Path) -> int:
    with zipfile.ZipFile(path) as archive:
        return sum(1 for name in archive.namelist() if FRAME_ENTRY.match(name))


def validate_pack_properties(path: Path) -> dict[str, str]:
    """Read pack.properties and check the values GuabRickroll relies on."""
    values: dict[str, str] = {}
    for line in path.read_text(encoding="utf-8").splitlines():
        stripped = line.strip()
        if not stripped or stripped.startswith(("#", "!")) or "=" not in stripped:
            continue
        key, value = stripped.split("=", 1)
        values[key.strip()] = value.strip()

    missing = [key for key in ("frames", "fps", "duration", "sha1") if key not in values]
    if missing:
        raise ValueError(f"{path}: missing keys {', '.join(missing)}")
    try:
        frames = int(values["frames"])
        fps = int(values["fps"])
        duration = int(values["duration"])
    except ValueError as error:
        raise ValueError(f"{path}: frames/fps/duration must be integers") from error
    if not 1 <= frames <= 200_000:
        raise ValueError(f"{path}: frames={frames} is out of range")
    if not 1 <= fps <= 20:
        raise ValueError(f"{path}: fps={fps} is out of range (1-20)")
    if not 1 <= duration <= 3600:
        raise ValueError(f"{path}: duration={duration} is out of range")
    if not re.fullmatch(r"[0-9a-fA-F]{40}", values["sha1"]):
        raise ValueError(f"{path}: sha1 is not a 40-character hex digest")
    return values


def update_pack_properties(path: Path, sha1_value: str, rickroll_zip: Path) -> None:
    """Atomically update the rickroll SHA-1 while preserving comments and other keys."""
    if not path.is_file():
        raise FileNotFoundError(path)

    values = validate_pack_properties(path)
    updates = {"sha1": sha1_value}
    archive_frames = frame_count_in_zip(rickroll_zip)
    if archive_frames and int(values["frames"]) != archive_frames:
        print(f"warning: {path} frames={values['frames']} but ZIP has {archive_frames}; updating frames")
        updates["frames"] = str(archive_frames)

    lines = path.read_text(encoding="utf-8").splitlines()
    seen: set[str] = set()
    output: list[str] = []
    for line in lines:
        stripped = line.strip()
        if not stripped or stripped.startswith(("#", "!")) or "=" not in stripped:
            output.append(line)
            continue
        key = stripped.split("=", 1)[0].strip()
        if key in updates:
            output.append(f"{key}={updates[key]}")
            seen.add(key)
        else:
            output.append(line)
    for key, value in updates.items():
        if key not in seen:
            output.append(f"{key}={value}")

    temporary = path.with_name(path.name + ".tmp")
    temporary.write_text("\n".join(output).rstrip("\n") + "\n", encoding="utf-8")
    os.replace(temporary, path)
    validate_pack_properties(path)


def report_properties(path: Path, sha1_value: str) -> None:
    print(f"rickroll pack.properties not updated ({path}).")
    print("Update it atomically with:")
    print(f"  sed -i 's/^sha1=.*/sha1={sha1_value}/' {shlex.quote(str(path))}")


def merge_sounds_json(pack_root: Path, fragment: Path) -> None:
    """Merge the HUD sound events into a pack's sounds.json, keeping existing entries."""
    target = pack_root / "assets" / "guab" / "sounds.json"
    data = {}
    if target.is_file():
        data = json.loads(target.read_text(encoding="utf-8"))
    data.update(json.loads(fragment.read_text(encoding="utf-8")))
    target.parent.mkdir(parents=True, exist_ok=True)
    target.write_text(
        json.dumps(data, indent=2, sort_keys=True) + "\n", encoding="utf-8")


# Darts was removed from the server.  A legacy --items-base or HUD source may
# still carry these files, so the build strips them before validation instead
# of silently shipping dead models and sounds again.
DART_ASSET_PATHS = (
    "assets/guab/items/dart.json",
    "assets/guab/items/dart_hand.json",
    "assets/guab/items/dartboard.json",
    "assets/guab/models/item/dart.json",
    "assets/guab/models/item/dart_hand.json",
    "assets/guab/models/item/dartboard.json",
    "assets/guab/textures/item/dart.png",
    "assets/guab/textures/item/dart_hand.png",
    "assets/guab/textures/item/dartboard.png",
    "assets/minecraft/textures/block/target_side.png",
    "assets/guab/sounds/guab/dart_miss.ogg",
    "assets/guab/sounds/guab/dart_thud.ogg",
    "assets/guab/sounds/guab/one_eighty.ogg",
)
DART_SOUND_EVENTS = ("dart_miss", "dart_thud", "one_eighty")


def prune_dart_assets(pack_root: Path) -> None:
    """Drop leftover darts models, textures and sounds from a base pack."""
    for relative in DART_ASSET_PATHS:
        (pack_root / relative).unlink(missing_ok=True)

    sounds_json = pack_root / "assets" / "guab" / "sounds.json"
    if not sounds_json.is_file():
        return
    try:
        data = json.loads(sounds_json.read_text(encoding="utf-8"))
    except (OSError, ValueError):
        return
    if not isinstance(data, dict):
        return
    removed = [event for event in DART_SOUND_EVENTS if event in data]
    if not removed:
        return
    for event in removed:
        data.pop(event, None)
    sounds_json.write_text(
        json.dumps(data, indent=2, sort_keys=True) + "\n", encoding="utf-8")


def prune_rickroll_duplicates(pack_root: Path) -> None:
    """Strip base-pack assets the rickroll pack no longer needs.

    The packs stack, so beer/item models, the HUD font and custom sounds belong
    only to guab-items.zip. Old rickroll bases may still contain them; removing
    them keeps the rickroll download to frames + rickroll.ogg. Darts assets
    (including the target_side block override) are pruned here too, because a
    legacy rickroll base can outlive the removed darts room.
    """
    prune_dart_assets(pack_root)
    keep = {"frame"}
    for relative in ("assets/guab/items", "assets/guab/models/item",
                     "assets/guab/textures/item"):
        directory = pack_root / relative
        if not directory.is_dir():
            continue
        for child in directory.iterdir():
            if child.name in keep:
                continue
            # A top-level frame file, if any, is not part of the generated layout.
            if child.is_dir():
                shutil.rmtree(child, ignore_errors=True)
            else:
                child.unlink(missing_ok=True)

    for relative in ("assets/guab/font", "assets/guab/textures/font"):
        shutil.rmtree(pack_root / relative, ignore_errors=True)

    sounds = pack_root / "assets" / "guab" / "sounds"
    if sounds.is_dir():
        for sound in sounds.glob("*.ogg"):
            if sound.name != "rickroll.ogg":
                sound.unlink(missing_ok=True)

    sounds_json = pack_root / "assets" / "guab" / "sounds.json"
    if sounds_json.is_file():
        try:
            data = json.loads(sounds_json.read_text(encoding="utf-8"))
        except (OSError, ValueError):
            data = {}
        rickroll = data.get("rickroll") if isinstance(data, dict) else None
        if rickroll:
            sounds_json.write_text(
                json.dumps({"rickroll": rickroll}, separators=(",", ":")) + "\n",
                encoding="utf-8")


def install_hud_assets(pack_root: Path, hud_source: Path) -> None:
    """Copy the HUD font and custom sounds into an extracted pack root."""
    if not hud_source.is_dir():
        raise FileNotFoundError(f"HUD source directory not found: {hud_source}")
    for relative in ("assets/guab/font/hud.json", "assets/guab/textures/font/hud.png"):
        source = hud_source / relative
        if not source.is_file():
            raise FileNotFoundError(f"missing HUD asset: {source}")
        destination = pack_root / relative
        destination.parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(source, destination)

    sound_root = pack_root / "assets" / "guab" / "sounds"
    sound_root.mkdir(parents=True, exist_ok=True)
    sounds = sorted((hud_source / "sounds" / "guab").glob("*.ogg"))
    if not sounds:
        raise FileNotFoundError(f"no HUD sounds in {hud_source / 'sounds' / 'guab'}")
    for sound in sounds:
        shutil.copy2(sound, sound_root / sound.name)

    merge_sounds_json(pack_root, hud_source / "sounds.json")
    validate_guab_sounds(pack_root)

    # Generated item definitions, models and textures (cards, chips, UI icons,
    # milk, wedding ring, prank items) live in the HUD source tree and belong
    # in the base guab-items pack. The rickroll pack deliberately does not
    # duplicate them.
    for relative in ("assets/guab/items", "assets/guab/models/item", "assets/guab/textures/item"):
        source = hud_source / relative
        if not source.is_dir():
            continue
        destination = pack_root / relative
        destination.mkdir(parents=True, exist_ok=True)
        for asset in sorted(source.rglob("*")):
            if not asset.is_file():
                continue
            target = destination / asset.relative_to(source)
            target.parent.mkdir(parents=True, exist_ok=True)
            shutil.copy2(asset, target)


def validate_guab_sounds(pack_root: Path) -> None:
    """Fail loudly when a guab sound event points at a file that is not in the pack."""
    target = pack_root / "assets" / "guab" / "sounds.json"
    data = json.loads(target.read_text(encoding="utf-8"))
    for event, definition in data.items():
        for sound in definition.get("sounds", []):
            name = sound["name"]
            namespace, _, path = name.partition(":")
            if not path:
                namespace, path = "guab", namespace
            if namespace != "guab":
                continue
            ogg = pack_root / "assets" / "guab" / "sounds" / f"{path}.ogg"
            if not ogg.is_file():
                raise FileNotFoundError(
                    f"sound event guab:{event} references missing file {ogg}")


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--items-base-dir", default=str(ITEMS_BASE_SOURCE),
        help="base pack directory (default: pack/items)")
    parser.add_argument(
        "--items-base", default=None,
        help="legacy guab-items.zip to extract instead of --items-base-dir")
    parser.add_argument("--rickroll-base", default="/opt/guab-server/resourcepack/rickroll.zip")
    parser.add_argument("--hud-source", default=str(HUD_SOURCE))
    parser.add_argument("--out", default="/tmp/guab-pack")
    parser.add_argument(
        "--preview", default=None, metavar="DIR",
        help="optional directory for flat front-face preview PNGs")
    parser.add_argument(
        "--pack-properties",
        default="/opt/guab-server/data/plugins/GuabRickroll/pack.properties",
        help="GuabRickroll/pack.properties to update with the new rickroll SHA-1")
    parser.add_argument(
        "--no-update-properties", action="store_true",
        help="print the SHA-1/manual command instead of writing pack.properties")
    args = parser.parse_args()

    hud_source = Path(args.hud_source)

    out = Path(args.out)
    shutil.rmtree(out, ignore_errors=True)
    out.mkdir(parents=True)

    with tempfile.TemporaryDirectory() as temporary:
        temporary = Path(temporary)
        items = temporary / "items"
        rickroll = temporary / "rickroll"
        items.mkdir()
        rickroll.mkdir()
        items_base_dir = Path(args.items_base_dir)
        items_base_zip = Path(args.items_base) if args.items_base else None
        if items_base_zip is not None:
            if not items_base_zip.is_file():
                raise SystemExit(
                    f"items base ZIP not found: {items_base_zip} "
                    "(pass --items-base or omit it to use --items-base-dir)")
            with zipfile.ZipFile(items_base_zip) as archive:
                archive.extractall(items)
        elif items_base_dir.is_dir():
            shutil.copytree(items_base_dir, items, dirs_exist_ok=True)
        else:
            raise SystemExit(
                "items base not found: expected a directory at "
                f"{items_base_dir} or a ZIP via --items-base")
        # Legacy bases can still contain the removed darts models and sounds.
        prune_dart_assets(items)
        # The rickroll zip is delivered stacked on top of guab-items, so it gets
        # no duplicated beer, icon, HUD font or custom sounds.  Keep the
        # extracted base (frames, rickroll.ogg, pack metadata) as-is.
        with zipfile.ZipFile(args.rickroll_base) as archive:
            archive.extractall(rickroll)
        prune_rickroll_duplicates(rickroll)

        beer_dir = items / "assets/guab/textures/item"
        item_models = items / "assets/guab/models/item"
        item_definitions = items / "assets/guab/items"
        for directory in (beer_dir, item_models, item_definitions):
            directory.mkdir(parents=True, exist_ok=True)

        # Generic pint first, then every brand.  The texture, 3D model and item
        # definition all use the same base name (guab:item/beer[_brand]).
        pint_image, pint_info = pint_texture()
        pint_image.save(beer_dir / "beer.png", optimize=True)
        write_json(item_models / "beer.json",
                   build_beer_model(pint_image, "guab:item/beer"))
        write_json(item_definitions / "beer.json", item_definition("guab:item/beer"))
        print(f"beer: {describe_texture(pint_info)}")

        for name, url in BRAND_IMAGES.items():
            if name in LABEL_FALLBACK:
                texture = brand_label_texture(name)
                info = {"cutout": True, "label": True}
            else:
                texture, info = product_texture(download(url))
            texture.save(beer_dir / f"beer_{name}.png", optimize=True)
            write_json(item_models / f"beer_{name}.json",
                       build_beer_model(texture, f"guab:item/beer_{name}"))
            write_json(item_definitions / f"beer_{name}.json",
                       item_definition(f"guab:item/beer_{name}"))
            print(f"beer_{name}: {describe_texture(info)}")

        icon = Image.new("RGBA", (128, 128), (24, 22, 20, 255))
        ImageDraw.Draw(icon).rectangle(
            (0, 0, 127, 127), outline=(120, 96, 44, 255), width=2)
        pint = Image.open(beer_dir / "beer.png").convert("RGBA")
        bbox = pint.getchannel("A").getbbox()
        if bbox:
            pint = pint.crop(bbox)
        pint.thumbnail((100, 112), Image.LANCZOS)
        icon.alpha_composite(
            pint, ((128 - pint.width) // 2, (128 - pint.height) // 2))
        icon.save(items / "pack.png", optimize=True)

        # HUD font and custom sounds belong to the stacked guab-items pack only.
        install_hud_assets(items, hud_source)
        prune_dart_assets(items)

        # Validate the items pack, then whatever the rickroll base supplied
        # (its frame definitions/models).  rickroll no longer carries beer, HUD
        # or custom-sound assets, so nothing here should expect guab-items
        # assets inside it.
        validate_pack(items)
        validate_pack(rickroll)

        if args.preview:
            write_previews(items, Path(args.preview))

        items_zip = out / "guab-items.zip"
        rickroll_zip = out / "rickroll.zip"
        write_zip(items, items_zip)
        write_zip(rickroll, rickroll_zip)

    validate_written_zip(items_zip)
    validate_written_zip(rickroll_zip)
    rickroll_sha1 = sha1(rickroll_zip)

    print(f"{items_zip}  {items_zip.stat().st_size} bytes  sha1={sha1(items_zip)}")
    print(f"{rickroll_zip}  {rickroll_zip.stat().st_size} bytes  sha1={rickroll_sha1}")

    properties = Path(args.pack_properties)
    if args.no_update_properties:
        report_properties(properties, rickroll_sha1)
    else:
        try:
            update_pack_properties(properties, rickroll_sha1, rickroll_zip)
        except (OSError, ValueError) as error:
            print(f"Could not update {properties}: {error}")
            report_properties(properties, rickroll_sha1)
        else:
            print(f"updated {properties} sha1={rickroll_sha1}")

    print("server.properties resource-pack-sha1 for guab-items.zip: "
          f"{sha1(items_zip)}")
    print("server.properties resource-pack-sha1 for rickroll.zip: "
          f"{rickroll_sha1}")


if __name__ == "__main__":
    main()
