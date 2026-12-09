#!/usr/bin/env python3
"""Build the card price file: per printing, the current minimum price on
TCGplayer and on Cardmarket (the marketplace picked in Settings).

TCGplayer (US dollars, every printing): read from the OPTCG API
(optcgapi.com), which lists every printing by its Bandai print ID
(`OP01-120_p2`) with:

- `inventory_price`: the lowest price it is listed for right now ("Low"),
- `market_price`: what it has recently sold for.

Cardmarket (euros): the lowest listing ("low") from Cardmarket's public
price guide (downloads.s3.cardmarket.com, game 18 = One Piece), which prices
every Cardmarket product, alternate arts included. Its catalog numbers a
card's arts V1, V2… per expansion but doesn't say which art each is, so the
art ↔ product match goes through Limitless TCG's card lists
(onepiece.limitlesstcg.com/cards/<set>?display=list), which link every art to
its Cardmarket version. Limitless numbers alternate arts its own way, so its
rows are paired with the catalog's printings by the product each came from
(tools/data/printing_sources.json, written by tools/fetch_catalog.py; see
`match_printings`). The apps fall back to TCGplayer for printings that can't
be paired.

Each run adds that day's price to a per-marketplace history
(tools/data/price_history.json and price_history_cardmarket.json, keeping 7
days) and the apps show the latest one. If a source is down, its history keeps
the earlier days and the other still updates; prices not updated in the last 7
days are left out rather than shown as current. Run every 6 hours (the play-rate
workflow does).

The same daily lows also go into a year-long history for the apps' value
charts and movers (OnePieceTCG/OnePieceTCG/Prices/price-history.json, read by
web/src/lib/priceHistory.ts and Prices/PriceHistory.swift). To keep it small
it stores, per printing and marketplace, only the days the price moved
(see `update_long_history`): a flat list [day, cents, day, cents, ...] where
`day` counts from the file's `start`. A price holds until the next point; 0
cents means the printing had no price from that day on. History starts when
this pipeline started recording (2026-11-30); no free source of older prices
was found.

It also records where each matched art is sold (printing ID → Cardmarket
product page and TCGplayer product ID, both from the Limitless row the art's
Cardmarket product was matched through), for the apps' buy button. They go in
their own file, OnePieceTCG/OnePieceTCG/Prices/links.json ({"updated",
"links"}), read by web/src/lib/prices.ts `withLinks` and Prices.swift.
Links from earlier runs are kept when a source is down.

Writes OnePieceTCG/OnePieceTCG/Prices/prices.json (TCGplayer at the top
level, Cardmarket under "cardmarket"), which the iOS app bundles
and downloads daily, and the website serves (web/scripts/sync-data.mjs).
Read by web/src/lib/prices.ts and OnePieceTCG/OnePieceTCG/Catalog/Prices.swift.

Stdlib only. Usage:
    python3 tools/fetch_prices.py [--out PATH] [--links PATH] [--history PATH] [--cardmarket-history PATH] [--long-history PATH] [--today YYYY-MM-DD]
"""
from __future__ import annotations

import argparse
import datetime as dt
import html
import json
import os
import re
import sys
import time
import urllib.request

OPTCG_API = "https://optcgapi.com/api/"
OPTCG_API_LISTS = ["allSetCards", "allSTCards", "allPromos"]
LIMITLESS = "https://onepiece.limitlesstcg.com"
CM_DOWNLOADS = "https://downloads.s3.cardmarket.com/productCatalog/"
CM_PRICE_GUIDE = CM_DOWNLOADS + "priceGuide/price_guide_18.json"  # 18: One Piece
CM_PRODUCTS = CM_DOWNLOADS + "productList/products_singles_18.json"
UA = "Mozilla/5.0 (compatible; OnePieceTCG-price-builder/1.0)"
WINDOW_DAYS = 7
LONG_DAYS = 365  # days kept in price-history.json
# A day's price is only recorded when it moved at least this much from the
# last recorded one (both: 3% and 5 cents), which keeps listing noise out.
MOVE_RELATIVE = 0.03
MOVE_CENTS = 5
ROOT = os.path.join(os.path.dirname(__file__), "..")


def fetch_text(url: str) -> str:
    req = urllib.request.Request(url, headers={"User-Agent": UA})
    for attempt in range(4):
        try:
            with urllib.request.urlopen(req, timeout=120) as resp:
                return resp.read().decode("utf-8")
        except Exception as exc:  # network hiccup: back off and retry
            if attempt == 3:
                raise
            print(f"  retry {url}: {exc}", file=sys.stderr)
            time.sleep(2 ** attempt)
    raise RuntimeError("unreachable")


def fetch_json(url: str):
    return json.loads(fetch_text(url))


def parse_date(raw: str | None) -> str | None:
    """The API's `date_scraped` as YYYY-MM-DD (it uses two formats).

    >>> parse_date("2026-11-30"), parse_date("10/14/2025"), parse_date("soon")
    ('2026-11-30', '2025-10-14', None)
    """
    if not raw:
        return None
    for fmt in ("%Y-%m-%d", "%m/%d/%Y", "%m/%d/%y"):
        try:
            return dt.datetime.strptime(raw.strip()[:10], fmt).date().isoformat()
        except ValueError:
            continue
    return None


def native_product(print_id: str) -> str:
    """Product a card number belongs to: `OP01-120_p1` → "OP-01".

    >>> native_product("OP01-120_p1"), native_product("ST10-001"), native_product("P-001")
    ('OP-01', 'ST-10', 'P')
    """
    prefix = print_id.split("-")[0]
    return re.sub(r"^([A-Z]+)(\d+)$", r"\1-\2", prefix)


def price(value) -> float | None:
    try:
        v = float(value)
    except (TypeError, ValueError):
        return None
    return round(v, 2) if v > 0 else None


def snapshot(api_cards: list[dict]) -> dict[str, dict]:
    """Print ID → {date, low, market}. A print ID the API lists more than once
    (a card also sold in a starter deck) takes the row of its own set.

    >>> rows = [{"card_image_id": "OP01-006", "set_id": "ST-15", "inventory_price": 1, "market_price": 2, "date_scraped": "2026-11-30"},
    ...         {"card_image_id": "OP01-006", "set_id": "OP-01", "inventory_price": 0.09, "market_price": 0.23, "date_scraped": "2026-11-30"}]
    >>> snapshot(rows)
    {'OP01-006': {'date': '2026-11-30', 'low': 0.09, 'market': 0.23}}
    """
    out: dict[str, dict] = {}
    for c in api_cards:
        pid = c.get("card_image_id")
        date = parse_date(c.get("date_scraped"))
        if not pid or not date:
            continue
        row = {"date": date, "low": price(c.get("inventory_price")), "market": price(c.get("market_price"))}
        if row["low"] is None and row["market"] is None:
            continue
        if pid in out and c.get("set_id") != native_product(pid):
            continue
        out[pid] = row
    return out


def limitless_set_slugs(index_html: str) -> list[str]:
    """Set pages linked from Limitless's card index ("op01-romance-dawn").
    Promo products have their own index (`limitless_promo_pages`).

    >>> limitless_set_slugs('<a href="/cards/op01-romance-dawn"><a href="/cards/advanced"><a href="/cards/promos"><a href="/cards/op01-romance-dawn">')
    ['op01-romance-dawn']
    """
    slugs = set(re.findall(r'href="/cards/([a-z]+\d+[a-z0-9-]*)"', index_html, re.I))
    return sorted(s for s in slugs if re.match(r"(op|st|eb|prb)\d+-", s, re.I))


def limitless_promo_pages(promos_html: str) -> dict[str, str]:
    """Promo product pages linked from Limitless's promo index, with their
    titles ("gift-collection-01" → "Gift Collection 2023"). Set pages it
    also links are left out (`limitless_set_slugs` has them).

    >>> limitless_promo_pages('<a href="/cards/gift-collection-01">Gift <b>Collection</b> 2023</a><a href="/cards/advanced">x</a>'
    ...                       '<a href="/cards/op01-romance-dawn">OP01</a><a href="/cards/gift-collection-01">GC</a><a href="/cards/the-azure-sea">The Azure Sea&#039;s Seven</a>')
    {'gift-collection-01': 'Gift Collection 2023', 'the-azure-sea': "The Azure Sea's Seven"}
    """
    out: dict[str, str] = {}
    for slug, text in re.findall(r'href="/cards/([a-z0-9][a-z0-9-]*)"[^>]*>(.*?)</a>', promos_html, re.I | re.S):
        if slug in ("advanced", "promos") or slug in out or re.match(r"(op|st|eb|prb)\d+-", slug, re.I):
            continue
        out[slug] = " ".join(html.unescape(re.sub(r"<[^>]+>", " ", text)).split())
    return out


ROW = re.compile(r'<tr data-hover="[^"]*/([A-Z0-9]+-\d+(?:_p\d+)?)_EN\.\w+">(.*?)</tr>', re.S)
CM_LINK = re.compile(r'card-price eur" href="https://www\.cardmarket\.com/\w+/OnePiece/Products/Singles/'
                     r'([^/"]+)/([^"?/]+)[^"]*"[^>]*>\s*([^<]*?)\s*</a>')
TCG_PRODUCT = re.compile(r'card-price usd" href="[^"]*?tcgplayer\.com(?:%2F|/)product(?:%2F|/)(\d+)')
CM_NAME = re.compile(r"\(([A-Z]+\d*-\d+)\)$")


def limitless_links(slug: str, page: str) -> list[dict]:
    """Each art row of a Limitless set page with its Cardmarket link: the art
    (Limitless's image ID), whether the page is the card's own set, the
    Cardmarket expansion, the version (`-V3` → 3; none → 1), the euro
    price Limitless shows (Cardmarket's trend price), the Cardmarket product
    page (`path`, after /Products/Singles/) and the TCGplayer product ID
    (None when the row has no TCGplayer link).

    >>> row = ('<tr data-hover="x/OP01/OP01-120_p1_EN.webp"><td><a class="card-price usd" href="https://partner.tcgplayer.com/ONEPIECE?u=https%3A%2F%2Fwww.tcgplayer.com%2Fproduct%2F4321%2Fshanks" target="_blank">$9.00</a></td>'
    ...        '<td><a class="card-price eur" href="https://www.cardmarket.com/en/OnePiece/Products/Singles/Romance-Dawn/Shanks-OP01-120-V2?u=1">1,204.86€</a></td></tr>')
    >>> limitless_links("op01-romance-dawn", row)
    [{'art': 'OP01-120_p1', 'page': 'op01-romance-dawn', 'own': True, 'expansion': 'Romance-Dawn', 'version': 2, 'eur': 1204.86, 'path': 'Romance-Dawn/Shanks-OP01-120-V2', 'tcgplayer': 4321}]
    >>> limitless_links("prb01-the-best", row.replace("-V2", ""))[0]["own"], limitless_links("prb01-the-best", row.replace("-V2", ""))[0]["version"]
    (False, 1)
    """
    out = []
    for art, body in ROW.findall(page):
        m = CM_LINK.search(body)
        if not m:
            continue
        v = re.search(r"-V(\d+)$", m.group(2))
        tcg = TCG_PRODUCT.search(body)
        out.append({
            "art": art,
            "page": slug,
            "own": slug.lower().startswith(art.split("-")[0].lower() + "-"),
            "expansion": m.group(1),
            "version": int(v.group(1)) if v else 1,
            "eur": price(re.sub(r"[^\d.]", "", m.group(3))),
            "path": f"{m.group(1)}/{m.group(2)}",
            "tcgplayer": int(tcg.group(1)) if tcg else None,
        })
    return out


def cardmarket_versions(products: list[dict]) -> dict[tuple[str, int], list[int]]:
    """(card ID, expansion ID) → Cardmarket product IDs of its versions.
    Cardmarket's catalog doesn't say which version (art) a product is, and
    their order isn't the V1, V2… order of its website.

    >>> cardmarket_versions([{"idProduct": 9, "name": "Shanks (OP01-120)", "idExpansion": 1},
    ...     {"idProduct": 7, "name": "Shanks (OP01-120)", "idExpansion": 1}, {"idProduct": 8, "name": "DON!!", "idExpansion": 1}])
    {('OP01-120', 1): [7, 9]}
    """
    out: dict[tuple[str, int], list[int]] = {}
    for p in products:
        m = CM_NAME.search(p.get("name", ""))
        if m:
            out.setdefault((m.group(1), p["idExpansion"]), []).append(p["idProduct"])
    return {k: sorted(v) for k, v in out.items()}


def product_of(link: dict, versions: dict, guide: dict[int, dict], expansion_id: int) -> int | None:
    """The product a Limitless link points to: of the card's products in the
    expansion, the one whose trend price is the price Limitless shows (it
    shows Cardmarket's trend, refreshed daily). None when no product or more
    than one has that price, e.g. when Limitless hasn't caught up yet.

    >>> versions = {("OP02-025", 5): [1, 2]}
    >>> guide = {1: {"trend": 31.05}, 2: {"trend": 0.16}}
    >>> [product_of({"art": a, "eur": e}, versions, guide, 5) for a, e in [("OP02-025", 0.16), ("OP02-025_p1", 31.05), ("OP02-025", 9.0)]]
    [2, 1, None]
    """
    if link.get("eur") is None:
        return None
    ids = versions.get((link["art"].split("_")[0], expansion_id), [])
    found = [i for i in ids if guide.get(i, {}).get("trend") is not None and abs(guide[i]["trend"] - link["eur"]) < 0.005]
    return found[0] if len(found) == 1 else None


def expansion_ids(links: list[dict], versions: dict, guide: dict[int, dict]) -> dict[str, int]:
    """Cardmarket expansion name (as in Limitless's links) → expansion ID.
    The downloads don't name expansions, so each name takes the expansion
    where the prices Limitless shows for it are the trend price of exactly
    one of the card's products most often, when that is clear (at least 3
    matches, twice the next best).

    >>> versions = {("OP01-001", 5): [10], ("OP01-001", 6): [20], ("OP01-002", 5): [11], ("OP01-002", 6): [21], ("OP01-003", 5): [12]}
    >>> guide = {10: {"trend": 1.0}, 20: {"trend": 1.0}, 11: {"trend": 2.0}, 21: {"trend": 9.0}, 12: {"trend": 3.0}}
    >>> links = [{"art": f"OP01-00{i}", "version": 1, "expansion": "Romance-Dawn", "eur": float(i)} for i in (1, 2, 3)]
    >>> expansion_ids(links, versions, guide)
    {'Romance-Dawn': 5}
    """
    by_card: dict[str, list[int]] = {}
    for card_id, exp in versions:
        by_card.setdefault(card_id, []).append(exp)
    votes: dict[str, dict[int, int]] = {}
    for link in links:
        for exp in by_card.get(link["art"].split("_")[0], []):
            if product_of(link, versions, guide, exp) is not None:
                counts = votes.setdefault(link["expansion"], {})
                counts[exp] = counts.get(exp, 0) + 1
    out = {}
    for name, counts in sorted(votes.items()):
        ranked = sorted(counts.values(), reverse=True) + [0]
        best = max(counts, key=counts.get)
        if ranked[0] >= 3 and ranked[0] >= 2 * ranked[1]:
            out[name] = best
    return out


PROMO_CODES = ("PROMO", "OTHER")


def tokens(text: str) -> set[str]:
    """Words of a product name, without bracketed codes.

    >>> sorted(tokens("GIFT COLLECTION 2023 [GC-01]")), sorted(tokens("Premium Card Collection -Best Selection Vol.2-"))
    (['2023', 'collection', 'gift'], ['2', 'best', 'card', 'collection', 'premium', 'selection', 'vol'])
    """
    return set(re.findall(r"[a-z0-9]+", re.sub(r"\[[^\]]*\]", " ", html.unescape(text).lower())))


def source_page(code: str, obtained: str | None, pages: set[str], titles: dict[str, str]) -> str | None:
    """The Limitless page (of `pages`, those listing the card) for a product
    on the official card list: a set or deck by its code ("OP-05",
    "OP15-EB04" → op15-…), a promo product by its name, which must match one
    promo page's title clearly (the same numbers, most words shared, ahead
of the rest).

    >>> pages = {"op05-awakening", "op01-romance-dawn", "gift-collection-01", "premium-card-collection-25th-edition", "event-pack-01"}
    >>> titles = {"gift-collection-01": "Gift Collection 2023", "premium-card-collection-25th-edition": "Premium Card Collection -25th Edition-",
    ...           "event-pack-01": "Event Pack Vol.1"}
    >>> source_page("OP-05", None, pages, titles), source_page("OTHER", "GIFT COLLECTION 2023 [GC-01]", pages, titles)
    ('op05-awakening', 'gift-collection-01')
    >>> source_page("OTHER", "Premium Card Collection -25th Edition-", pages, titles), source_page("PROMO", "Event Pack Vol.2", pages, titles)
    ('premium-card-collection-25th-edition', None)
    >>> source_page("ST-10", None, pages, titles), source_page("OTHER", None, pages, titles)
    (None, None)
    """
    if code not in PROMO_CODES:
        m = re.match(r"([A-Z]+)-?(\d+)", code)
        found = [p for p in pages if m and p.lower().startswith(f"{m.group(1)}{m.group(2)}-".lower())]
        return found[0] if len(found) == 1 else None
    if not obtained:
        return None
    words = tokens(obtained)
    numbers = {w for w in words if re.search(r"\d", w)}
    # Numbers ("Vol.2", "2023", "25th") must agree exactly; then most words shared.
    scored = sorted(((len(words & tokens(titles[p])) / len(words | tokens(titles[p])), p) for p in pages
                     if p in titles and {w for w in tokens(titles[p]) if re.search(r"\d", w)} == numbers), reverse=True)
    if not scored or scored[0][0] < 0.6 or (len(scored) > 1 and scored[1][0] == scored[0][0]):
        return None
    return scored[0][1]


def suffix_number(print_id: str) -> int:
    m = re.search(r"_[pr](\d+)$", print_id)
    return int(m.group(1)) if m else 0


def match_printings(links: list[dict], sources: dict[str, list], titles: dict[str, str]) -> list[dict]:
    """Limitless rows paired with the catalog's printings (Bandai's IDs), as
    the rows plus `printing`.

    Limitless numbers alternate arts its own way for cards with many (its
    OP01-016_p7 is the PRB-01 manga art, Bandai's OP01-016_p8), so rows are
    paired by product instead: each printing goes with the rows of the
    Limitless page of the product it came from (`sources`: printing ID →
    [[product code, where obtained], …] from tools/fetch_catalog.py, see
    `source_page`). On that page, alternate arts (`_p`) pair with its `_p`
    rows and the standard art or a reprint (`_r`) with its plain rows, in
    order, when both have as many. The standard art pairs on its own set's
    page when it has one (EB04 cards came out in OP-14 and OP-15, P- cards in
    promo products). Anything else stays unpaired (the apps search instead).

    >>> links = [{"art": a, "page": p} for a, p in [("OP01-016", "op01-rd"), ("OP01-016_p1", "op01-rd"), ("OP01-016_p7", "prb01-best"),
    ...          ("OP01-016_p6", "anniversary-set"), ("OP01-016_p2", "pcc-25th"), ("OP01-016", "prb01-best")]]
    >>> sources = {"OP01-016": [["OP-01", "-ROMANCE DAWN- [OP01]"], ["ST-31", "x"]], "OP01-016_p1": [["OP-01", "x"]],
    ...            "OP01-016_p8": [["PRB-01", "x"]], "OP01-016_p7": [["OTHER", "English Version 1st Anniversary Set"]],
    ...            "OP01-016_p2": [["OTHER", "Premium Card Collection -25th Edition-"]], "OP01-016_p5": [["OTHER", "GIFT COLLECTION 2023 [GC-01]"]]}
    >>> titles = {"anniversary-set": "English Version 1st Anniversary Set", "pcc-25th": "Premium Card Collection -25th Edition-"}
    >>> [(l["printing"], l["art"], l["page"]) for l in match_printings(links, sources, titles)]
    [('OP01-016', 'OP01-016', 'op01-rd'), ('OP01-016_p1', 'OP01-016_p1', 'op01-rd'), ('OP01-016_p2', 'OP01-016_p2', 'pcc-25th'), ('OP01-016_p7', 'OP01-016_p6', 'anniversary-set'), ('OP01-016_p8', 'OP01-016_p7', 'prb01-best')]
    >>> [l["page"] for l in match_printings([{"art": "EB04-001", "page": "op15-kami"}], {"EB04-001": [["OP15-EB04", "x"]]}, {})]
    ['op15-kami']
    """
    rows: dict[tuple[str, str], list[dict]] = {}
    for link in links:
        rows.setdefault((link["art"].split("_")[0], link["page"]), []).append(link)
    pages_of: dict[str, set[str]] = {}
    for card, page in rows:
        pages_of.setdefault(card, set()).add(page)
    groups: dict[tuple[str, str], list[str]] = {}
    for printing, origins in sources.items():
        card = printing.split("_")[0]
        pages = {source_page(code, obtained, pages_of.get(card, set()), titles) for code, obtained in origins}
        pages.discard(None)
        own = {p for p in pages if p.lower().startswith(card.split("-")[0].lower() + "-")}
        if printing == card and own:  # the standard art: its own set's page when it has one
            pages = own
        if len(pages) == 1:
            groups.setdefault((card, pages.pop()), []).append(printing)
    out = []
    for key, printings in groups.items():
        found = rows.get(key, [])
        for alt in (False, True):
            ours = sorted((p for p in printings if ("_p" in p) == alt), key=suffix_number)
            theirs = sorted((l for l in found if ("_p" in l["art"]) == alt), key=lambda l: suffix_number(l["art"]))
            if ours and len(ours) == len(theirs):
                out += [dict(l, printing=p) for p, l in zip(ours, theirs)]
    return sorted(out, key=lambda l: (l["printing"].split("_")[0], suffix_number(l["printing"]), l["printing"]))


def art_products(matched: list[dict], versions: dict, guide: dict[int, dict], expansions: dict[str, int]) -> dict[str, int]:
    """Printing ID → Cardmarket product, from its paired Limitless rows
    (`match_printings`): the product their link points to (`product_of`),
    when that is one product that no other printing also got.

    >>> versions = {("OP01-016", 5): [1, 2], ("OP01-016", 7): [9]}
    >>> guide = {1: {"trend": 4.0}, 2: {"trend": 80.0}, 9: {"trend": 900.0}}
    >>> row = lambda printing, exp, eur: {"printing": printing, "art": "OP01-016", "expansion": exp, "eur": eur}
    >>> art_products([row("OP01-016", "RD", 4.0), row("OP01-016_p1", "RD", 80.0), row("OP01-016_p8", "Best", 900.0)], versions, guide, {"RD": 5, "Best": 7})
    {'OP01-016': 1, 'OP01-016_p1': 2, 'OP01-016_p8': 9}
    >>> art_products([row("OP01-016_p2", "RD", 80.0), row("OP01-016_p1", "RD", 80.0), row("OP01-016_p4", "RD", 9.0)], versions, guide, {"RD": 5})
    {}
    """
    found: dict[str, set] = {}
    for link in matched:
        if link["expansion"] in expansions:
            found.setdefault(link["printing"], set()).add(product_of(link, versions, guide, expansions[link["expansion"]]))
    products = {p: ids.pop() for p, ids in found.items() if len(ids) == 1 and None not in ids}
    claimed: dict[int, int] = {}
    for product in products.values():
        claimed[product] = claimed.get(product, 0) + 1
    return {p: product for p, product in sorted(products.items()) if claimed[product] == 1}


def art_links(matched: list[dict], products: dict[str, int], versions: dict, guide: dict[int, dict],
              expansions: dict[str, int]) -> dict[str, dict]:
    """Printing ID → where it is sold: {"cardmarket": product page path,
    "tcgplayer": product ID}, from the paired Limitless row whose Cardmarket
    product is the one `art_products` gave the printing, so both links are of
    the same art.

    >>> versions = {("OP15-118", 5): [1, 2]}
    >>> guide = {1: {"trend": 4.0}, 2: {"trend": 480.0}}
    >>> row = lambda eur, path, tcg: {"printing": "OP15-118_p2", "art": "OP15-118_p2", "expansion": "AKI", "eur": eur, "path": path, "tcgplayer": tcg}
    >>> matched = [row(4.0, "AKI/Enel-OP15-118", None), row(480.0, "AKI/Enel-OP15-118-V3", 685479)]
    >>> art_links(matched, {"OP15-118_p2": 2}, versions, guide, {"AKI": 5})
    {'OP15-118_p2': {'cardmarket': 'AKI/Enel-OP15-118-V3', 'tcgplayer': 685479}}
    >>> art_links([dict(matched[1], tcgplayer=None)], {"OP15-118_p2": 2}, versions, guide, {"AKI": 5})
    {'OP15-118_p2': {'cardmarket': 'AKI/Enel-OP15-118-V3'}}
    """
    out: dict[str, dict] = {}
    for link in matched:
        printing = link["printing"]
        if printing in out or printing not in products or link["expansion"] not in expansions:
            continue
        if product_of(link, versions, guide, expansions[link["expansion"]]) == products[printing]:
            out[printing] = {"cardmarket": link["path"], **({"tcgplayer": link["tcgplayer"]} if link.get("tcgplayer") else {})}
    return dict(sorted(out.items()))


def cardmarket_snapshot(today: str, sources: dict[str, list]) -> tuple[dict[str, dict], dict[str, dict]]:
    """Today's lowest Cardmarket price of every printing that can be paired
    with a Cardmarket product (see `match_printings`, `art_products`), and
    where those printings are sold (see `art_links`)."""
    links = []
    for slug in limitless_set_slugs(fetch_text(LIMITLESS + "/cards")):
        links += limitless_links(slug, fetch_text(f"{LIMITLESS}/cards/{slug}?display=list"))
        time.sleep(1)  # be gentle with Limitless
    titles = limitless_promo_pages(fetch_text(LIMITLESS + "/cards/promos"))
    for slug in titles:
        links += limitless_links(slug, fetch_text(f"{LIMITLESS}/cards/{slug}?display=list"))
        time.sleep(1)
    versions = cardmarket_versions(fetch_json(CM_PRODUCTS)["products"])
    guide = {g["idProduct"]: g for g in fetch_json(CM_PRICE_GUIDE)["priceGuides"]}
    expansions = expansion_ids(links, versions, guide)
    matched = match_printings(links, sources, titles)
    products = art_products(matched, versions, guide, expansions)
    lows = {art: price(guide.get(pid, {}).get("low")) for art, pid in products.items()}
    print(f"  Cardmarket: {len(expansions)} expansions, {len(matched)} rows paired, {len(products)} printings matched, "
          f"{sum(v is not None for v in lows.values())} with a listing", file=sys.stderr)
    snap = {art: {"date": today, "low": low, "market": None} for art, low in lows.items() if low is not None}
    return snap, art_links(matched, products, versions, guide, expansions)


def load_history(path: str) -> dict[str, list]:
    if os.path.exists(path):
        with open(path, encoding="utf-8") as f:
            return json.load(f)
    return {}


def save_json(path: str, data) -> None:
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8") as f:
        json.dump(data, f, separators=(",", ":"))
        f.write("\n")


def merge_history(history: dict[str, list], snap: dict[str, dict], today: str) -> dict[str, list]:
    """Adds today's snapshot to the history (one entry per print ID and
    scrape date) and drops entries older than the 7-day window.

    >>> h = {"A": [["2026-11-20", 1.0, 1.0], ["2026-11-29", 2.0, 2.0]]}
    >>> merge_history(h, {"A": {"date": "2026-11-30", "low": 3.0, "market": 4.0}}, "2026-11-30")
    {'A': [['2026-11-29', 2.0, 2.0], ['2026-11-30', 3.0, 4.0]]}
    """
    start = (dt.date.fromisoformat(today) - dt.timedelta(days=WINDOW_DAYS - 1)).isoformat()
    merged: dict[str, list] = {}
    for pid in sorted(set(history) | set(snap)):
        entries = {e[0]: e for e in history.get(pid, [])}
        if pid in snap:
            s = snap[pid]
            entries[s["date"]] = [s["date"], s["low"], s["market"]]
        kept = [entries[d] for d in sorted(entries) if start <= d <= today]
        if kept:
            merged[pid] = kept
    return merged


def summarize(history: dict[str, list], current: str = "low") -> dict[str, dict]:
    """Print ID → {low}: the latest lowest listing. With `current="price"`
    (Cardmarket, which has one price per day): {price}, the latest price.
    No averages: the apps show only the minimum price.

    >>> summarize({"A": [["2026-11-29", 2.0, 2.0], ["2026-11-30", 3.0, 5.0]], "B": [["2026-11-30", 1.5, None]], "C": [["2026-11-30", None, 9.0]]})
    {'A': {'low': 3.0}, 'B': {'low': 1.5}}
    >>> summarize({"A": [["2026-11-29", None, 2.0], ["2026-11-30", None, 5.0]]}, current="price")
    {'A': {'price': 5.0}}
    """
    out: dict[str, dict] = {}
    for pid, entries in sorted(history.items()):
        markets = [e[2] for e in entries if e[2] is not None]
        lows = [e[1] for e in entries if e[1] is not None]
        row = {}
        if current == "price" and markets:
            row["price"] = markets[-1]
        if current == "low" and lows:
            row["low"] = lows[-1]
        if row:
            out[pid] = row
    return out


def day_number(iso: str) -> int:
    return dt.date.fromisoformat(iso).toordinal()


def lows_on(history: dict[str, list], day: str) -> dict[str, int]:
    """Print ID → the price shown on `day`, in cents: its latest low from the
    7 days up to `day` (as `summarize` would have shown that day).

    >>> lows_on({"A": [["2026-11-28", 1.0, None], ["2026-11-30", 2.5, None]], "B": [["2026-11-20", 3.0, None]]}, "2026-11-29")
    {'A': 100}
    """
    start = (dt.date.fromisoformat(day) - dt.timedelta(days=WINDOW_DAYS - 1)).isoformat()
    out: dict[str, int] = {}
    for pid, entries in history.items():
        lows = [e[1] for e in entries if start <= e[0] <= day and e[1] is not None]
        if lows:
            out[pid] = round(lows[-1] * 100)
    return out


def moved(last: int, cents: int) -> bool:
    """Whether a price moved enough from the last recorded one to record it.

    >>> moved(1000, 1020), moved(1000, 1040), moved(10, 14), moved(10, 15), moved(0, 1), moved(1, 0)
    (False, True, False, True, True, True)
    """
    if last == 0 or cents == 0:
        return last != cents
    return abs(cents - last) >= max(MOVE_RELATIVE * last, MOVE_CENTS)


def update_long_history(long: dict | None, history: dict[str, list], today: str, currency: str) -> dict:
    """Adds the days since the long history's last update (up to `today`)
    from the 7-day history, and drops what is older than a year.

    `long`: {"currency", "points": {print ID: [day, cents, ...]}} with days
    as absolute day numbers (date.toordinal()); `save` makes them relative.

    >>> d = lambda iso: day_number(iso)
    >>> h = {"A": [["2026-11-30", 10.0, None], ["2026-12-01", 10.1, None], ["2026-12-02", 12.0, None]]}
    >>> out = update_long_history(None, h, "2026-12-02", "USD")
    >>> [(p - d("2026-11-30") if i % 2 == 0 else p) for i, p in enumerate(out["points"]["A"])]
    [0, 1000, 2, 1200]
    >>> out["updated"]
    '2026-12-02'
    >>> h2 = {"A": [["2026-11-30", 10.0, None]]}
    >>> out = update_long_history(None, h2, "2026-12-08", "USD")
    >>> [(p - d("2026-11-30") if i % 2 == 0 else p) for i, p in enumerate(out["points"]["A"])]
    [0, 1000, 7, 0]
    """
    points: dict[str, list[int]] = {k: list(v) for k, v in (long or {}).get("points", {}).items()}
    last_updated = (long or {}).get("updated")
    dates = sorted({e[0] for entries in history.values() for e in entries if e[0] <= today} | {today})
    days = [d for d in dates if last_updated is None or d > last_updated]
    # Days between recorded dates (a missed run) are filled in too.
    if days:
        first = dt.date.fromisoformat(days[0])
        days = [(first + dt.timedelta(days=i)).isoformat() for i in range(day_number(today) - first.toordinal() + 1)]
    for day in days:
        n = day_number(day)
        lows = lows_on(history, day)
        for pid in sorted(set(points) | set(lows)):
            series = points.setdefault(pid, [])
            cents = lows.get(pid, 0)
            last = series[-1] if series else 0
            if (not series and cents) or (series and moved(last, cents)):
                series += [n, cents]
    # A year: points before it are dropped, except the last one, which holds
    # into the window and is moved to its first day.
    start = day_number(today) - LONG_DAYS + 1
    kept: dict[str, list[int]] = {}
    for pid, series in sorted(points.items()):
        pairs = [series[i:i + 2] for i in range(0, len(series), 2)]
        before = [p for p in pairs if p[0] < start]
        inside = [p for p in pairs if p[0] >= start]
        if before and (not inside or inside[0][0] > start):
            inside.insert(0, [start, before[-1][1]])
        while inside and inside[0][1] == 0:  # nothing before a printing's first price
            inside.pop(0)
        if inside:
            kept[pid] = [x for p in inside for x in p]
    return {"currency": currency, "updated": max(today, last_updated or today), "points": kept}


def load_long_history(path: str) -> dict[str, dict]:
    """price-history.json → per marketplace, `update_long_history`'s form."""
    if not os.path.exists(path):
        return {}
    with open(path, encoding="utf-8") as f:
        data = json.load(f)
    base = day_number(data["start"])
    out = {}
    for market in ("tcgplayer", "cardmarket"):
        m = data.get(market)
        if m:
            out[market] = {"currency": m["currency"], "updated": data["updated"],
                           "points": {pid: [x + base if i % 2 == 0 else x for i, x in enumerate(s)]
                                      for pid, s in m["prices"].items()}}
    return out


def long_history_file(markets: dict[str, dict], updated: str) -> dict:
    """The price-history.json written for the apps: days relative to `start`.

    >>> long_history_file({"tcgplayer": {"currency": "USD", "points": {"A": [day_number("2026-12-01"), 100, day_number("2026-12-03"), 120]}}}, "2026-12-03")
    {'updated': '2026-12-03', 'start': '2026-12-01', 'tcgplayer': {'currency': 'USD', 'prices': {'A': [0, 100, 2, 120]}}}
    """
    firsts = [s[0] for m in markets.values() for s in m["points"].values() if s]
    base = min(firsts) if firsts else day_number(updated)
    out: dict = {"updated": updated, "start": dt.date.fromordinal(base).isoformat()}
    for market in ("tcgplayer", "cardmarket"):
        if market in markets:
            m = markets[market]
            out[market] = {"currency": m["currency"],
                           "prices": {pid: [x - base if i % 2 == 0 else x for i, x in enumerate(s)]
                                      for pid, s in m["points"].items()}}
    return out


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--out", default=os.path.join(ROOT, "OnePieceTCG", "OnePieceTCG", "Prices", "prices.json"))
    ap.add_argument("--links", default=os.path.join(ROOT, "OnePieceTCG", "OnePieceTCG", "Prices", "links.json"))
    ap.add_argument("--history", default=os.path.join(ROOT, "tools", "data", "price_history.json"))
    ap.add_argument("--cardmarket-history", default=os.path.join(ROOT, "tools", "data", "price_history_cardmarket.json"))
    ap.add_argument("--long-history", default=os.path.join(ROOT, "OnePieceTCG", "OnePieceTCG", "Prices", "price-history.json"))
    ap.add_argument("--sources", default=os.path.join(ROOT, "tools", "data", "printing_sources.json"))
    ap.add_argument("--today", default=dt.datetime.now(dt.timezone.utc).date().isoformat())
    args = ap.parse_args()

    # Each source updates on its own: when one is down its history keeps the
    # earlier days (and drops days older than the window).
    snaps: dict[str, dict] = {"tcgplayer": {}, "cardmarket": {}}
    # Buy links: today's where found, else the last file's.
    old = load_history(args.links)
    links: dict[str, dict] = dict(old.get("links", {})) if isinstance(old, dict) else {}
    try:
        api_cards: list[dict] = []
        for name in OPTCG_API_LISTS:
            api_cards += fetch_json(OPTCG_API + name + "/")
        snaps["tcgplayer"] = snapshot(api_cards)
    except Exception as exc:
        print(f"  warning: no TCGplayer prices from the OPTCG API: {exc}", file=sys.stderr)
    try:
        snaps["cardmarket"], new_links = cardmarket_snapshot(args.today, load_history(args.sources))
        links.update(new_links)
    except Exception as exc:
        print(f"  warning: no Cardmarket prices: {exc}", file=sys.stderr)
    if not snaps["tcgplayer"] and not snaps["cardmarket"]:
        print("no prices from any source; keeping the current files", file=sys.stderr)
        return 1
    print(f"{len(snaps['tcgplayer'])} TCGplayer, {len(snaps['cardmarket'])} Cardmarket prices", file=sys.stderr)

    tcg_history = merge_history(load_history(args.history), snaps["tcgplayer"], args.today)
    cm_history = merge_history(load_history(args.cardmarket_history), snaps["cardmarket"], args.today)
    save_json(args.history, tcg_history)
    save_json(args.cardmarket_history, cm_history)
    prices = summarize(tcg_history)
    cardmarket = summarize(cm_history)
    save_json(args.out, {
        "source": "TCGplayer", "currency": "USD", "updated": args.today, "windowDays": WINDOW_DAYS,
        "prices": prices,
        "cardmarket": {"source": "Cardmarket", "currency": "EUR", "prices": cardmarket},
    })
    long = load_long_history(args.long_history)
    markets = {
        "tcgplayer": update_long_history(long.get("tcgplayer"), tcg_history, args.today, "USD"),
        "cardmarket": update_long_history(long.get("cardmarket"), cm_history, args.today, "EUR"),
    }
    save_json(args.long_history, long_history_file(markets, args.today))
    if links:
        save_json(args.links, {"updated": args.today, "links": dict(sorted(links.items()))})
    print(f"wrote {len(prices)} TCGplayer + {len(cardmarket)} Cardmarket prices, {len(links)} buy links -> {args.out}, {args.links}", file=sys.stderr)
    return 0


if __name__ == "__main__":
    sys.exit(main())
