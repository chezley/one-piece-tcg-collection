#!/usr/bin/env python3
"""Build the card price file: the lowest listing and the 7-day average price
of every printing (standard art, alternate arts and reprints).

Prices are TCGplayer's, in US dollars, read from the OPTCG API
(optcgapi.com), which lists every printing by its Bandai print ID
(`OP01-120_p2`) with:

- `inventory_price`: the lowest price it is listed for right now ("Low"),
- `market_price`: what it has recently sold for.

The API has no price history, so this script keeps one: each run adds that
day's market price to tools/data/price_history.json (keeping 7 days) and the
7-day average is the mean of those days. Run daily (the play-rate workflow
does), the average covers a full week after 7 runs. Prices the API hasn't
updated in the last 7 days are left out rather than shown as current.

Writes OnePieceTCG/OnePieceTCG/Prices/prices.json, which the iOS app bundles
and downloads daily, and the website serves (web/scripts/sync-data.mjs).
Read by web/src/lib/prices.ts and OnePieceTCG/OnePieceTCG/Catalog/Prices.swift.

Stdlib only. Usage:
    python3 tools/fetch_prices.py [--out PATH] [--history PATH] [--today YYYY-MM-DD]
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
UA = "Mozilla/5.0 (compatible; OnePieceTCG-price-builder/1.0)"
WINDOW_DAYS = 7
ROOT = os.path.join(os.path.dirname(__file__), "..")


def fetch_json(url: str):
    req = urllib.request.Request(url, headers={"User-Agent": UA})
    for attempt in range(4):
        try:
            with urllib.request.urlopen(req, timeout=120) as resp:
                return json.loads(resp.read().decode("utf-8"))
        except Exception as exc:  # network hiccup: back off and retry
            if attempt == 3:
                raise
            print(f"  retry {url}: {exc}", file=sys.stderr)
            time.sleep(2 ** attempt)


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


def summarize(history: dict[str, list]) -> dict[str, dict]:
    """Print ID → {low, avg7}: the latest low and the mean market price.

    >>> summarize({"A": [["2026-11-29", 2.0, 2.0], ["2026-11-30", 3.0, 5.0]], "B": [["2026-11-30", 1.5, None]]})
    {'A': {'low': 3.0, 'avg7': 3.5}, 'B': {'low': 1.5}}
    """
    out: dict[str, dict] = {}
    for pid, entries in sorted(history.items()):
        markets = [e[2] for e in entries if e[2] is not None]
        lows = [e[1] for e in entries if e[1] is not None]
        row = {}
        if lows:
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
    ap.add_argument("--today", default=dt.datetime.now(dt.timezone.utc).date().isoformat())
    args = ap.parse_args()

    api_cards: list[dict] = []
    for name in OPTCG_API_LISTS:
        api_cards += fetch_json(OPTCG_API + name + "/")
    snap = snapshot(api_cards)
    print(f"{len(snap)} printings priced by the OPTCG API", file=sys.stderr)

    history = {}
    if os.path.exists(args.history):
        with open(args.history, encoding="utf-8") as f:
            history = json.load(f)
    history = merge_history(history, snap, args.today)
    prices = summarize(history)

    os.makedirs(os.path.dirname(args.history), exist_ok=True)
    with open(args.history, "w", encoding="utf-8") as f:
        json.dump(history, f, separators=(",", ":"))
        f.write("\n")
    os.makedirs(os.path.dirname(args.out), exist_ok=True)
    with open(args.out, "w", encoding="utf-8") as f:
        json.dump({"source": "TCGplayer", "currency": "USD", "updated": args.today, "windowDays": WINDOW_DAYS,
                   "prices": prices}, f, separators=(",", ":"))
        f.write("\n")
    print(f"wrote {len(prices)} prices -> {args.out}", file=sys.stderr)
    return 0


if __name__ == "__main__":
    sys.exit(main())
