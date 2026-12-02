#!/usr/bin/env python3
"""Build the Spoilers section: the next sets Bandai has announced, and their cards.

Source: the official English site, the same one tools/fetch_catalog.py reads.

* **Upcoming sets** come from the product catalogue
  (https://en.onepiece-cardgame.com/products/): every booster pack, extra /
  premium booster and starter / ultra deck whose release date is today or
  later. Each product page adds the pre-release date, MSRP, contents
  ("126+1 types in total"), Bandai's blurb, the "Features" highlights and the
  product / feature images (the feature art usually shows the new Leaders).
* **Revealed cards**: Bandai adds a set to its card list shortly before
  release. As soon as the English card list (or the Asia-English one, which
  can list a set earlier) carries an upcoming set, its new cards, i.e. those
  not yet in the bundled catalog, are included with full text and art.

Runs daily in .github/workflows/playrates.yml. Once a set is out it drops
off the list on its release day + 1, and `fetch_catalog.py` adds it to the catalog.

Output (default OnePieceTCG/OnePieceTCG/Spoilers/spoilers.json):
{
  "generatedAt": "...",
  "sets": [                                  # soonest release first
    {"id": "OP19", "code": "OP-19", "name": "Come In, World", "kind": "Booster Pack",
     "releaseDate": "2027-03-05", "preReleaseDate": "2027-02-26",   # pre-release may be null
     "price": "USD $4.99 per pack", "contents": "126+1 types in total",
     "description": "What will the genius scientist Vegapunk reveal...?",
     "highlights": ["The 19th Booster Pack is themed around Egghead!", ...],
     "images": [{"id": "spoiler-OP19-1", "url": "https://en.onepiece-cardgame.com/..."}],
     "url": "https://en.onepiece-cardgame.com/products/op19.html",
     "cards": [{"id": "OP19-001", "name": ..., "rarity": "L", "category": "Leader",
                "colors": [...], "cost": null, "life": 5, "power": 5000, "counter": null,
                "attribute": ..., "traits": [...], "effect": ..., "trigger": null,
                "imageURL": "https://en.onepiece-cardgame.com/images/cardlist/card/OP19-001.png"}]}
  ]
}

Image `id`s are the names tools/fetch_card_art.py mirrors them under for the
website (`art/<id>.webp`); revealed cards are mirrored under their card ID.

Parsers are tested with doctests:
    python3 -m doctest tools/fetch_spoilers.py

Stdlib only. Usage:
    python3 tools/fetch_spoilers.py [--cache DIR] [--out FILE] [--today YYYY-MM-DD]
"""
from __future__ import annotations

import argparse
import datetime as dt
import glob
import html
import json
import os
import re
import sys
import time

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from fetch_catalog import fetch, list_series, parse_cards, pretty  # noqa: E402

SITE = "https://en.onepiece-cardgame.com"
# English card list first; Asia-English (same page layout) can list a set earlier.
CARD_LISTS = [SITE, "https://asia-en.onepiece-cardgame.com"]
ROOT = os.path.normpath(os.path.join(os.path.dirname(os.path.abspath(__file__)), ".."))
CATALOG = os.path.join(ROOT, "OnePieceTCG", "OnePieceTCG", "CatalogData")
DEFAULT_OUT = os.path.join(ROOT, "OnePieceTCG", "OnePieceTCG", "Spoilers", "spoilers.json")

# Product title prefixes, longest first, and how the apps label them.
KINDS = [
    ("PREMIUM EXTRA BOOSTER", "Premium Extra Booster"),
    ("PREMIUM BOOSTER", "Premium Booster"),
    ("EXTRA BOOSTER", "Extra Booster"),
    ("BOOSTER PACK", "Booster Pack"),
    ("STARTER DECK EX", "Starter Deck EX"),
    ("STARTER DECK", "Starter Deck"),
    ("ULTRA DECK", "Ultra Deck"),
]

MONTHS = {m: i + 1 for i, m in enumerate(
    ["january", "february", "march", "april", "may", "june", "july",
     "august", "september", "october", "november", "december"])}


def text(fragment: str) -> str:
    """Plain text of an HTML fragment, whitespace collapsed.

    >>> text("<p>Hello<br />\\n  <b>world</b> &amp; co</p>")
    'Hello world & co'
    """
    t = re.sub(r"<[^>]+>", " ", fragment)
    return re.sub(r"\s+", " ", html.unescape(t)).strip()


def parse_date(value: str) -> str | None:
    """'March 5, 2027' -> '2027-03-05'; None if it isn't a date.

    >>> parse_date("March 5, 2027")
    '2027-03-05'
    >>> parse_date(" Late February 2027 ") is None
    True
    """
    m = re.search(r"([A-Za-z]+)\s+(\d{1,2}),\s*(\d{4})", value)
    if not m or m.group(1).lower() not in MONTHS:
        return None
    return f"{int(m.group(3)):04d}-{MONTHS[m.group(1).lower()]:02d}-{int(m.group(2)):02d}"


def split_title(title: str) -> tuple[str, str, str] | None:
    """'BOOSTER PACK -COME IN, WORLD- [OP-19]' -> (kind label, name, code).
    None for products that aren't a card set (sleeves, playmats, card collections).

    >>> split_title("BOOSTER PACK -COME IN, WORLD- [OP-19]")
    ('Booster Pack', 'Come In, World', 'OP-19')
    >>> split_title("STARTER DECK -Baroque Works-  [ST-38]")
    ('Starter Deck', 'Baroque Works', 'ST-38')
    >>> split_title("PREMIUM EXTRA BOOSTER -THE DRAWING OF YOUR DREAMS- [PEB-01]")
    ('Premium Extra Booster', 'The Drawing of Your Dreams', 'PEB-01')
    >>> split_title("Premium Card Collection -Ace & Sabo & Luffy-") is None
    True
    """
    title = re.sub(r"\s+", " ", title).strip()
    m = re.search(r"\[([A-Z]+-?\d+[A-Z0-9-]*)\]$", title)
    if not m:
        return None
    upper = title.upper()
    for prefix, label in KINDS:
        if upper.startswith(prefix):
            name = title[len(prefix):m.start()].strip().strip("-").strip()
            return label, pretty(name), m.group(1)
    return None


def set_id(code: str) -> str:
    """Card-ID prefix of a product code: 'OP-19' -> 'OP19'.

    >>> set_id("OP-19"), set_id("PEB-01")
    ('OP19', 'PEB01')
    """
    return code.replace("-", "")


def parse_product_list(page: str) -> list[dict]:
    """Card-set products on a product-catalogue page: title, url, release date.

    >>> page = '''<li class="linkListColBox" data-cat="boosters">
    ...   <a href="https://en.onepiece-cardgame.com/products/op19.html" class="linkListColItem">
    ...   <h4 class="linkListColTitle">BOOSTER PACK -COME IN, WORLD- [OP-19]</h4>
    ...   <p class="linkListColDate"><span class="head">Release Date</span><time class="newsDate" datetime="2027-03-05">March 5, 2027</time></p>
    ...   </a></li>
    ... <li class="linkListColBox" data-cat="others">
    ...   <a href="https://en.onepiece-cardgame.com/products/sleeve045.html" class="linkListColItem">
    ...   <h4 class="linkListColTitle">OFFICIAL CARD SLEEVES 17</h4>
    ...   </a></li>'''
    >>> parse_product_list(page)
    [{'title': 'BOOSTER PACK -COME IN, WORLD- [OP-19]', 'url': 'https://en.onepiece-cardgame.com/products/op19.html', 'releaseDate': '2027-03-05'}]
    """
    out = []
    for box in re.findall(r'<li class="linkListColBox"[^>]*>(.*?)</li>', page, re.S):
        link = re.search(r'<a href="([^"]+)"', box)
        title = re.search(r'<h4 class="linkListColTitle">(.*?)</h4>', box, re.S)
        if not link or not title:
            continue
        title_text = text(title.group(1))
        if not split_title(title_text):
            continue
        date = re.search(r'datetime="(\d{4}-\d{2}-\d{2})"', box)
        url = link.group(1)
        if url.startswith("/"):
            url = SITE + url
        out.append({"title": title_text, "url": url, "releaseDate": date.group(1) if date else None})
    return out


def parse_product_page(page: str) -> dict:
    """Details from a product page.

    >>> page = '''<div class="articleColHead"><h2>BOOSTER PACK -X- [OP-19]</h2>
    ...   <p>What will Vegapunk reveal...?<br />Themed around Egghead!</p></div>
    ... <div class="swiper-slide"><img class="lazy" src="/thumb.webp" data-src="/onepiececg/en/p/img_item01.webp" alt=""></div>
    ... <div class="swiper-slide"><img class="lazy" src="/thumb.webp" data-src="/onepiececg/en/p/img_item01.webp" alt=""></div>
    ... <dl><dt>Pre-Release Date</dt><dd>February 26, 2027</dd></dl>
    ... <dl><dt>Release Date</dt><dd><p>March 5, 2027</p></dd></dl>
    ... <dl><dt>MSRP</dt><dd><p>USD $4.99 per pack</p><ul></ul></dd></dl>
    ... <dl><dt>Contents</dt><dd>126+1 types in total</dd></dl>
    ... <div class="featuresCol"><div class="titleColEng">FEATURES</div>
    ...   <div class="text-area"><h4>New Leaders!</h4></div><div class="text-area"><p>Don't miss them.</p></div>
    ...   <img class="img-middle" src="/onepiececg/en/p/img_features_01.webp" alt="">
    ... </div><section class="relatedCol"><img src="/other.webp"></section>'''
    >>> d = parse_product_page(page)
    >>> d["preReleaseDate"], d["releaseDate"], d["price"], d["contents"]
    ('2027-02-26', '2027-03-05', 'USD $4.99 per pack', '126+1 types in total')
    >>> d["description"]
    'What will Vegapunk reveal...? Themed around Egghead!'
    >>> d["highlights"]
    ['New Leaders!', "Don't miss them."]
    >>> d["images"]
    ['https://en.onepiece-cardgame.com/onepiececg/en/p/img_item01.webp', 'https://en.onepiece-cardgame.com/onepiececg/en/p/img_features_01.webp']
    """
    fields = {}
    for dt_, dd in re.findall(r"<dt>(.*?)</dt>\s*<dd>(.*?)</dd>", page, re.S):
        fields.setdefault(text(dt_).lower(), text(dd))
    head = re.search(r'<div class="articleColHead">.*?<p>(.*?)</p>', page, re.S)
    images: list[str] = []
    for src in re.findall(r'class="swiper-slide">\s*<img[^>]*data-src="([^"]+)"', page):
        images.append(src)
    features = ""
    fm = re.search(r'<div class="featuresCol">(.*?)(?:<section class="relatedCol"|$)', page, re.S)
    if fm:
        features = fm.group(1)
        images += re.findall(r'<img[^>]*class="img-middle"[^>]*src="([^"]+)"', features)
        images += re.findall(r'<img[^>]*src="([^"]+)"[^>]*class="img-middle"', features)
    highlights = [text(t) for t in re.findall(r"<(?:h4|p)[^>]*>(.*?)</(?:h4|p)>", features, re.S)]
    seen: set[str] = set()
    urls = []
    for src in images:
        src = src.split("?")[0]
        url = SITE + src if src.startswith("/") else src
        if url not in seen and "/renewal/images/" not in url:
            seen.add(url)
            urls.append(url)
    return {
        "preReleaseDate": parse_date(fields.get("pre-release date", "")),
        "releaseDate": parse_date(fields.get("release date", "")),
        "price": fields.get("msrp") or None,
        "contents": fields.get("contents") or None,
        "description": text(head.group(1)) if head else None,
        # Starter-deck pages repeat the product title and a rules banner in their features.
        "highlights": [h for h in highlights if h and not split_title(h) and not h.lower().startswith("learn the rules")],
        "images": urls,
    }


def catalog_ids() -> set[str]:
    ids: set[str] = set()
    for path in glob.glob(os.path.join(CATALOG, "*.json")):
        with open(path, encoding="utf-8") as f:
            ids.update(c["id"] for c in json.load(f)["cards"])
    return ids


def revealed_cards(code: str, known: set[str], cache: str | None, series_cache: dict) -> list[dict]:
    """New cards of the set with this product code from the first card list that carries it."""
    for site in CARD_LISTS:
        if site not in series_cache:
            try:
                series_cache[site] = list_series(fetch(f"{site}/cardlist/", cache))
            except Exception as exc:  # one card list down shouldn't stop the rest
                print(f"  {site}: {exc}", file=sys.stderr)
                series_cache[site] = []
        match = [sid for sid, _, c in series_cache[site] if c == code]
        if not match:
            continue
        page = fetch(f"{site}/cardlist/?search=true&series={match[0]}", cache)
        cards: dict[str, dict] = {}
        for c in parse_cards(page):
            if c["id"] in known or c["id"] in cards or c["printId"] != c["id"]:
                continue
            cards[c["id"]] = {
                "id": c["id"], "name": c["name"], "rarity": c["rarity"], "category": c["category"],
                "colors": c["colors"], "cost": c["cost"], "life": c["life"], "power": c["power"],
                "counter": c["counter"], "attribute": c["attribute"], "traits": c["traits"],
                "effect": c["effect"], "trigger": c["trigger"],
                "imageURL": f"{site}/images/cardlist/card/{c['id']}.png",
            }
        if cards:
            return [cards[k] for k in sorted(cards)]
    return []


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--out", default=DEFAULT_OUT)
    ap.add_argument("--cache", default=None, help="cache raw HTML pages here (for development)")
    ap.add_argument("--today", default=None, help="pretend today is YYYY-MM-DD (default: UTC today)")
    args = ap.parse_args()
    today = args.today or dt.datetime.now(dt.timezone.utc).date().isoformat()

    products: dict[str, dict] = {}
    for sub in ("boosters", "decks"):
        for page_no in (1, 2):
            page = fetch(f"{SITE}/products/?subcategory={sub}&page={page_no}", args.cache)
            for p in parse_product_list(page):
                if p["releaseDate"] and p["releaseDate"] >= today:
                    products.setdefault(p["url"], p)
            time.sleep(0.3)

    known = catalog_ids()
    series_cache: dict = {}
    sets = []
    for p in products.values():
        kind, name, code = split_title(p["title"])  # type: ignore[misc]
        detail = parse_product_page(fetch(p["url"], args.cache))
        sid = set_id(code)
        cards = revealed_cards(code, known, args.cache, series_cache)
        sets.append({
            "id": sid,
            "code": code,
            "name": name,
            "kind": kind,
            "releaseDate": detail["releaseDate"] or p["releaseDate"],
            "preReleaseDate": detail["preReleaseDate"],
            "price": detail["price"],
            "contents": detail["contents"],
            "description": detail["description"],
            "highlights": detail["highlights"],
            "images": [{"id": f"spoiler-{sid}-{i + 1}", "url": u} for i, u in enumerate(detail["images"])],
            "url": p["url"],
            "cards": cards,
        })
        print(f"  {code:<8} {sets[-1]['releaseDate']}  {kind}: {name}  ({len(cards)} cards revealed)", file=sys.stderr)
        time.sleep(0.3)

    sets.sort(key=lambda s: (s["releaseDate"], s["code"]))
    out = {"generatedAt": dt.datetime.now(dt.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"), "sets": sets}
    os.makedirs(os.path.dirname(os.path.abspath(args.out)), exist_ok=True)
    with open(args.out, "w", encoding="utf-8") as f:
        json.dump(out, f, ensure_ascii=False, indent=1)
        f.write("\n")
    print(f"wrote {len(sets)} upcoming sets -> {args.out}", file=sys.stderr)
    return 0


if __name__ == "__main__":
    sys.exit(main())
