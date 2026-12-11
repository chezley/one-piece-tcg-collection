#!/usr/bin/env python3
"""Mirror card art for the website.

Bandai's image host sends `Cross-Origin-Resource-Policy: same-site`, so
browsers refuse to show its card images on our site. This script downloads
each card's image once and writes a small WebP copy we can serve ourselves:

    <out>/<CARD-ID>.webp   360 px wide, ~35 KB each, for every printing:
                           the standard art (OP01-001) and each alternate
                           art / reprint in `variants` (OP01-001_p1)
    <out>/spoiler-*.webp   Spoilers: upcoming sets' product / feature art
                           (720 px wide), named by the `id` tools/fetch_spoilers.py
                           gives each; their card-list cards go in as <CARD-ID>.webp
    <out>/reveal-*.webp    cards featured on Bandai's reveal site for an upcoming set
    <out>/index.json       sorted list of card, printing and spoiler image IDs that have art

Images already in <out> are kept, so re-runs only fetch new cards (CI caches
<out> between deploys). Needs Pillow (`pip install pillow`).

Usage:
    python3 tools/fetch_card_art.py --out web/public/art          # local dev
    python3 tools/fetch_card_art.py --out card-art --workers 4    # CI
"""
from __future__ import annotations

import argparse
import concurrent.futures
import glob
import io
import json
import os
import sys
import time
import urllib.request

from PIL import Image

ROOT = os.path.normpath(os.path.join(os.path.dirname(os.path.abspath(__file__)), ".."))
CATALOG = os.path.join(ROOT, "OnePieceTCG", "OnePieceTCG", "CatalogData")
SPOILERS = os.path.join(ROOT, "OnePieceTCG", "OnePieceTCG", "Spoilers", "spoilers.json")
WIDTH = 360
WIDE = 720  # product / feature art on the Spoilers pages
QUALITY = 78
USER_AGENT = "OnePieceTCG-art-mirror/1.0"


def catalog_images() -> dict[str, str]:
    images = {}
    for path in sorted(glob.glob(os.path.join(CATALOG, "*.json"))):
        with open(path, encoding="utf-8") as f:
            for card in json.load(f)["cards"]:
                url = card.get("imageURL")
                if not url:
                    continue
                images[card["id"]] = url
                # Alternate arts live next to the standard art, named by print ID
                # (see tools/fetch_catalog.py). The deck builder lets players pick them.
                base = url.rsplit("/", 1)[0]
                for printing in card.get("variants", []):
                    images[printing] = f"{base}/{printing}.png"
    return images


def spoiler_images() -> dict[str, str]:
    """Product art, card-list cards and reveal-site art of the upcoming sets (see tools/fetch_spoilers.py)."""
    if not os.path.exists(SPOILERS):
        return {}
    with open(SPOILERS, encoding="utf-8") as f:
        sets = json.load(f).get("sets", [])
    images = {}
    for s in sets:
        for image in s.get("images", []):
            images[image["id"]] = image["url"]
        for card in s.get("cards", []):
            if card.get("imageURL"):
                images[card["id"]] = card["imageURL"]
        for reveal in s.get("reveals") or []:
            if reveal.get("image"):
                images[reveal["image"]["id"]] = reveal["image"]["url"]
    return images


def fetch(card_id: str, url: str, out: str) -> str | None:
    """Downloads and converts one image; returns an error message or None."""
    target = os.path.join(out, f"{card_id}.webp")
    if os.path.exists(target) and os.path.getsize(target) > 0:
        return None
    for attempt in range(3):
        try:
            req = urllib.request.Request(url, headers={"User-Agent": USER_AGENT})
            with urllib.request.urlopen(req, timeout=60) as resp:
                image = Image.open(io.BytesIO(resp.read()))
            # Product shots (boxes, packs) come cut out on a transparent
            # background. Keep that alpha: flattening it to RGB turns the
            # soft, anti-aliased edges into a jagged outline on black.
            has_alpha = image.mode in ("RGBA", "LA", "PA") or "transparency" in image.info
            image = image.convert("RGBA" if has_alpha else "RGB")
            width = WIDE if card_id.startswith("spoiler-") else WIDTH
            image.thumbnail((width, width * 2), Image.LANCZOS)
            tmp = target + ".tmp"
            image.save(tmp, "WEBP", quality=QUALITY, method=6)
            os.replace(tmp, target)  # never leave a half-written file behind
            return None
        except Exception as error:  # network hiccup, 404, corrupt image
            last = f"{card_id}: {error}"
            time.sleep(2 * (attempt + 1))
    return last


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--out", required=True, help="directory for <CARD-ID>.webp files and index.json")
    ap.add_argument("--workers", type=int, default=4, help="parallel downloads (be polite to Bandai's server)")
    ap.add_argument("--max-failures", type=float, default=0.05,
                    help="fail if more than this share of cards has no art (default 5%%)")
    args = ap.parse_args()
    os.makedirs(args.out, exist_ok=True)

    images = catalog_images()
    for image_id, url in spoiler_images().items():
        images.setdefault(image_id, url)  # a card already in the catalog keeps its catalog art
    todo = {cid: url for cid, url in images.items() if not os.path.exists(os.path.join(args.out, f"{cid}.webp"))}
    print(f"{len(images)} cards, {len(images) - len(todo)} already mirrored, fetching {len(todo)}", file=sys.stderr)

    errors = []
    with concurrent.futures.ThreadPoolExecutor(max_workers=args.workers) as pool:
        futures = [pool.submit(fetch, cid, url, args.out) for cid, url in todo.items()]
        for i, future in enumerate(concurrent.futures.as_completed(futures), 1):
            if (error := future.result()):
                errors.append(error)
            if i % 250 == 0:
                print(f"  {i}/{len(todo)}", file=sys.stderr)

    have = sorted(cid for cid in images if os.path.exists(os.path.join(args.out, f"{cid}.webp")))
    with open(os.path.join(args.out, "index.json"), "w", encoding="utf-8") as f:
        json.dump(have, f, separators=(",", ":"))
    for error in errors[:20]:
        print("  failed:", error, file=sys.stderr)
    missing = len(images) - len(have)
    print(f"art for {len(have)}/{len(images)} cards ({missing} missing)", file=sys.stderr)
    # Cards without art still render as colored tiles, so a few gaps are fine;
    # a mass failure (Bandai down, URL change) should stop the deploy instead
    # of replacing the live site with an art-less one.
    return 1 if missing > args.max_failures * len(images) else 0


if __name__ == "__main__":
    sys.exit(main())
