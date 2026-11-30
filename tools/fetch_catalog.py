#!/usr/bin/env python3
"""Build the bundled card catalog from the official One Piece Card Game card list.

Scrapes https://en.onepiece-cardgame.com/cardlist/ for every product series
(booster packs OP-01..., extra boosters, premium boosters, starter/ultra decks,
promotion cards and other product cards) and writes one JSON file per card-ID
prefix (OP01.json, ST21.json, EB02.json, PRB01.json, P.json, ...) in the shape
`CatalogLoader` reads (the CatalogData/ folder reference).

Cards are de-duplicated on their base card ID: parallel/alt-art printings
(`OP01-001_p1`) and reprints that appear in later products (e.g. PRB-01) are
folded into the original card, and listed under `variants` / `products`.
Each alt art's rarity goes in `variantRarities` (see `printing_rarity`).
Bandai's list doesn't mark manga rares, so those come from the community
OPTCG API (optcgapi.com), which names them "… (Manga)" (see `manga_printings`).

Stdlib only. Usage:
    python3 tools/fetch_catalog.py [--out OnePieceTCG/OnePieceTCG/CatalogData] [--cache DIR]
"""
from __future__ import annotations

import argparse
import html
import json
import os
import re
import sys
import time
import urllib.request
from collections import OrderedDict

BASE = "https://en.onepiece-cardgame.com/cardlist/"
IMAGE_BASE = "https://en.onepiece-cardgame.com/images/cardlist/card/"
OPTCG_API = "https://optcgapi.com/api/"
OPTCG_API_LISTS = ["allSetCards", "allSTCards", "allPromos"]
UA = "Mozilla/5.0 (compatible; OnePieceTCG-catalog-builder/1.0)"

CATEGORIES = {"LEADER": "Leader", "CHARACTER": "Character", "EVENT": "Event", "STAGE": "Stage", "DON!!": "DON"}
COLORS = ["Red", "Green", "Blue", "Purple", "Black", "Yellow"]


def fetch(url: str, cache_dir: str | None) -> str:
    if cache_dir:
        key = re.sub(r"[^A-Za-z0-9]+", "_", url)[-120:] + ".html"
        path = os.path.join(cache_dir, key)
        if os.path.exists(path):
            with open(path, encoding="utf-8") as f:
                return f.read()
    req = urllib.request.Request(url, headers={"User-Agent": UA})
    for attempt in range(4):
        try:
            with urllib.request.urlopen(req, timeout=60) as resp:
                body = resp.read().decode("utf-8", errors="replace")
            break
        except Exception as exc:  # network hiccup: back off and retry
            if attempt == 3:
                raise
            print(f"  retry {url}: {exc}", file=sys.stderr)
            time.sleep(2 ** attempt)
    if cache_dir:
        os.makedirs(cache_dir, exist_ok=True)
        with open(path, "w", encoding="utf-8") as f:
            f.write(body)
    return body


def clean(fragment: str) -> str:
    text = re.sub(r"<br\s*/?>", "\n", fragment)
    text = re.sub(r"<[^>]+>", "", text)
    return html.unescape(text).strip()


def list_series(page: str) -> list[tuple[str, str, str]]:
    """Returns (series_id, product_label, product_code) for every product in the series dropdown."""
    out = []
    for value, label in re.findall(r'<option value="(\d{6})"[^>]*>([^<]*)', page):
        label = clean(html.unescape(label)).replace("\n", " ")
        label = re.sub(r"\s+", " ", label)
        m = re.search(r"\[([A-Z0-9-]+)\]\s*$", label)
        code = m.group(1) if m else ("PROMO" if "Promotion" in label else "OTHER")
        out.append((value, label, code))
    return out


def field(block: str, cls: str) -> str | None:
    m = re.search(r'<div class="%s">\s*<h3>.*?</h3>(.*?)</div>' % cls, block, re.S)
    if not m:
        return None
    value = clean(m.group(1))
    return None if value in ("", "-") else value


def to_int(value: str | None) -> int | None:
    if value is None:
        return None
    m = re.search(r"-?\d+", value.replace(",", ""))
    return int(m.group(0)) if m else None


def parse_cards(page: str):
    for m in re.finditer(r'<dl class="modalCol" id="([^"]+)">(.*?)</dl>', page, re.S):
        print_id, block = m.group(1), m.group(2)
        info = re.findall(r"<span>(.*?)</span>", re.search(r'<div class="infoCol">(.*?)</div>', block, re.S).group(1))
        card_id, rarity, category = (clean(x) for x in info[:3])
        name = clean(re.search(r'<div class="cardName">(.*?)</div>', block, re.S).group(1))
        cost_m = re.search(r'<div class="cost"><h3>(.*?)</h3>(.*?)</div>', block, re.S)
        cost_label = clean(cost_m.group(1)) if cost_m else ""
        cost_value = to_int(clean(cost_m.group(2))) if cost_m else None
        attr_m = re.search(r'<div class="attrIcon">.*?<i>(.*?)</i>', block, re.S)
        attribute = clean(attr_m.group(1)) if attr_m else None
        color_raw = field(block, "color") or ""
        colors = [c for c in re.split(r"[/\s]+", color_raw) if c]
        trigger = field(block, "trigger")
        obtained = field(block, "getInfo")
        if obtained:
            # Drop the "CARDS" / "Product Information" link labels after the source.
            obtained = re.sub(r"\s+", " ", obtained)
            obtained = re.sub(r"\s*CARDS(\s*Product Information)?$", "", obtained).strip()
        if trigger:
            trigger = re.sub(r"^\[Trigger\]\s*", "", trigger)
        yield {
            "printId": print_id,
            "id": card_id,
            "name": name,
            "rarity": rarity,
            "category": CATEGORIES.get(category.upper(), category.title()),
            "colors": colors,
            "cost": cost_value if cost_label.lower() == "cost" else None,
            "life": cost_value if cost_label.lower() == "life" else None,
            "power": to_int(field(block, "power")),
            "counter": to_int(field(block, "counter")),
            "attribute": attribute or None,
            "traits": [t for t in (field(block, "feature") or "").split("/") if t],
            "effect": field(block, "text"),
            "trigger": trigger,
            "blockIcon": to_int(field(block, "block")),
            "obtained": obtained,
        }


# Rarity codes for alt arts that aren't simply a parallel of the card's own
# rarity. The apps name alt arts by these (web/src/lib/printings.ts,
# OnePieceTCG/.../DeckBuilding/Printings.swift); keep the three in step.
# Promo rules are tried in order against where the card list says the
# printing was obtained. Bandai's English list names no judge kit yet; the
# rule is there so judge promos are labelled as soon as one appears.
PROMO_RULES = [
    ("JDG", re.compile(r"judge", re.I)),
    ("PRE", re.compile(r"pre-?release", re.I)),
    ("CS", re.compile(r"regional|championship|\bCS \d|celebration pack", re.I)),
    ("STP", re.compile(r"tournament|winner|treasure cup|store|pirates league|event pack|battle", re.I)),
]


def manga_printings(cache_dir: str | None) -> set[str]:
    """Print IDs of manga rares (`OP05-119_p2`, `OP05-119_r2`), from the OPTCG
    API's card lists. Returns what it could get; a list that fails to load is
    skipped with a warning so the catalog still builds from Bandai's data."""
    out: set[str] = set()
    for name in OPTCG_API_LISTS:
        try:
            cards = json.loads(fetch(OPTCG_API + name + "/", cache_dir))
        except Exception as exc:
            print(f"  warning: no manga rares from {name}: {exc}", file=sys.stderr)
            continue
        for c in cards:
            if re.search(r"\(manga\)", c.get("card_name") or "", re.I) and c.get("card_image_id"):
                out.add(c["card_image_id"])
    return out


def printing_rarity(rarity: str, obtained: str | None, product_code: str) -> str:
    """Rarity code for an alt-art printing (`_pN`).

    `SP CARD` → SP and `TR` stay as Bandai prints them. (Manga rares, MR, are
    added afterwards from `manga_printings`, over everything but SP and TR.) Alt arts handed out as
    promos (the Promotion / Other Product lists) are named for how they were
    distributed: JDG (judge), PRE (pre-release), CS (championship / regionals),
    STP (store tournament: tournament & winner packs, Treasure Cups, store
    events) and UP (unnumbered promo: everything else, e.g. Premium Card
    Collections, gift sets, anniversary sets, release events). An alt art from
    a booster or deck keeps its own rarity (SR, SEC, L, …).
    """
    if rarity == "SP CARD":
        return "SP"
    if rarity == "TR":
        return "TR"
    if product_code in ("PROMO", "OTHER"):
        for code, pattern in PROMO_RULES:
            if obtained and pattern.search(obtained):
                return code
        return "UP"
    return rarity


def pretty(name: str) -> str:
    """Official labels are often SHOUTING; title-case those, keep mixed-case ones."""
    letters = [ch for ch in name if ch.isalpha()]
    if not letters or sum(ch.isupper() for ch in letters) / len(letters) < 0.8:
        return name
    small = {"of", "the", "on", "in", "and", "a"}
    words = name.title().replace("’S", "’s").replace("'S", "'s").split(" ")
    return " ".join(w.lower() if i and w.lower() in small else w for i, w in enumerate(words))


def set_code_for(card_id: str) -> str:
    prefix = card_id.split("-")[0]
    return prefix if prefix else "OTHER"


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--out", default=os.path.join(os.path.dirname(__file__), "..", "OnePieceTCG", "OnePieceTCG", "CatalogData"))
    ap.add_argument("--cache", default=None, help="cache raw HTML pages here (speeds up re-runs)")
    args = ap.parse_args()

    index = fetch(BASE, args.cache)
    series = list_series(index)
    print(f"{len(series)} products found", file=sys.stderr)

    cards: "OrderedDict[str, dict]" = OrderedDict()
    set_names: dict[str, str] = {}
    for series_id, label, code in series:
        page = fetch(f"{BASE}?search=true&series={series_id}", args.cache)
        n = 0
        product_name = re.sub(r"^(BOOSTER PACK|EXTRA BOOSTER|PREMIUM BOOSTER|STARTER DECK EX|STARTER DECK|ULTRA DECK)\s*", "", label)
        product_name = re.sub(r"\s*\[[^\]]+\]\s*$", "", product_name).strip(" -")
        native_prefix = code.replace("-", "")
        for c in parse_cards(page):
            n += 1
            set_code = set_code_for(c["id"])
            if set_code == native_prefix or (native_prefix.startswith(set_code) and len(set_code) > 2):
                set_names.setdefault(set_code, pretty(product_name or label))
            existing = cards.get(c["id"])
            if existing is None:
                base = {k: v for k, v in c.items() if k not in ("printId", "obtained")}
                base["imageURL"] = IMAGE_BASE + c["id"] + ".png"
                base["variants"] = []
                base["variantRarities"] = {}
                base["products"] = []
                cards[c["id"]] = existing = base
            if c["printId"] != c["id"] and c["printId"] not in existing["variants"]:
                existing["variants"].append(c["printId"])
                if re.search(r"_p\d+$", c["printId"]):
                    existing["variantRarities"][c["printId"]] = printing_rarity(c["rarity"], c["obtained"], code)
            if code not in existing["products"]:
                existing["products"].append(code)
        print(f"  {code:<10} {n:4d} printings  {label}", file=sys.stderr)
        time.sleep(0.3)

    manga = manga_printings(args.cache)
    print(f"{len(manga)} manga rares from the OPTCG API", file=sys.stderr)
    for c in cards.values():
        for v in c["variants"]:
            if v in manga and c["variantRarities"].get(v) not in ("SP", "TR"):
                c["variantRarities"][v] = "MR"

    by_set: dict[str, list[dict]] = {}
    for c in cards.values():
        by_set.setdefault(set_code_for(c["id"]), []).append(c)

    fallback_names = {"P": "Promotion Cards", "EB04": "Extra Booster EB-04 (in OP14-EB04 / OP15-EB04)",
                      "PRB01": "One Piece Card The Best", "PRB02": "One Piece Card The Best Vol.2"}
    os.makedirs(args.out, exist_ok=True)
    total = 0
    for set_code, set_cards in sorted(by_set.items()):
        set_cards.sort(key=lambda c: c["id"])
        dataset = {
            "set": {"code": set_code, "name": fallback_names.get(set_code) or set_names.get(set_code, set_code)},
            "cards": [
                {
                    "id": c["id"], "name": c["name"], "cardNumber": c["id"], "rarity": c["rarity"],
                    "category": c["category"], "type": c["category"], "colors": c["colors"],
                    "cost": c["cost"], "life": c["life"], "power": c["power"], "counter": c["counter"],
                    "attribute": c["attribute"], "traits": c["traits"], "effect": c["effect"],
                    "trigger": c["trigger"], "blockIcon": c["blockIcon"], "imageURL": c["imageURL"],
                    "variants": c["variants"], "products": c["products"],
                    **({"variantRarities": c["variantRarities"]} if c["variantRarities"] else {}),
                }
                for c in set_cards
            ],
        }
        with open(os.path.join(args.out, f"{set_code}.json"), "w", encoding="utf-8") as f:
            json.dump(dataset, f, ensure_ascii=False, indent=1)
            f.write("\n")
        total += len(set_cards)
    print(f"wrote {len(by_set)} set files, {total} unique cards -> {args.out}", file=sys.stderr)
    return 0


if __name__ == "__main__":
    sys.exit(main())
