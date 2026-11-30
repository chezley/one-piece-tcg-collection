#!/usr/bin/env python3
"""Compute per-leader card play rates and matchups for the current set.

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

Only the current set counts. Limitless has no set field, but organisers tag
event names with it ("[OP18] ChinoizeCup", "Dressrosa Tournament-OP17.5").
The current set is the newest OPxx tag seen on at least two events; its window
starts on the day of the first event carrying that tag. Events after that day
explicitly tagged with an older OP set are dropped. `--set`/`--since` override
the detection.

Matchups come from each event's pairings: every game's winner, with both
players' Leaders taken from the standings. Mirror matches, byes and ties are
skipped. Limitless doesn't record who went first, so the per-matchup
first/second fields are only written when a source provides them (none of the
current ones do); the apps show them as unknown otherwise.

Decklists posted on X (Twitter), collected by tools/fetch_x_decklists.py into
tools/data/x_posts.json, are merged in as a third source "x" when that file
exists.

Output (default OnePieceTCG/OnePieceTCG/PlayRates/playrates.json):
{
  "generatedAt": "...", "set": "OP18", "windowDays": 14, "from": "...", "to": "...",
  "sources": {"tournament": {"events": n, "decks": n, "leaderOnlyEvents": n, "entries": n},
              "optcgsim": {...}, "x": {...}},
  "leaders": {
    "OP18-060": {
      "decks": 120, "tournamentDecks": 40, "simDecks": 80,      # full decklists
      "entries": 410, "tournamentEntries": 52, "simEntries": 358,  # + leader-only events
      "wins": 900, "losses": 700, "ties": 10,
      "cards": {"OP18-084": {"rate": 0.98, "avgCopies": 3.9,
                             "tournamentRate": 1.0, "simRate": 0.97}}
    }
  },
  "matchups": {                       # leader -> opponent -> games it played
    "OP18-060": {"OP17-039": {"games": 40, "wins": 23}}   # (+ firstGames/firstWins/
  }                                                       #    secondGames/secondWins when known)
}

Stdlib only. Usage:
    python3 tools/fetch_playrates.py [--set OP18] [--since 2026-11-16] [--min-players 8]
                                     [--cache DIR] [--x-posts FILE] [--out FILE]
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


LEADER_ID = re.compile(r"^(?:OP|ST|EB|PRB)\d{2}-\d{3}$|^P-\d{3}$")


def leader_of(player: dict) -> str | None:
    """The player's Leader card ID, from the full list or the leader-only `deck` field."""
    leader = card_id((player.get("decklist") or {}).get("leader") or {})
    if not leader:
        leader = ((player.get("deck") or {}).get("id") or "").upper() or None
    return leader if leader and LEADER_ID.match(leader) else None


SET_TAG = re.compile(r"\bOP-?(\d{2})(?:\.5)?\b", re.I)
# Leaders under this share of all appearances get no matchup rows (keeps the
# file small). Must not exceed the apps' cutoff for the matchup chart:
# MIN_PLAY_SHARE in web/src/lib/matchups.ts / Matchups.minPlayShare in Swift.
MATCHUP_MIN_SHARE = 0.01
CACHE_SAFE_AGE = dt.timedelta(days=3)  # events older than this are final, so their API responses can be cached


def parse_date(s: str) -> dt.datetime:
    return dt.datetime.fromisoformat(s.replace("Z", "+00:00"))


def set_tags(name: str) -> set[int]:
    return {int(n) for n in SET_TAG.findall(name or "")}


def detect_current_set(events: list[dict]) -> tuple[str, dt.date] | None:
    """Newest OPxx tagged on >= 2 events, and the day of its first tagged event."""
    seen = defaultdict(list)
    for t in events:
        for n in set_tags(t["name"]):
            seen[n].append(parse_date(t["date"]))
    for n in sorted(seen, reverse=True):
        if len(seen[n]) >= 2:
            return f"OP{n:02d}", min(seen[n]).date()
    return None


def in_current_set(t: dict, current: int) -> bool:
    """False for events explicitly tagged with only older OP sets."""
    tags = set_tags(t["name"])
    return not tags or max(tags) >= current


def load_x_posts(path: str | None, since: dt.date) -> list[dict]:
    if not path or not os.path.exists(path):
        return []
    with open(path, encoding="utf-8") as f:
        posts = json.load(f).get("posts", [])
    return [p for p in posts if p.get("leader") and parse_date(p["date"]).date() >= since]


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--set", default=None, help="current set code (e.g. OP18); detected from event names by default")
    ap.add_argument("--since", default=None, help="first day (YYYY-MM-DD) of the current set; detected by default")
    ap.add_argument("--lookback-days", type=int, default=150, help="how far back to look for the current set's start")
    ap.add_argument("--min-players", type=int, default=8)
    ap.add_argument("--max-events", type=int, default=400, help="safety cap on events fetched")
    ap.add_argument("--cache", default=None, help="cache API responses of finished events here")
    ap.add_argument("--x-posts", default=os.path.join(os.path.dirname(__file__), "data", "x_posts.json"))
    ap.add_argument("--out", default=os.path.join(os.path.dirname(__file__), "..", "OnePieceTCG", "OnePieceTCG", "PlayRates", "playrates.json"))
    args = ap.parse_args()

    now = dt.datetime.now(dt.timezone.utc)
    lookback = now - dt.timedelta(days=args.lookback_days)

    # 1. Tournament list (newest first), paged back far enough to find the set's start.
    listed = []
    page = 1
    while True:
        batch = get_json(f"/tournaments?game=OP&limit=100&page={page}", None, cacheable=False)
        if not batch:
            break
        listed.extend(batch)
        if parse_date(batch[-1]["date"]) < lookback:
            break
        if args.since and parse_date(batch[-1]["date"]).date() < dt.date.fromisoformat(args.since):
            break
        page += 1

    detected = detect_current_set([t for t in listed if parse_date(t["date"]) >= lookback])
    set_code = (args.set or (detected[0] if detected else "")).upper()
    if args.since:
        since = dt.date.fromisoformat(args.since)
    elif detected and detected[0] == set_code:
        since = detected[1]
    else:
        print("Couldn't detect when the current set started; pass --set and --since", file=sys.stderr)
        return 1
    current = int(set_code[2:]) if re.fullmatch(r"OP\d{2}", set_code) else 0

    events = [
        t for t in listed
        if parse_date(t["date"]).date() >= since
        and t.get("players", 0) >= args.min_players
        and t.get("format") not in EXCLUDED_FORMATS
        and in_current_set(t, current)
    ][: args.max_events]
    print(f"current set {set_code} since {since}: {len(events)} events with >= {args.min_players} players", file=sys.stderr)

    # 2. Per event: details (platform, decklists flag), standings and pairings.
    per_leader = defaultdict(lambda: {"tournament": [], "optcgsim": [], "x": []})
    meta = defaultdict(lambda: {"tournament": 0, "optcgsim": 0, "x": 0, "wins": 0, "losses": 0, "ties": 0})
    h2h = defaultdict(lambda: defaultdict(lambda: {"games": 0, "wins": 0}))
    source_stats = {s: {"events": 0, "decks": 0, "leaderOnlyEvents": 0, "entries": 0} for s in ("tournament", "optcgsim", "x")}
    for i, t in enumerate(events, 1):
        cache = args.cache if now - parse_date(t["date"]) > CACHE_SAFE_AGE else None
        details = get_json(f"/tournaments/{t['id']}/details", cache)
        if not details.get("decklists") or details.get("multideck"):
            continue
        source = "optcgsim" if (details.get("platform") or "").upper() == "SIM" else "tournament"
        standings = get_json(f"/tournaments/{t['id']}/standings", cache)
        decks = entries = 0
        leader_by_player = {}
        for player in standings:
            leader = leader_of(player)
            if not leader:
                continue
            leader_by_player[player.get("player")] = leader
            # Every appearance counts for the Leader's popularity and record...
            entries += 1
            m = meta[leader]
            m[source] += 1
            record = player.get("record") or {}
            for key in ("wins", "losses", "ties"):
                m[key] += int(record.get(key) or 0)
            # ...but only full decklists count for card play rates.
            counts = deck_counts(player.get("decklist") or {})
            if not counts:
                continue
            per_leader[leader][source].append(counts)
            decks += 1
        if decks:
            source_stats[source]["events"] += 1
            source_stats[source]["decks"] += decks
        elif entries:
            source_stats[source]["leaderOnlyEvents"] += 1
        source_stats[source]["entries"] += entries

        # Head-to-head: every game of every pairing between two known Leaders.
        games = 0
        if entries:
            for pairing in get_json(f"/tournaments/{t['id']}/pairings", cache) or []:
                a, b = pairing.get("player1"), pairing.get("player2")
                la, lb = leader_by_player.get(a), leader_by_player.get(b)
                if not la or not lb or la == lb:
                    continue
                winners = [g.get("winner") for g in (pairing.get("games") or {}).values()] or [pairing.get("winner")]
                for w in winners:
                    if w not in (a, b):
                        continue  # tie / unreported
                    win, lose = (la, lb) if w == a else (lb, la)
                    h2h[win][lose]["games"] += 1
                    h2h[win][lose]["wins"] += 1
                    h2h[lose][win]["games"] += 1
                    games += 1
        kind = f"{decks:4d} decks" if decks else f"{entries:4d} leaders (no lists)"
        print(f"  [{i}/{len(events)}] {source:<10} {kind} {games:4d} games  {t['name']}", file=sys.stderr)

    # 2b. Decklists posted on X.
    for post in load_x_posts(args.x_posts, since):
        leader = post["leader"]
        meta[leader]["x"] += 1
        record = post.get("record") or {}
        for key in ("wins", "losses", "ties"):
            meta[leader][key] += int(record.get(key) or 0)
        source_stats["x"]["entries"] += 1
        if post.get("cards"):
            per_leader[leader]["x"].append({k: int(v) for k, v in post["cards"].items()})
            source_stats["x"]["decks"] += 1
    source_stats["x"]["events"] = source_stats["x"]["decks"]

    # 3. Aggregate.
    leaders = {}
    for leader in meta:
        by_source = per_leader[leader]
        all_decks = by_source["tournament"] + by_source["optcgsim"] + by_source["x"]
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
            if by_source["x"]:
                cards[cid]["xRate"] = rate(by_source["x"])
        m = meta[leader]
        leaders[leader] = {
            "decks": len(all_decks),
            "tournamentDecks": len(by_source["tournament"]),
            "simDecks": len(by_source["optcgsim"]),
            "xDecks": len(by_source["x"]),
            "entries": m["tournament"] + m["optcgsim"] + m["x"],
            "tournamentEntries": m["tournament"],
            "simEntries": m["optcgsim"],
            "xEntries": m["x"],
            "wins": m["wins"],
            "losses": m["losses"],
            "ties": m["ties"],
            "cards": cards,
        }

    total_entries = sum(v["entries"] for v in leaders.values()) or 1
    kept = {l for l, v in leaders.items() if v["entries"] / total_entries >= MATCHUP_MIN_SHARE}
    matchups = {
        l: {o: dict(r) for o, r in sorted(h2h[l].items()) if o in kept}
        for l in sorted(kept) if h2h.get(l)
    }

    out = {
        "generatedAt": now.replace(microsecond=0).isoformat().replace("+00:00", "Z"),
        "set": set_code,
        "windowDays": (now.date() - since).days + 1,
        "from": since.isoformat(),
        "to": now.date().isoformat(),
        "sources": source_stats,
        "leaders": dict(sorted(leaders.items(), key=lambda kv: (-kv[1]["entries"], -kv[1]["decks"], kv[0]))),
        "matchups": matchups,
    }
    os.makedirs(os.path.dirname(os.path.abspath(args.out)), exist_ok=True)
    with open(args.out, "w", encoding="utf-8") as f:
        json.dump(out, f, separators=(",", ":"))
        f.write("\n")
    print(f"wrote {set_code}: {len(leaders)} leaders, {len(matchups)} with matchups -> {args.out}; sources: {source_stats}", file=sys.stderr)
    return 0


def deck_counts(deck: dict) -> dict[str, int]:
    counts = defaultdict(int)
    for section in ("character", "event", "stage"):
        for entry in deck.get(section) or []:
            cid = card_id(entry)
            if cid:
                counts[cid] += int(entry.get("count", 0))
    return dict(counts)


if __name__ == "__main__":
    sys.exit(main())
