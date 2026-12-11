#!/usr/bin/env python3
"""Build demo/deck-builder-demo.html: a standalone, single-file web mock-up of
the iOS Decks tab, for previewing the deck builder without Xcode.

It inlines the bundled card catalog (CatalogData/*.json) and play-rate data
(PlayRates/playrates.json) into demo/template.html, plus small JPEG
thumbnails for the cards passed with --art.

Card art: Bandai's image server sends `Cross-Origin-Resource-Policy:
same-site`, so browsers won't show its images on other sites; the demo embeds
thumbnails instead. Keep --art short: the demo is meant to stay small enough
for in-app preview panels (a few hundred KB). Needs Pillow for thumbnails;
without it the demo is built with colored tiles only.

Usage:
    python3 tools/build_demo.py [--art OP17-040 OP17-046 OP17-048]
"""
from __future__ import annotations

import argparse
import base64
import glob
import io
import json
import os
import sys
import urllib.request

ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..")
APP = os.path.join(ROOT, "OnePieceTCG", "OnePieceTCG")
IMAGE_URL = "https://en.onepiece-cardgame.com/images/cardlist/card/{}.png"
# Top 3 cards by play rate for Rocks.D.Xebec (OP17-039), the most-sampled Leader.
DEFAULT_ART = ["OP17-040", "OP17-046", "OP17-048"]


def compact_cards() -> list:
    cards = []
    for path in sorted(glob.glob(os.path.join(APP, "CatalogData", "*.json"))):
        with open(path, encoding="utf-8") as f:
            for c in json.load(f)["cards"]:
                cost_or_life = c["cost"] if c.get("cost") is not None else c.get("life")
                cards.append([c["id"], c["name"], c["type"][0], "/".join(c.get("colors") or []),
                              cost_or_life, c.get("power"), c.get("counter")])
    return cards


def thumbnails(card_ids: list[str]) -> dict[str, str]:
    try:
        from PIL import Image
    except ImportError:
        print("Pillow not installed; building without card art", file=sys.stderr)
        return {}
    art = {}
    for card_id in card_ids:
        req = urllib.request.Request(IMAGE_URL.format(card_id), headers={"User-Agent": "OnePieceTCG-demo-builder/1.0"})
        with urllib.request.urlopen(req, timeout=60) as resp:
            image = Image.open(io.BytesIO(resp.read())).convert("RGB")
        image.thumbnail((120, 168), Image.LANCZOS)
        buf = io.BytesIO()
        image.save(buf, "JPEG", quality=70, optimize=True)
        art[card_id] = base64.b64encode(buf.getvalue()).decode()
    return art


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--art", nargs="*", default=DEFAULT_ART, help="card IDs to embed art for")
    ap.add_argument("--out", default=os.path.join(ROOT, "demo", "deck-builder-demo.html"))
    args = ap.parse_args()

    with open(os.path.join(ROOT, "demo", "template.html"), encoding="utf-8") as f:
        template = f.read()
    with open(os.path.join(APP, "PlayRates", "playrates.json"), encoding="utf-8") as f:
        play_rates = json.load(f)

    data = ("const CARDS=" + json.dumps(compact_cards(), ensure_ascii=False, separators=(",", ":")) + ";\n"
            "const PR=" + json.dumps(play_rates, separators=(",", ":")) + ";\n")
    art = "window.ART=" + json.dumps(thumbnails(args.art), separators=(",", ":")) + ";\n"
    html = template.replace("/*DATA*/", data, 1).replace("/*ART*/", art, 1)
    with open(args.out, "w", encoding="utf-8") as f:
        f.write(html)
    print(f"wrote {args.out} ({os.path.getsize(args.out) // 1024} KB)", file=sys.stderr)
    return 0


if __name__ == "__main__":
    sys.exit(main())
