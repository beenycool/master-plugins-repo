#!/usr/bin/env python3
"""Safely merge GuabItems branded pints into an SShop v2 ``shop.yml``.

The items plugin exports the 16 branded beers as a normal SShop v2 file:

    version: 2
    items:
      "0":
        price: 25
        item:
          ==: org.bukkit.inventory.ItemStack
          ...

This tool keeps every existing SShop product and all decor untouched. A beer
that is already in the shop (matched by its ``guabitems:beer_brand`` persistent
data tag) is updated in place; a new beer gets the next free product slot 0-20.
Nothing is written unless the whole merge fits, and the original shop.yml is
copied to a timestamped backup first.

Usage:
    python3 tools/merge-sshop-beer.py --shop plugins/SShop/shop.yml \
        --beers plugins/GuabItems/beer-shop.yml [--dry-run] [--backup-dir DIR]
"""

from __future__ import annotations

import argparse
import datetime as _datetime
import os
import re
import shutil
import stat
import sys
import tempfile
from dataclasses import dataclass
from pathlib import Path
from typing import Any, Dict, List, Optional, Sequence, Set, Tuple

try:
    import yaml
except ImportError:  # pragma: no cover - environment problem, not tool logic
    sys.stderr.write("error: PyYAML is required (python3 -m pip install PyYAML)\n")
    raise SystemExit(2)

SLOT_MIN = 0
SLOT_MAX = 20
BRAND_NAMESPACE = "guabitems"
BRAND_KEY = "beer_brand"
_MAX_PRICE = 10**15

_BRAND_TEXT_RE = re.compile(
    r"(?:guabitems:)?beer_brand\b[\"']?\s*[:=]\s*[\"']?([A-Za-z0-9_.-]+)",
    re.IGNORECASE,
)
_SLOT_RE = re.compile(r"^\s*(\d+)\s*$")


class MergeError(Exception):
    """A validation or planning failure that should abort without writing."""


@dataclass(frozen=True)
class Beer:
    slot: int
    price: int
    item: Dict[str, Any]
    brand: Optional[str]


@dataclass(frozen=True)
class Change:
    action: str  # "add" or "replace"
    slot: int
    beer: Beer
    old_price: Any = None


# ---------------------------------------------------------------------------
# Loading and validation


def _load_yaml(path_text: str, label: str) -> Tuple[Dict[str, Any], Path]:
    path = Path(path_text).expanduser()
    if not path.exists():
        raise MergeError(f"{label} file not found: {path}")
    if not path.is_file():
        raise MergeError(f"{label} path is not a file: {path}")
    try:
        with path.open("r", encoding="utf-8") as handle:
            data = yaml.safe_load(handle)
    except (OSError, UnicodeError) as exc:
        raise MergeError(f"could not read {label} file {path}: {exc}") from exc
    except yaml.YAMLError as exc:
        raise MergeError(f"could not parse {label} YAML {path}: {exc}") from exc
    if not isinstance(data, dict):
        raise MergeError(f"{label} file {path} must contain a YAML mapping at the top level")
    return data, path


def _check_version(data: Dict[str, Any], label: str, path: Path) -> None:
    version = data.get("version")
    if isinstance(version, bool):
        valid = False
    elif isinstance(version, int):
        valid = version == 2
    elif isinstance(version, str):
        valid = version.strip() == "2"
    else:
        valid = False
    if not valid:
        raise MergeError(f"{label} file {path} must declare 'version: 2' (found {version!r})")


def _items_mapping(
    data: Dict[str, Any], label: str, path: Path, *, required: bool
) -> Dict[Any, Any]:
    if "items" not in data or data["items"] is None:
        if required:
            raise MergeError(f"{label} file {path} has no 'items' mapping")
        return {}
    items = data["items"]
    if not isinstance(items, dict):
        raise MergeError(f"{label} file {path} has an 'items' value that is not a mapping")
    return items


def _slot_number(key: Any) -> Optional[int]:
    if isinstance(key, bool):
        return None
    if isinstance(key, int):
        return key
    if isinstance(key, str):
        match = _SLOT_RE.match(key)
        if match:
            return int(match.group(1))
    return None


def _price(value: Any) -> Optional[int]:
    if isinstance(value, bool):
        return None
    if isinstance(value, int):
        price = value
    elif isinstance(value, float) and value.is_integer():
        price = int(value)
    elif isinstance(value, str) and re.fullmatch(r"\s*\d+\s*", value):
        price = int(value.strip())
    else:
        return None
    if price < 1 or price > _MAX_PRICE:
        return None
    return price


def _brand_key(key: Any) -> bool:
    """True for PDC-style keys such as ``guabitems:beer_brand``."""
    if not isinstance(key, str):
        return False
    tail = key.strip().lower().rsplit(".", 1)[-1]
    return tail in (BRAND_KEY, f"{BRAND_NAMESPACE}:{BRAND_KEY}")


def _brand_text(value: Any) -> Optional[str]:
    if value is None or isinstance(value, bool):
        return None
    if isinstance(value, (str, int, float)):
        text = str(value).strip()
        return text or None
    if isinstance(value, dict):
        for key in ("value", "brand", "id", "name"):
            if key in value:
                found = _brand_text(value[key])
                if found:
                    return found
    if isinstance(value, (list, tuple)):
        for entry in value:
            found = _brand_text(entry)
            if found:
                return found
    return None


def _normalise_brand(value: Any) -> Optional[str]:
    found = _brand_text(value)
    return found.lower() if found else None


def _inspect_beer_item(item: Any) -> Tuple[bool, Optional[str]]:
    """Return ``(looks_like_a_beer, brand)`` for a serialised ItemStack.

    The normal path is a PDC value under ``meta.PublicBukkitValues`` or Paper's
    ``components.minecraft:custom_data``. The walk also copes with a custom_data
    payload nested in a string (SNBT/JSON) and with the ``item_type: beer`` /
    ``beer_style`` markers, so slot-order fallback still has something to work
    with when the custom-data nesting changes.
    """
    marker = False
    brands: List[str] = []

    def walk(node: Any) -> None:
        nonlocal marker
        if isinstance(node, dict):
            for key, value in node.items():
                key_text = key.strip().lower() if isinstance(key, str) else ""
                tail = key_text.rsplit(".", 1)[-1]
                if _brand_key(key):
                    marker = True
                    brand = _normalise_brand(value)
                    if brand:
                        brands.append(brand)
                elif tail in ("item_type", "type") and isinstance(value, str):
                    if value.strip().lower() == "beer":
                        marker = True
                elif tail in ("beer_style", "beer_brand_name"):
                    marker = True
                    brand = _normalise_brand(value)
                    if brand:
                        brands.append(brand)
                elif tail == "item_model" and isinstance(value, str):
                    if value.strip().lower().startswith("guab:beer"):
                        marker = True
                walk(value)
        elif isinstance(node, (list, tuple)):
            for value in node:
                walk(value)
        elif isinstance(node, str):
            if re.search(r"(?:guabitems:)?beer_brand\b", node, re.IGNORECASE):
                marker = True
                match = _BRAND_TEXT_RE.search(node)
                if match:
                    brand = _normalise_brand(match.group(1))
                    if brand:
                        brands.append(brand)

    walk(item)
    return marker, brands[0] if brands else None


def load_beers(path_text: str) -> Tuple[List[Beer], Path]:
    data, path = _load_yaml(path_text, "beers")
    _check_version(data, "beers", path)
    items = _items_mapping(data, "beers", path, required=True)
    if not items:
        raise MergeError(f"beers file {path} contains no items")

    beers: List[Beer] = []
    seen_slots: Set[int] = set()
    seen_brands: Dict[str, int] = {}
    for key, entry in items.items():
        slot = _slot_number(key)
        label = f"beers item {key!r}"
        if slot is None:
            raise MergeError(f"{label}: slot key is not a number")
        if not SLOT_MIN <= slot <= SLOT_MAX:
            raise MergeError(f"{label}: slot {slot} is outside the SShop product range 0-{SLOT_MAX}")
        if slot in seen_slots:
            raise MergeError(f"{label}: duplicate beer slot {slot}")
        seen_slots.add(slot)
        if not isinstance(entry, dict):
            raise MergeError(f"{label}: entry must be a mapping with 'price' and 'item'")
        price = _price(entry.get("price"))
        if price is None:
            raise MergeError(
                f"{label}: price must be an integer from 1 to {_MAX_PRICE} "
                f"(found {entry.get('price')!r})"
            )
        item = entry.get("item")
        if not isinstance(item, dict) or not item:
            raise MergeError(f"{label}: missing or invalid 'item' mapping")
        _marker, brand = _inspect_beer_item(item)
        if brand:
            if brand in seen_brands:
                raise MergeError(
                    f"{label}: beer brand {brand!r} also appears in slot {seen_brands[brand]}"
                )
            seen_brands[brand] = slot
        beers.append(Beer(slot=slot, price=price, item=item, brand=brand))

    beers.sort(key=lambda beer: beer.slot)
    return beers, path


def load_shop(path_text: str) -> Tuple[Dict[str, Any], Dict[Any, Any], Dict[Any, Any], Path]:
    data, path = _load_yaml(path_text, "shop")
    _check_version(data, "shop", path)
    items = _items_mapping(data, "shop", path, required=False)
    decor = data.get("decor")
    if decor is None:
        decor = {}
    if not isinstance(decor, dict):
        raise MergeError(f"shop file {path} has a 'decor' value that is not a mapping")
    return data, items, decor, path


# ---------------------------------------------------------------------------
# Planning


def plan_merge(
    items: Dict[Any, Any], decor: Dict[Any, Any], beers: Sequence[Beer]
) -> Tuple[List[Change], int, Set[Any]]:
    """Update ``items`` in memory and return (changes, existing kept, slots used).

    ``decor`` is accepted for context but deliberately ignored when choosing
    product slots: SShop decor keys are frame inventory slots, not product slots.
    """
    original_keys = list(items.keys())
    occupied: Set[int] = set()
    for key in items:
        slot = _slot_number(key)
        if slot is not None and SLOT_MIN <= slot <= SLOT_MAX:
            occupied.add(slot)
    # decor.<slot> keys are raw chest/frame inventory slots (0-44), not product
    # slots. Only items.<slot> 0-20 occupies the product grid; decor is preserved
    # separately and must never make a product slot look taken.
    _ = decor

    # slot -> (key, beer-ish?, brand)
    shop_slots: Dict[int, Tuple[Any, bool, Optional[str]]] = {}
    beer_slots_by_brand: Dict[str, List[int]] = {}
    for key, entry in items.items():
        slot = _slot_number(key)
        if slot is None or not SLOT_MIN <= slot <= SLOT_MAX:
            continue
        item = entry.get("item") if isinstance(entry, dict) else None
        looks_beer, brand = _inspect_beer_item(item) if item is not None else (False, None)
        shop_slots.setdefault(slot, (key, looks_beer, brand))
        if looks_beer and brand:
            beer_slots_by_brand.setdefault(brand, []).append(slot)

    used_shop_slots: Set[int] = set()
    replaced_keys: Set[Any] = set()
    assigned_slots: Set[int] = set()
    changes: List[Change] = []

    for beer in beers:
        target: Optional[int] = None

        # Primary match: the same brand anywhere in the shop.
        if beer.brand:
            for slot in beer_slots_by_brand.get(beer.brand, []):
                if slot not in used_shop_slots:
                    target = slot
                    break

        # Fallback for a differently nested/unknown custom_data payload: use
        # the export's slot order, but only when that shop slot is beer-shaped
        # and at least one side has no brand to contradict the match.
        if target is None:
            slot_info = shop_slots.get(beer.slot)
            if slot_info is not None and slot_info[1] and beer.slot not in used_shop_slots:
                shop_brand = slot_info[2]
                if beer.brand is None or shop_brand is None:
                    target = beer.slot

        if target is not None:
            key, _looks_beer, _shop_brand = shop_slots[target]
            old_entry = items.get(key)
            old_price = old_entry.get("price") if isinstance(old_entry, dict) else None
            if isinstance(old_entry, dict):
                old_entry["price"] = beer.price
                old_entry["item"] = beer.item
            else:
                items[key] = {"price": beer.price, "item": beer.item}
            replaced_keys.add(key)
            used_shop_slots.add(target)
            assigned_slots.add(target)
            changes.append(Change("replace", target, beer, old_price))
            continue

        free_slot = next(
            (
                slot
                for slot in range(SLOT_MIN, SLOT_MAX + 1)
                if slot not in occupied and slot not in used_shop_slots
            ),
            None,
        )
        if free_slot is None:
            raise MergeError(
                f"no free SShop product slot in {SLOT_MIN}-{SLOT_MAX}; "
                "aborting without writing (decor and existing items were left untouched)"
            )

        items[str(free_slot)] = {"price": beer.price, "item": beer.item}
        occupied.add(free_slot)
        assigned_slots.add(free_slot)
        changes.append(Change("add", free_slot, beer))

    existing_kept = len(original_keys) - len(replaced_keys)
    return changes, existing_kept, assigned_slots


# ---------------------------------------------------------------------------
# Writing


def _timestamped_backup(shop_path: Path, backup_dir: Path) -> Path:
    backup_dir.mkdir(parents=True, exist_ok=True)
    stamp = _datetime.datetime.now().strftime("%Y%m%d-%H%M%S")
    candidate = backup_dir / f"{shop_path.name}.bak-{stamp}"
    counter = 1
    while candidate.exists():
        candidate = backup_dir / f"{shop_path.name}.bak-{stamp}-{counter}"
        counter += 1
    shutil.copy2(shop_path, candidate)
    return candidate


def _write_atomically(shop_path: Path, data: Dict[str, Any]) -> None:
    payload = yaml.safe_dump(
        data,
        sort_keys=False,
        allow_unicode=True,
        default_flow_style=False,
        width=1_000_000,
    )
    if not payload.endswith("\n"):
        payload += "\n"

    mode = stat.S_IMODE(shop_path.stat().st_mode)
    descriptor, temp_name = tempfile.mkstemp(
        prefix=f".{shop_path.name}.", suffix=".tmp", dir=str(shop_path.parent)
    )
    try:
        with os.fdopen(descriptor, "w", encoding="utf-8", newline="\n") as handle:
            handle.write(payload)
            handle.flush()
            os.fsync(handle.fileno())
        os.chmod(temp_name, mode)
        os.replace(temp_name, shop_path)
    except BaseException:
        try:
            os.unlink(temp_name)
        except OSError:
            pass
        raise


# ---------------------------------------------------------------------------
# CLI


def _summary(changes: Sequence[Change], existing_kept: int, slots_used: Set[int]) -> str:
    added = sum(1 for change in changes if change.action == "add")
    replaced = sum(1 for change in changes if change.action == "replace")
    slots = ", ".join(str(slot) for slot in sorted(slots_used)) or "none"
    return (
        f"Summary: existing items kept: {existing_kept}, beers added: {added}, "
        f"beers replaced: {replaced}, slots used: {slots}"
    )


def _print_plan(changes: Sequence[Change]) -> None:
    if not changes:
        print("Plan: nothing to change.")
        return
    print("Plan:")
    for change in changes:
        brand = change.beer.brand or f"slot-{change.beer.slot}"
        if change.action == "add":
            print(f"  add     slot {change.slot:2d}  {brand}  price {change.beer.price}")
        else:
            print(
                f"  replace slot {change.slot:2d}  {brand}  "
                f"price {change.old_price!r} -> {change.beer.price}"
            )


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        description="Merge GuabItems branded beers into an SShop v2 shop.yml without "
        "overwriting existing products or decor."
    )
    parser.add_argument("--shop", required=True, help="live plugins/SShop/shop.yml")
    parser.add_argument("--beers", required=True, help="GuabItems beer-shop.yml export")
    parser.add_argument(
        "--dry-run",
        action="store_true",
        help="print the planned slot assignments and changes without writing",
    )
    parser.add_argument(
        "--backup-dir",
        help="directory for the timestamped shop.yml backup (default: next to shop.yml)",
    )
    return parser


def main(argv: Optional[Sequence[str]] = None) -> int:
    args = build_parser().parse_args(argv)
    try:
        beers, beers_path = load_beers(args.beers)
        shop_data, shop_items, decor, shop_path = load_shop(args.shop)

        changes, existing_kept, slots_used = plan_merge(shop_items, decor, beers)

        if args.dry_run:
            print(f"Dry run: {shop_path} would be updated from {beers_path}.")
            _print_plan(changes)
            print(_summary(changes, existing_kept, slots_used))
            print("No files written (dry run).")
            return 0

        backup_dir = Path(args.backup_dir).expanduser() if args.backup_dir else shop_path.parent
        backup_path = _timestamped_backup(shop_path, backup_dir)
        _write_atomically(shop_path, shop_data)

        print(f"Backup: {backup_path}")
        print(f"Updated: {shop_path}")
        print(_summary(changes, existing_kept, slots_used))
        return 0
    except MergeError as exc:
        print(f"error: {exc}", file=sys.stderr)
        return 1
    except OSError as exc:
        print(f"error: {exc}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    raise SystemExit(main())
