#!/usr/bin/env python3
"""Build the card price file: per printing, the current price and the 7-day
average on TCGplayer and on Cardmarket (the marketplace picked in Settings).

TCGplayer (US dollars, every printing): read from the OPTCG API
(optcgapi.com), which lists every printing by its Bandai print ID
(`OP01-120_p2`) with:

- `inventory_price`: the lowest price it is listed for right now ("Low"),
- `market_price`: what it has recently sold for.

Cardmarket (euros, standard art only): read from Limitless TCG's card lists
(onepiece.limitlesstcg.com/cards/<set>?display=list), one page per set, which
show a Cardmarket price for every card ("Price"). Limitless numbers alternate
arts differently from Bandai and has no prices for reprints, so only the
standard art (`OP01-120`) is taken; the apps fall back to TCGplayer for the
others. See `limitless_standard_prices`.

Neither source has a price history, so this script keeps one per marketplace:
each run adds that day's price to tools/data/price_history.json and
price_history_cardmarket.json (keeping 7 days) and the 7-day average is the
mean of those days. Run daily (the play-rate workflow does), the average
covers a full week after 7 runs. Prices not updated in the last 7 days are
left out rather than shown as current. If a source is down, its history keeps
the earlier days and the other still updates.

Writes OnePieceTCG/OnePieceTCG/Prices/prices.json (TCGplayer at the top
level, Cardmarket under "cardmarket"), which the iOS app bundles
and downloads daily, and the website serves (web/scripts/sync-data.mjs).
Read by web/src/lib/prices.ts and OnePieceTCG/OnePieceTCG/Catalog/Prices.swift.

Stdlib only. Usage:
    python3 tools/fetch_prices.py [--out PATH] [--history PATH] [--cardmarket-history PATH] [--today YYYY-MM-DD]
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
    Promo packs are left out: promo cards (`P-001`) keep TCGplayer prices.

    >>> limitless_set_slugs('<a href="/cards/op01-romance-dawn"><a href="/cards/advanced"><a href="/cards/promos"><a href="/cards/op01-romance-dawn">')
    ['op01-romance-dawn']
    """
    slugs = set(re.findall(r'href="/cards/([a-z]+\d+[a-z0-9-]*)"', index_html, re.I))
    return sorted(s for s in slugs if re.match(r"(op|st|eb|prb)\d+-", s, re.I))


ROW = re.compile(r'<tr data-hover="[^"]*/([A-Z0-9]+-\d+)(_[a-z]\d+)?_EN\.\w+">(.*?)</tr>', re.S)
EUR = re.compile(r'card-price eur" href="([^"]*)"[^>]*>\s*([^<]*?)\s*</a>')


def limitless_rows(slug: str, page: str) -> list[tuple[str, float, bool]]:
    """(card ID, euro price, own set?) for each standard-art row of a set
    page. Rows of alternate arts (`_p1` images) and Cardmarket links to a
    later version (`-V2`) are skipped. "Own set": the page is the card's set
    (OP01 on op01-…), not a product that reprints it.

    >>> row = '<tr data-hover="x/OP01/OP01-120_EN.webp"><td><a class="card-price eur" href="https://cm/Shanks-OP01-120-V1?u=1" target="_blank">1,204.86€</a></td></tr>'
    >>> alt = '<tr data-hover="x/OP01/OP01-120_p4_EN.webp"><td><a class="card-price eur" href="https://cm/Shanks-OP01-120-V2?u=1">18.09€</a></td></tr>'
    >>> limitless_rows("op01-romance-dawn", row + alt), limitless_rows("prb01-the-best", row)
    ([('OP01-120', 1204.86, True)], [('OP01-120', 1204.86, False)])
    """
    out = []
    for card_id, alt, body in ROW.findall(page):
        m = EUR.search(body)
        if alt or not m or re.search(r"-V([2-9]|\d\d)\?", m.group(1)):
            continue
        euros = price(re.sub(r"[^\d.]", "", m.group(2)))
        if euros is not None:
            out.append((card_id, euros, slug.lower().startswith(card_id.split("-")[0].lower() + "-")))
    return out


def limitless_standard_prices(pages: dict[str, str]) -> dict[str, float]:
    """Card ID → Cardmarket price of its standard art. Taken from the card's
    own set page; a card whose set has no page (EB04 cards are listed under
    OP14/OP15) is taken when exactly one page lists it.

    >>> limitless_standard_prices({"op01-x": '<tr data-hover="a/OP01-001_EN.png"><a class="card-price eur" href="u">2.00€</a></tr>',
    ...     "prb01-x": '<tr data-hover="a/OP01-001_EN.png"><a class="card-price eur" href="u">9.00€</a></tr>',
    ...     "op14-x": '<tr data-hover="a/EB04-001_EN.png"><a class="card-price eur" href="u">3.50€</a></tr>'})
    {'OP01-001': 2.0, 'EB04-001': 3.5}
    """
    own: dict[str, float] = {}
    other: dict[str, list[float]] = {}
    for slug, page in pages.items():
        for card_id, euros, is_own in limitless_rows(slug, page):
            if is_own:
                own[card_id] = euros
            else:
                other.setdefault(card_id, []).append(euros)
    own_sets = {s.split("-")[0].lower() for s in pages}
    for card_id, found in other.items():
        if card_id not in own and len(found) == 1 and card_id.split("-")[0].lower() not in own_sets:
            own[card_id] = found[0]
    return own


def cardmarket_snapshot(today: str) -> dict[str, dict]:
    """Today's Cardmarket prices from every Limitless set page."""
    pages = {}
    for slug in limitless_set_slugs(fetch_text(LIMITLESS + "/cards")):
        pages[slug] = fetch_text(f"{LIMITLESS}/cards/{slug}?display=list")
        time.sleep(1)  # be gentle with Limitless
    return {cid: {"date": today, "low": None, "market": eur} for cid, eur in limitless_standard_prices(pages).items()}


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
    """Print ID → {low, avg7}: the latest low and the mean market price. With
    `current="price"` (Cardmarket, which has one price per day): {price, avg7},
    the latest price and the mean.

    >>> summarize({"A": [["2026-11-29", 2.0, 2.0], ["2026-11-30", 3.0, 5.0]], "B": [["2026-11-30", 1.5, None]]})
    {'A': {'low': 3.0, 'avg7': 3.5}, 'B': {'low': 1.5}}
    >>> summarize({"A": [["2026-11-29", None, 2.0], ["2026-11-30", None, 5.0]]}, current="price")
    {'A': {'price': 5.0, 'avg7': 3.5}}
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
        if markets:
            row["avg7"] = round(sum(markets) / len(markets), 2)
        if row:
            out[pid] = row
    return out


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--out", default=os.path.join(ROOT, "OnePieceTCG", "OnePieceTCG", "Prices", "prices.json"))
    ap.add_argument("--history", default=os.path.join(ROOT, "tools", "data", "price_history.json"))
    ap.add_argument("--cardmarket-history", default=os.path.join(ROOT, "tools", "data", "price_history_cardmarket.json"))
    ap.add_argument("--today", default=dt.datetime.now(dt.timezone.utc).date().isoformat())
    args = ap.parse_args()

    # Each source updates on its own: when one is down its history keeps the
    # earlier days (and drops days older than the window).
    snaps: dict[str, dict] = {"tcgplayer": {}, "cardmarket": {}}
    try:
        api_cards: list[dict] = []
        for name in OPTCG_API_LISTS:
            api_cards += fetch_json(OPTCG_API + name + "/")
        snaps["tcgplayer"] = snapshot(api_cards)
    except Exception as exc:
        print(f"  warning: no TCGplayer prices from the OPTCG API: {exc}", file=sys.stderr)
    try:
        snaps["cardmarket"] = cardmarket_snapshot(args.today)
    except Exception as exc:
        print(f"  warning: no Cardmarket prices from Limitless: {exc}", file=sys.stderr)
    if not snaps["tcgplayer"] and not snaps["cardmarket"]:
        print("no prices from any source; keeping the current files", file=sys.stderr)
        return 1
    print(f"{len(snaps['tcgplayer'])} TCGplayer, {len(snaps['cardmarket'])} Cardmarket prices", file=sys.stderr)

    tcg_history = merge_history(load_history(args.history), snaps["tcgplayer"], args.today)
    cm_history = merge_history(load_history(args.cardmarket_history), snaps["cardmarket"], args.today)
    save_json(args.history, tcg_history)
    save_json(args.cardmarket_history, cm_history)
    prices = summarize(tcg_history)
    cardmarket = summarize(cm_history, current="price")
    save_json(args.out, {
        "source": "TCGplayer", "currency": "USD", "updated": args.today, "windowDays": WINDOW_DAYS,
        "prices": prices,
        "cardmarket": {"source": "Cardmarket", "currency": "EUR", "prices": cardmarket},
    })
    print(f"wrote {len(prices)} TCGplayer + {len(cardmarket)} Cardmarket prices -> {args.out}", file=sys.stderr)
    return 0


if __name__ == "__main__":
    sys.exit(main())
