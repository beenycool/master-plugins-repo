#!/usr/bin/env python3
"""Tests for tools/merge-sshop-beer.py.

Run with:
    python3 tools/test_merge_sshop_beer.py -v
"""

from __future__ import annotations

import subprocess
import sys
import tempfile
import unittest
from pathlib import Path
from typing import Any, Dict, Iterable

import yaml

SCRIPT = Path(__file__).resolve().with_name("merge-sshop-beer.py")


def beer_item(brand: str, nested: str = "public") -> Dict[str, Any]:
    if nested == "public":
        meta = {
            "display-name": f'{{"text":"{brand}"}}',
            "PublicBukkitValues": {"guabitems:beer_brand": brand},
        }
    elif nested == "components":
        meta = {
            "display-name": f'{{"text":"{brand}"}}',
            "components": {
                "minecraft:custom_data": {"guabitems:beer_brand": brand},
            },
        }
    else:
        raise ValueError(nested)
    return {
        "==": "org.bukkit.inventory.ItemStack",
        "v": 4189,
        "type": "GLASS_BOTTLE",
        "meta": meta,
    }


def plain_item(material: str = "DIAMOND") -> Dict[str, Any]:
    return {
        "==": "org.bukkit.inventory.ItemStack",
        "v": 4189,
        "type": material,
        "meta": {"display-name": f'{{"text":"{material}"}}'},
    }


def beer_entry(brand: str, price: int, nested: str = "public") -> Dict[str, Any]:
    return {"price": price, "item": beer_item(brand, nested)}


def beer_doc(brands: Iterable[str], start: int = 0) -> Dict[str, Any]:
    items = {}
    for offset, brand in enumerate(brands):
        items[str(start + offset)] = beer_entry(brand, 20 + offset)
    return {"version": 2, "items": items}


def shop_doc(
    items: Dict[str, Any], decor: Dict[str, Any] | None = None
) -> Dict[str, Any]:
    doc: Dict[str, Any] = {"version": 2}
    if decor is not None:
        doc["decor"] = decor
    doc["items"] = items
    return doc


def write_yaml(path: Path, data: Dict[str, Any]) -> None:
    path.write_text(
        yaml.safe_dump(data, sort_keys=False, allow_unicode=True), encoding="utf-8"
    )


def read_yaml(path: Path) -> Dict[str, Any]:
    with path.open("r", encoding="utf-8") as handle:
        return yaml.safe_load(handle)


def brand_of(entry: Dict[str, Any]) -> str:
    meta = entry["item"]["meta"]
    if "PublicBukkitValues" in meta:
        return meta["PublicBukkitValues"]["guabitems:beer_brand"]
    return meta["components"]["minecraft:custom_data"]["guabitems:beer_brand"]


class MergeSShopBeerTest(unittest.TestCase):
    def setUp(self) -> None:
        self.tempdir = tempfile.TemporaryDirectory(prefix="merge-sshop-beer-test-")
        self.root = Path(self.tempdir.name)
        self.shop = self.root / "shop.yml"
        self.beers = self.root / "beer-shop.yml"

    def tearDown(self) -> None:
        self.tempdir.cleanup()

    def run_tool(self, *extra: str) -> subprocess.CompletedProcess[str]:
        return subprocess.run(
            [
                sys.executable,
                str(SCRIPT),
                "--shop",
                str(self.shop),
                "--beers",
                str(self.beers),
                *extra,
            ],
            capture_output=True,
            text=True,
            check=False,
        )

    def backups(self) -> list[Path]:
        return sorted(self.root.glob("shop.yml.bak-*"))

    def test_free_slots_skip_existing_items_but_not_decor(self) -> None:
        original_item_0 = {"price": 500, "item": plain_item("DIAMOND")}
        original_item_1 = {"price": 50, "item": plain_item("EMERALD")}
        original_decor = {
            "2": "YELLOW_STAINED_GLASS_PANE",
            "8": "BLACK_STAINED_GLASS_PANE",
        }
        original_shop = {
            "version": 2,
            "decor": original_decor,
            "items": {"0": original_item_0, "1": original_item_1},
        }
        write_yaml(self.shop, original_shop)
        original_bytes = self.shop.read_bytes()
        write_yaml(self.beers, beer_doc(["lager", "stout"]))

        result = self.run_tool()

        self.assertEqual(result.returncode, 0, result.stderr)
        merged = read_yaml(self.shop)
        self.assertEqual(merged["decor"], original_decor)
        self.assertEqual(merged["items"]["0"], original_item_0)
        self.assertEqual(merged["items"]["1"], original_item_1)
        self.assertEqual(brand_of(merged["items"]["2"]), "lager")
        self.assertEqual(brand_of(merged["items"]["3"]), "stout")
        self.assertIn("beers added: 2", result.stdout)
        self.assertIn("beers replaced: 0", result.stdout)
        self.assertIn("existing items kept: 2", result.stdout)
        self.assertIn("slots used: 2, 3", result.stdout)

        backups = self.backups()
        self.assertEqual(len(backups), 1)
        self.assertEqual(backups[0].read_bytes(), original_bytes)

    def test_existing_brand_is_replaced_in_place(self) -> None:
        original_ring = {"price": 500, "item": plain_item("DIAMOND")}
        write_yaml(
            self.shop,
            shop_doc(
                {
                    "0": original_ring,
                    "6": beer_entry("lager", 10),
                }
            ),
        )
        write_yaml(self.beers, beer_doc(["lager"]))

        result = self.run_tool()

        self.assertEqual(result.returncode, 0, result.stderr)
        merged = read_yaml(self.shop)
        self.assertEqual(set(merged["items"]), {"0", "6"})
        self.assertEqual(merged["items"]["0"], original_ring)
        self.assertEqual(merged["items"]["6"]["price"], 20)
        self.assertEqual(brand_of(merged["items"]["6"]), "lager")
        self.assertIn("beers added: 0", result.stdout)
        self.assertIn("beers replaced: 1", result.stdout)
        self.assertIn("slots used: 6", result.stdout)

    def test_no_free_slot_aborts_without_writing(self) -> None:
        full_items = {
            str(slot): {"price": 10 + slot, "item": plain_item("STONE")}
            for slot in range(21)
        }
        write_yaml(self.shop, shop_doc(full_items))
        before = self.shop.read_bytes()
        write_yaml(
            self.beers,
            beer_doc(
                [
                    "stella",
                    "carling",
                    "fosters",
                    "sanmiguel",
                    "peroni",
                    "moretti",
                    "heineken",
                    "corona",
                    "budweiser",
                    "guinness",
                    "johnsmiths",
                    "londonpride",
                    "strongbow",
                    "thatchers",
                    "alcohol_free",
                    "baileys_lime",
                ]
            ),
        )

        result = self.run_tool()

        self.assertNotEqual(result.returncode, 0)
        self.assertIn("no free SShop product slot", result.stderr)
        self.assertEqual(self.shop.read_bytes(), before)
        self.assertEqual(self.backups(), [])

    def test_dry_run_plans_without_writing(self) -> None:
        write_yaml(
            self.shop,
            shop_doc({"0": {"price": 500, "item": plain_item("DIAMOND")}}, {"1": "BLACK_STAINED_GLASS_PANE"}),
        )
        before = self.shop.read_bytes()
        write_yaml(self.beers, beer_doc(["lager"]))

        result = self.run_tool("--dry-run")

        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertIn("add     slot  1", result.stdout)
        self.assertIn("No files written (dry run).", result.stdout)
        self.assertEqual(self.shop.read_bytes(), before)
        self.assertEqual(self.backups(), [])
        self.assertEqual(
            sorted(path.name for path in self.root.iterdir()),
            ["beer-shop.yml", "shop.yml"],
        )

    def test_components_nested_brand_is_replaced_in_place(self) -> None:
        write_yaml(
            self.shop,
            shop_doc({"5": beer_entry("lager", 10, nested="components")}),
        )
        write_yaml(self.beers, beer_doc(["lager"]))

        result = self.run_tool()

        self.assertEqual(result.returncode, 0, result.stderr)
        merged = read_yaml(self.shop)
        self.assertEqual(set(merged["items"]), {"5"})
        self.assertEqual(merged["items"]["5"]["price"], 20)
        self.assertEqual(brand_of(merged["items"]["5"]), "lager")
        self.assertIn("beers replaced: 1", result.stdout)

    def test_invalid_beer_price_is_rejected(self) -> None:
        write_yaml(self.shop, shop_doc({}))
        doc = beer_doc(["lager"])
        doc["items"]["0"]["price"] = 0
        write_yaml(self.beers, doc)

        result = self.run_tool()

        self.assertNotEqual(result.returncode, 0)
        self.assertIn("price must be an integer", result.stderr)
        self.assertEqual(self.backups(), [])


if __name__ == "__main__":
    unittest.main(verbosity=2)
