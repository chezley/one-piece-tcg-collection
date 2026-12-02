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
its Cardmarket version. See `art_products` for which arts are matched; the
apps fall back to TCGplayer for the rest (reprints, promos, arts Limitless
numbers differently).

Each run adds that day's price to a per-marketplace history
(tools/data/price_history.json and price_history_cardmarket.json, keeping 7
days) and the apps show the latest one. If a source is down, its history keeps
the earlier days and the other still updates; prices not updated in the last 7
days are left out rather than shown as current. Run daily (the play-rate
workflow does).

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
    python3 tools/fetch_prices.py [--out PATH] [--links PATH] [--history PATH] [--cardmarket-history PATH] [--today YYYY-MM-DD]
"""
from __future__ import annotations

import argparse
import datetime as dt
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
    Promo products have their own index (`limitless_promo_slugs`).

    >>> limitless_set_slugs('<a href="/cards/op01-romance-dawn"><a href="/cards/advanced"><a href="/cards/promos"><a href="/cards/op01-romance-dawn">')
    ['op01-romance-dawn']
    """
    slugs = set(re.findall(r'href="/cards/([a-z]+\d+[a-z0-9-]*)"', index_html, re.I))
    return sorted(s for s in slugs if re.match(r"(op|st|eb|prb)\d+-", s, re.I))


def limitless_promo_slugs(promos_html: str) -> list[str]:
    """Promo product pages linked from Limitless's promo index
    ("event-pack-01", "championship-2024-top-players-pack").

    >>> limitless_promo_slugs('<a href="/cards/event-pack-01"><a href="/cards/advanced"><a href="/cards/event-pack-01"><a href="/decks">')
    ['event-pack-01']
    """
    slugs = set(re.findall(r'href="/cards/([a-z0-9][a-z0-9-]*)"', promos_html, re.I))
    return sorted(slugs - {"advanced", "promos"})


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


def art_products(links: list[dict], versions: dict, guide: dict[int, dict], expansions: dict[str, int],
                 catalog_arts: dict[str, set[str]], tcgplayer_low: dict[str, float]) -> dict[str, int]:
    """Printing ID → Cardmarket product. An art's link is taken from its own
    set's page, or from the only page that links it to one product.

    Limitless names alternate arts by Bandai's numbering for most cards but
    not all (ST06-010's `_p2` and `_p3` are its `_p1` and `_p2`). A card's
    alternate arts are taken when every art Limitless lists is one the
    catalog has (`catalog_arts`: card ID → its standard and `_p` printings);
    the catalog may have more, e.g. promo arts Limitless doesn't list (right
    for ~96% of checked arts when the lists match exactly, ~87-90% when
    Limitless lists fewer). Only the pages the art's link comes from count:
    other products' pages number arts their own way (Limitless's OP01-120_p4
    on the PRB-01 page). Promo product pages (links marked `promo`) often
    number arts their own way and link a promo card's reprints, so any art
    taken from one (standard art included) needs the TCGplayer check below.
    Otherwise an alternate art is taken only when TCGplayer confirms it: its
    Cardmarket low is within 2x of the TCGplayer low of that art and of no
    other art of the card. Standard arts from set pages are always taken.

    >>> versions = {("OP01-120", 5): [1, 2], ("OP01-120", 7): [9], ("ST06-010", 8): [4, 5, 6]}
    >>> guide = {1: {"trend": 4.0, "low": 3.0}, 2: {"trend": 80.0, "low": 70.0}, 9: {"trend": 5.0},
    ...          4: {"trend": 0.1, "low": 0.02}, 5: {"trend": 2.0, "low": 1.0}, 6: {"trend": 30.0, "low": 25.0}}
    >>> link = lambda art, own, exp, eur: {"art": art, "page": exp, "own": own, "expansion": exp, "eur": eur}
    >>> links = [link("OP01-120", True, "RD", 4.0), link("OP01-120_p1", True, "RD", 80.0), link("OP01-120", False, "Best", 5.0),
    ...          link("OP01-120_p4", False, "Best", 5.0),
    ...          link("ST06-010", True, "ST6", 0.1), link("ST06-010_p1", True, "ST6", 2.0), link("ST06-010_p2", True, "ST6", 30.0)]
    >>> catalog = {"OP01-120": {"OP01-120", "OP01-120_p1", "OP01-120_p5"}, "ST06-010": {"ST06-010", "ST06-010_p2", "ST06-010_p3"}}
    >>> art_products(links, versions, guide, {"RD": 5, "Best": 7, "ST6": 8}, catalog, {"ST06-010_p2": 2.5, "ST06-010_p3": 28.0})
    {'OP01-120': 1, 'OP01-120_p1': 2, 'ST06-010': 4}
    >>> promo = [dict(l, promo=True) for l in links[:2]]
    >>> art_products(promo, versions, guide, {"RD": 5}, catalog, {"OP01-120_p1": 60.0})
    {'OP01-120_p1': 2}
    >>> art_products(promo, versions, guide, {"RD": 5}, catalog, {"OP01-120": 3.5})
    {'OP01-120': 1}
    """
    by_art: dict[str, list[dict]] = {}
    for link in links:
        by_art.setdefault(link["art"], []).append(link)
    page_arts: dict[tuple[str, str], set[str]] = {}
    for link in links:
        page_arts.setdefault((link["art"].split("_")[0], link.get("page", "")), set()).add(link["art"])
    out = {}
    for art, found in sorted(by_art.items()):
        card_id = art.split("_")[0]
        catalog = catalog_arts.get(card_id, set())
        if art not in catalog:
            continue
        own = [l for l in found if l["own"]] or found
        listed = set().union(*(page_arts[(card_id, l.get("page", ""))] for l in own))
        products = {product_of(l, versions, guide, expansions[l["expansion"]]) for l in own if l["expansion"] in expansions}
        if len(products) != 1 or None in products:
            continue
        product = products.pop()
        if any(l.get("promo") for l in own) or (art != card_id and not listed <= catalog):
            low = price(guide.get(product, {}).get("low"))
            near = [a for a in catalog if low and tcgplayer_low.get(a) and 0.5 <= low / tcgplayer_low[a] <= 2]
            if near != [art]:
                continue
        out[art] = product
    return out


def art_links(links: list[dict], products: dict[str, int], versions: dict, guide: dict[int, dict],
              expansions: dict[str, int]) -> dict[str, dict]:
    """Printing ID → where it is sold: {"cardmarket": product page path,
    "tcgplayer": product ID}, from the Limitless row (its own set's page
    first) that the art's Cardmarket product was matched through, so both
    links are of the same art. Only arts `art_products` matched.

    >>> versions = {("OP15-118", 5): [1, 2]}
    >>> guide = {1: {"trend": 4.0}, 2: {"trend": 480.0}}
    >>> row = lambda own, eur, path, tcg: {"art": "OP15-118_p2", "own": own, "expansion": "AKI", "eur": eur, "path": path, "tcgplayer": tcg}
    >>> links = [row(False, 4.0, "AKI/Enel-OP15-118", None), row(True, 480.0, "AKI/Enel-OP15-118-V3", 685479)]
    >>> art_links(links, {"OP15-118_p2": 2}, versions, guide, {"AKI": 5})
    {'OP15-118_p2': {'cardmarket': 'AKI/Enel-OP15-118-V3', 'tcgplayer': 685479}}
    >>> art_links([dict(links[1], tcgplayer=None)], {"OP15-118_p2": 2}, versions, guide, {"AKI": 5})
    {'OP15-118_p2': {'cardmarket': 'AKI/Enel-OP15-118-V3'}}
    """
    out: dict[str, dict] = {}
    for link in sorted(links, key=lambda l: not l["own"]):
        art = link["art"]
        if art in out or art not in products or link["expansion"] not in expansions:
            continue
        if product_of(link, versions, guide, expansions[link["expansion"]]) == products[art]:
            out[art] = {"cardmarket": link["path"], **({"tcgplayer": link["tcgplayer"]} if link.get("tcgplayer") else {})}
    return dict(sorted(out.items()))


def catalog_arts(catalog_dir: str) -> dict[str, set[str]]:
    """Card ID → its standard and alternate-art (`_p`) printing IDs."""
    out: dict[str, set[str]] = {}
    for name in sorted(os.listdir(catalog_dir)):
        if name.endswith(".json"):
            with open(os.path.join(catalog_dir, name), encoding="utf-8") as f:
                for c in json.load(f).get("cards", []):
                    out[c["id"]] = {c["id"], *(v for v in c.get("variants", []) if "_p" in v)}
    return out


def cardmarket_snapshot(today: str, catalog_dir: str, tcgplayer_low: dict[str, float]) -> tuple[dict[str, dict], dict[str, dict]]:
    """Today's lowest Cardmarket price of every art that can be matched to a
    Cardmarket product (see `art_products`), and where those arts are sold
    (see `art_links`)."""
    links = []
    for slug in limitless_set_slugs(fetch_text(LIMITLESS + "/cards")):
        links += limitless_links(slug, fetch_text(f"{LIMITLESS}/cards/{slug}?display=list"))
        time.sleep(1)  # be gentle with Limitless
    for slug in limitless_promo_slugs(fetch_text(LIMITLESS + "/cards/promos")):
        links += [dict(l, promo=True) for l in limitless_links(slug, fetch_text(f"{LIMITLESS}/cards/{slug}?display=list"))]
        time.sleep(1)
    versions = cardmarket_versions(fetch_json(CM_PRODUCTS)["products"])
    guide = {g["idProduct"]: g for g in fetch_json(CM_PRICE_GUIDE)["priceGuides"]}
    expansions = expansion_ids(links, versions, guide)
    products = art_products(links, versions, guide, expansions, catalog_arts(catalog_dir), tcgplayer_low)
    lows = {art: price(guide.get(pid, {}).get("low")) for art, pid in products.items()}
    print(f"  Cardmarket: {len(expansions)} expansions, {len(products)} arts matched, "
          f"{sum(v is not None for v in lows.values())} with a listing", file=sys.stderr)
    snap = {art: {"date": today, "low": low, "market": None} for art, low in lows.items() if low is not None}
    return snap, art_links(links, products, versions, guide, expansions)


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


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--out", default=os.path.join(ROOT, "OnePieceTCG", "OnePieceTCG", "Prices", "prices.json"))
    ap.add_argument("--links", default=os.path.join(ROOT, "OnePieceTCG", "OnePieceTCG", "Prices", "links.json"))
    ap.add_argument("--history", default=os.path.join(ROOT, "tools", "data", "price_history.json"))
    ap.add_argument("--cardmarket-history", default=os.path.join(ROOT, "tools", "data", "price_history_cardmarket.json"))
    ap.add_argument("--catalog", default=os.path.join(ROOT, "OnePieceTCG", "OnePieceTCG", "CatalogData"))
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
        # TCGplayer lows confirm Cardmarket matches (see art_products); the last
        # known ones when the OPTCG API is down.
        tcg_low = {k: v["low"] for k, v in summarize(merge_history(load_history(args.history), snaps["tcgplayer"], args.today)).items() if "low" in v}
        snaps["cardmarket"], new_links = cardmarket_snapshot(args.today, args.catalog, tcg_low)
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
    if links:
        save_json(args.links, {"updated": args.today, "links": dict(sorted(links.items()))})
    print(f"wrote {len(prices)} TCGplayer + {len(cardmarket)} Cardmarket prices, {len(links)} buy links -> {args.out}, {args.links}", file=sys.stderr)
    return 0


if __name__ == "__main__":
    sys.exit(main())
