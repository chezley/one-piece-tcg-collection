#!/usr/bin/env python3
"""Writes the block table the apps check Standard rotation against.

OnePieceTCG/OnePieceTCG/Rotation/blocks.json maps every card number to the
block number printed on it (the highest one when a reprint carries a newer
block, see fetch_catalog.py), from the catalog in CatalogData/. Cards without a
printed block number (Super Parallel Rares are "X") are left out: the apps
treat them as legal.

The iOS app bundles the file, the Android build copies it into its assets and
the website gets the same numbers from its catalog (web/scripts/sync-data.mjs).
web/src/lib/rotation.test.ts fails when the file doesn't match the catalog.

fetch_catalog.py runs this after writing the catalog; run it by hand after
editing CatalogData/:

    python3 tools/build_blocks.py
"""
from __future__ import annotations

import glob
import json
import os

APP_DIR = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "OnePieceTCG", "OnePieceTCG")
CATALOG_DIR = os.path.join(APP_DIR, "CatalogData")
OUT = os.path.join(APP_DIR, "Rotation", "blocks.json")


def blocks(catalog_dir: str = CATALOG_DIR) -> dict[str, int]:
    out: dict[str, int] = {}
    for path in sorted(glob.glob(os.path.join(catalog_dir, "*.json"))):
        with open(path, encoding="utf-8") as f:
            for card in json.load(f)["cards"]:
                block = card.get("blockIcon")
                if isinstance(block, int):
                    out[card["id"]] = max(block, out.get(card["id"], block))
    return dict(sorted(out.items()))


def main() -> int:
    table = blocks()
    os.makedirs(os.path.dirname(OUT), exist_ok=True)
    with open(OUT, "w", encoding="utf-8") as f:
        json.dump(table, f, indent=0, separators=(",", ":"))
        f.write("\n")
    print(f"wrote blocks for {len(table)} cards -> {os.path.relpath(OUT)}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
