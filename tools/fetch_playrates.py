#!/usr/bin/env python3
"""Compute per-leader card play rates from tournament decklists.

Source: the public Limitless TCG API (https://play.limitlesstcg.com/api, no key,
rate limit 50 requests / 5 minutes). Every One Piece tournament on Limitless
records the platform it was played on; events with platform "SIM" were played
on OPTCGSim, everything else counts as regular (paper / other) tournament data.
OPTCGSim itself publishes no match or deck statistics, so SIM-hosted Limitless
events are the public OPTCGSim decklist data.

For every leader, a card's play rate is the share of that leader's decklists
that run at least one copy of the card. We also keep the average number of
copies in the lists that run it, and the rate split per source.

Some events publish only each player's Leader and record, not the list (most
ChinoizeCups do this). Those count towards a Leader's appearances ("entries")
and win/loss record, which order the Leader picker, but never towards card
play rates: "decks" / "cards" come from full decklists only.

Output (default OnePieceTCG/OnePieceTCG/PlayRates/playrates.json):
{
  "generatedAt": "...", "windowDays": 90, "from": "...", "to": "...",
  "sources": {"tournament": {"events": n, "decks": n, "leaderOnlyEvents": n, "entries": n},
              "optcgsim": {...}},
  "leaders": {
    "OP18-060": {
      "decks": 120, "tournamentDecks": 40, "simDecks": 80,      # full decklists
      "entries": 410, "tournamentEntries": 52, "simEntries": 358,  # + leader-only events
      "wins": 900, "losses": 700, "ties": 10,
      "cards": {"OP18-084": {"rate": 0.98, "avgCopies": 3.9,
                             "tournamentRate": 1.0, "simRate": 0.97}}
    }
  }
}

Stdlib only. Usage:
    python3 tools/fetch_playrates.py [--days 90] [--min-players 8] [--cache DIR] [--out FILE]
"""
from __future__ import annotations

import argparse
import datetime as dt
import json
import os
import sys
import time
import urllib.request
from collections import defaultdict

API = "https://play.limitlesstcg.com/api"
UA = "OnePieceTCG-playrate-builder/1.0"
REQUEST_SPACING = 6.5  # seconds: stays under 50 requests / 5 minutes
EXCLUDED_FORMATS = {"EXTRA", "CUSTOM"}  # non-standard deck rules

_last_request = 0.0


def get_json(path: str, cache_dir: str | None, cacheable: bool = True):
    global _last_request
    cache_path = None
    if cache_dir and cacheable:
        cache_path = os.path.join(cache_dir, path.strip("/").replace("/", "_").replace("?", "_").replace("&", "_") + ".json")
        if os.path.exists(cache_path):
            with open(cache_path, encoding="utf-8") as f:
                return json.load(f)
    wait = REQUEST_SPACING - (time.time() - _last_request)
    if wait > 0:
        time.sleep(wait)
    req = urllib.request.Request(API + path, headers={"User-Agent": UA, "Accept": "application/json"})
    for attempt in range(5):
        _last_request = time.time()
        try:
            with urllib.request.urlopen(req, timeout=60) as resp:
                data = json.load(resp)
            break
        except urllib.error.HTTPError as exc:
            if exc.code == 429 and attempt < 4:
                print("  rate limited; sleeping 60s", file=sys.stderr)
                time.sleep(60)
                continue
            raise
        except Exception as exc:
            if attempt == 4:
                raise
            print(f"  retry {path}: {exc}", file=sys.stderr)
            time.sleep(5 * (attempt + 1))
    if cache_path:
        os.makedirs(cache_dir, exist_ok=True)
        with open(cache_path, "w", encoding="utf-8") as f:
            json.dump(data, f)
    return data


def card_id(entry: dict) -> str | None:
    s, n = entry.get("set"), entry.get("number")
    if not s or not n:
        return None
    s = s.upper()
    return f"P-{n}" if s in ("P", "PROMO") else f"{s}-{n}"


LEADER_ID = __import__("re").compile(r"^(?:OP|ST|EB|PRB)\d{2}-\d{3}$|^P-\d{3}$")


def leader_of(player: dict) -> str | None:
    """The player's Leader card ID, from the full list or the leader-only `deck` field."""
    leader = card_id((player.get("decklist") or {}).get("leader") or {})
    if not leader:
        leader = ((player.get("deck") or {}).get("id") or "").upper() or None
    return leader if leader and LEADER_ID.match(leader) else None


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--days", type=int, default=90, help="look-back window in days")
    ap.add_argument("--min-players", type=int, default=8)
    ap.add_argument("--max-events", type=int, default=400, help="safety cap on events fetched")
    ap.add_argument("--cache", default=None, help="cache API responses here (re-runs are free)")
    ap.add_argument("--out", default=os.path.join(os.path.dirname(__file__), "..", "OnePieceTCG", "OnePieceTCG", "PlayRates", "playrates.json"))
    args = ap.parse_args()

    now = dt.datetime.now(dt.timezone.utc)
    since = now - dt.timedelta(days=args.days)

    # 1. Tournament list (newest first), paged until we pass the window.
    events = []
    page = 1
    while True:
        batch = get_json(f"/tournaments?game=OP&limit=100&page={page}", None, cacheable=False)
        if not batch:
            break
        for t in batch:
            when = dt.datetime.fromisoformat(t["date"].replace("Z", "+00:00"))
            if when >= since and t.get("players", 0) >= args.min_players and t.get("format") not in EXCLUDED_FORMATS:
                events.append(t)
        oldest = dt.datetime.fromisoformat(batch[-1]["date"].replace("Z", "+00:00"))
        if oldest < since:
            break
        page += 1
    events = events[: args.max_events]
    print(f"{len(events)} events in the last {args.days} days with >= {args.min_players} players", file=sys.stderr)

    # 2. Per event: details (platform, decklists flag) and standings.
    per_leader = defaultdict(lambda: {"tournament": [], "optcgsim": []})
    meta = defaultdict(lambda: {"tournament": 0, "optcgsim": 0, "wins": 0, "losses": 0, "ties": 0})
    source_stats = {s: {"events": 0, "decks": 0, "leaderOnlyEvents": 0, "entries": 0} for s in ("tournament", "optcgsim")}
    for i, t in enumerate(events, 1):
        details = get_json(f"/tournaments/{t['id']}/details", args.cache)
        if not details.get("decklists") or details.get("multideck"):
            continue
        source = "optcgsim" if (details.get("platform") or "").upper() == "SIM" else "tournament"
        standings = get_json(f"/tournaments/{t['id']}/standings", args.cache)
        decks = entries = 0
        for player in standings:
            leader = leader_of(player)
            if not leader:
                continue
            # Every appearance counts for the Leader's popularity and record...
            entries += 1
            m = meta[leader]
            m[source] += 1
            record = player.get("record") or {}
            for key in ("wins", "losses", "ties"):
                m[key] += int(record.get(key) or 0)
            # ...but only full decklists count for card play rates.
            deck = player.get("decklist") or {}
            counts = defaultdict(int)
            for section in ("character", "event", "stage"):
                for entry in deck.get(section) or []:
                    cid = card_id(entry)
                    if cid:
                        counts[cid] += int(entry.get("count", 0))
            if not counts:
                continue
            per_leader[leader][source].append(dict(counts))
            decks += 1
        if decks:
            source_stats[source]["events"] += 1
            source_stats[source]["decks"] += decks
        elif entries:
            source_stats[source]["leaderOnlyEvents"] += 1
        source_stats[source]["entries"] += entries
        kind = f"{decks:4d} decks" if decks else f"{entries:4d} leaders (no lists)"
        print(f"  [{i}/{len(events)}] {source:<10} {kind}  {t['name']}", file=sys.stderr)

    # 3. Aggregate.
    leaders = {}
    for leader in meta:
        by_source = per_leader[leader]
        all_decks = by_source["tournament"] + by_source["optcgsim"]
        cards = {}
        for cid in sorted({c for d in all_decks for c in d}):
            def rate(decks):
                return round(sum(1 for d in decks if cid in d) / len(decks), 4) if decks else None
            running = [d[cid] for d in all_decks if cid in d]
            cards[cid] = {
                "rate": rate(all_decks),
                "avgCopies": round(sum(running) / len(running), 2),
                "tournamentRate": rate(by_source["tournament"]),
                "simRate": rate(by_source["optcgsim"]),
            }
        leaders[leader] = {
            "decks": len(all_decks),
            "tournamentDecks": len(by_source["tournament"]),
            "simDecks": len(by_source["optcgsim"]),
            "entries": meta[leader]["tournament"] + meta[leader]["optcgsim"],
            "tournamentEntries": meta[leader]["tournament"],
            "simEntries": meta[leader]["optcgsim"],
            "wins": meta[leader]["wins"],
            "losses": meta[leader]["losses"],
            "ties": meta[leader]["ties"],
            "cards": cards,
        }

    out = {
        "generatedAt": now.replace(microsecond=0).isoformat().replace("+00:00", "Z"),
        "windowDays": args.days,
        "from": since.date().isoformat(),
        "to": now.date().isoformat(),
        "sources": source_stats,
        "leaders": dict(sorted(leaders.items(), key=lambda kv: (-kv[1]["entries"], -kv[1]["decks"], kv[0]))),
    }
    os.makedirs(os.path.dirname(os.path.abspath(args.out)), exist_ok=True)
    with open(args.out, "w", encoding="utf-8") as f:
        json.dump(out, f, separators=(",", ":"))
        f.write("\n")
    print(f"wrote {len(leaders)} leaders -> {args.out}; sources: {source_stats}", file=sys.stderr)
    return 0


if __name__ == "__main__":
    sys.exit(main())
