#!/usr/bin/env python3
"""Recut an installed rickroll pack without the source video.

Keeps the frames and audio between --start and --start + --duration, renumbers
the frames from 0001 and writes a fresh zip plus matching pack.properties. Use
this when the one-minute source MP4 is unavailable; a brand-new pack built with
`tools/build-rickroll-pack.sh` from an already-trimmed clip (ffmpeg -ss 10 -t 30)
produces the same layout.

    tools/trim-rickroll-pack.py --pack rickroll.zip --start 10 --duration 30 \
        --out build/rickroll.zip --properties build/pack.properties

The result is validated with `tools/verify-rickroll-pack.py`.
"""

from __future__ import annotations

import argparse
import hashlib
import json
import os
import subprocess
import sys
import tempfile
import zipfile
from pathlib import Path

FRAME_DIRS = (
    "assets/guab/items/frame/",
    "assets/guab/models/item/frame/",
    "assets/guab/textures/item/frame/",
)
SOUND = "assets/guab/sounds/rickroll.ogg"


def frame_names(pack: zipfile.ZipFile) -> list[str]:
    prefix = FRAME_DIRS[0]
    return sorted(
        name for name in pack.namelist()
        if name.startswith(prefix) and name.endswith(".json")
    )


def chain(pack: zipfile.ZipFile, frame: str) -> tuple[str, str]:
    """Resolves item definition -> model -> texture for one frame."""
    item = json.loads(pack.read(frame))
    model_ref = item["model"]["model"]
    namespace, _, path = model_ref.partition(":")
    model_name = f"assets/{namespace}/models/{path}.json"
    model = json.loads(pack.read(model_name))
    return model_name, model["textures"]["layer0"]


def trim_audio(source: bytes, start: float, duration: float) -> bytes:
    with tempfile.TemporaryDirectory() as work:
        src = Path(work, "in.ogg")
        dst = Path(work, "out.ogg")
        src.write_bytes(source)
        subprocess.run(
            ["ffmpeg", "-loglevel", "error", "-y", "-ss", str(start), "-t", str(duration),
             "-i", str(src), "-c:a", "libvorbis", "-q:a", "5", str(dst)],
            check=True,
        )
        return dst.read_bytes()


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    default_pack = Path(os.environ.get("PACK_DIR", ""), "rickroll.zip") \
        if os.environ.get("PACK_DIR") else None
    parser.add_argument("--pack", type=Path, default=default_pack,
                        help="source pack (default: $PACK_DIR/rickroll.zip)")
    parser.add_argument("--start", type=float, default=10.0,
                        help="clip start in the video, seconds (default: 10)")
    parser.add_argument("--duration", type=float, default=30.0,
                        help="clip length, seconds (default: 30)")
    parser.add_argument("--fps", type=int, default=12, help="frames per second (default: 12)")
    parser.add_argument("--out", type=Path, required=True, help="zip to write")
    parser.add_argument("--properties", type=Path,
                        help="pack.properties to write next to the zip")
    args = parser.parse_args()

    if args.pack is None or not args.pack.is_file():
        parser.error("no source pack: pass --pack or set PACK_DIR")
    if args.start < 0 or args.duration <= 0 or args.fps < 1:
        parser.error("start must be >= 0, duration > 0 and fps >= 1")

    first = round(args.start * args.fps) + 1
    count = round(args.duration * args.fps)

    with zipfile.ZipFile(args.pack) as source:
        frames = frame_names(source)
        if not frames:
            print("source pack has no frames", file=sys.stderr)
            return 1
        last = first + count - 1
        if first < 1 or last > len(frames):
            print(f"clip needs frames {first}..{last}, pack has {len(frames)}", file=sys.stderr)
            return 1

        seen: dict[str, str] = {}
        new_frames: dict[str, bytes] = {}
        for index in range(1, count + 1):
            model_name, texture_ref = chain(source, frames[first + index - 2])
            namespace, _, texture = texture_ref.partition(":")
            texture_name = f"assets/{namespace}/textures/{texture}.png"
            digest = hashlib.sha1(source.read(texture_name)).hexdigest()
            canon = seen.setdefault(digest, f"{index:04d}")
            suffix = f"{canon}.json"
            new_frames[f"assets/guab/items/frame/{index:04d}.json"] = json.dumps(
                {"model": {"type": "minecraft:model", "model": f"guab:item/frame/{canon}"}},
                separators=(",", ":"),
            ).encode()
            new_frames[f"assets/guab/models/item/frame/{suffix}"] = json.dumps(
                {"parent": "minecraft:item/generated",
                 "textures": {"layer0": f"guab:item/frame/{canon}"}},
                separators=(",", ":"),
            ).encode()
            new_frames[f"assets/guab/textures/item/frame/{canon}.png"] = source.read(texture_name)

        others = {
            name: source.read(name) for name in source.namelist()
            if not name.endswith("/") and not name.startswith(FRAME_DIRS)
        }
        audio = SOUND in others

    if audio:
        others[SOUND] = trim_audio(others[SOUND], args.start, args.duration)

    args.out.parent.mkdir(parents=True, exist_ok=True)
    with zipfile.ZipFile(args.out, "w", zipfile.ZIP_DEFLATED) as target:
        for name in sorted({**others, **new_frames}):
            payload = others.get(name, new_frames.get(name))
            if payload is not None:
                target.writestr(name, payload)

    digest = hashlib.sha1(args.out.read_bytes()).hexdigest()
    properties = (f"frames={count}\nfps={args.fps}\nduration={round(args.duration)}\n"
                  f"sha1={digest}\naudio={1 if audio else 0}\n")
    if args.properties:
        args.properties.parent.mkdir(parents=True, exist_ok=True)
        args.properties.write_text(properties, encoding="utf-8")

    print(f"{args.out}  {args.out.stat().st_size / 1024 / 1024:.1f} MB")
    print(f"  clip      {args.start:g}s-{args.start + args.duration:g}s "
          f"(frames {first}..{last} of {len(frames)})")
    print(f"  frames    {count} @ {args.fps}fps, {len(seen)} unique textures")
    print(f"  sha1      {digest}")
    print(properties, end="")
    return 0


if __name__ == "__main__":
    sys.exit(main())
