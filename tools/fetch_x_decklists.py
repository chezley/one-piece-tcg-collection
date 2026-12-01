#!/usr/bin/env python3
"""Collect One Piece TCG decklists and results that players post on X (Twitter).

Uses the official X API v2 recent-search endpoint
(https://api.x.com/2/tweets/search/recent), which covers the last 7 days and
needs a paid API plan's app bearer token in the X_BEARER_TOKEN environment
variable. Without the token the script does nothing and exits 0, so the daily
pipeline still runs.

Recent search only reaches 7 days back, so the script runs daily and keeps
what it found in tools/data/x_posts.json (posts older than --keep-days are
dropped). tools/fetch_playrates.py merges the posts from the current set into
playrates.json as the source "x".

What counts as a decklist: a post whose text lists cards with counts, the way
OPTCGSim and most deck builders export them ("1xOP18-001", "4x OP18-005",
"OP18-005 x4"). The Leader is the listed card that is a Leader in the bundled
catalog. Only lists with exactly 50 main-deck cards are used for card play
rates; a post that names a Leader card and a record ("went 5-1") still counts
towards that Leader's appearances and win/loss record. Decklists posted only as
images can't be read and are skipped.

Stdlib only. Usage:
    X_BEARER_TOKEN=... python3 tools/fetch_x_decklists.py [--max-pages 3] [--out FILE]
    python3 -m doctest tools/fetch_x_decklists.py   # parser self-tests
"""
from __future__ import annotations

import argparse
import datetime as dt
import glob
import json
import os
import re
import sys
import urllib.parse
import urllib.request

API = "https://api.x.com/2/tweets/search/recent"
UA = "OnePieceTCG-playrate-builder/1.0"
ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..")
QUERY = (
    '(#OPTCG OR #OnePieceTCG OR #OnePieceCardGame OR OPTCG OR "one piece tcg") '
    '(decklist OR "deck list" OR "4x" OR "x4" OR "1xOP" OR "4xOP" OR went OR "top 8" OR "top 4") '
    "-is:retweet"
)

CARD = r"(?:OP|ST|EB|PRB)\d{2}-\d{3}|P-\d{3}"
# "4xOP18-005" / "4x OP18-005" or "OP18-005 x4", scanned left to right.
CARD_COUNT = re.compile(rf"\b([1-4])\s*[xX×]\s*({CARD})\b|\b({CARD})\s*[xX×]\s*([1-4])\b", re.I)
RECORD = re.compile(r"(?<![\w-])(\d{1,2})\s*-\s*(\d{1,2})(?:\s*-\s*(\d{1,2}))?(?![\w-])")
RESULT_WORDS = re.compile(r"\b(went|go|finish(?:ed)?|record|swiss|top\s*\d+|placed?|undefeated|x-?\d)\b", re.I)


def parse_cards(text: str) -> dict[str, int]:
    """Card ID -> copies listed in a post.

    >>> parse_cards("1xOP18-001\\n4xOP18-005 4x OP17-010, ST30-004 x2")
    {'OP18-001': 1, 'OP18-005': 4, 'OP17-010': 4, 'ST30-004': 2}
    >>> parse_cards("pulled an OP18-005 today!")
    {}
    """
    cards: dict[str, int] = {}
    for m in CARD_COUNT.finditer(text):
        count, cid = (m[1], m[2]) if m[1] else (m[4], m[3])
        cards[cid.upper()] = cards.get(cid.upper(), 0) + int(count)
    return cards


def parse_record(text: str) -> dict[str, int] | None:
    """A wins-losses(-ties) record, only when the post talks about results.

    >>> parse_record("Went 5-1 with Enel at locals")
    {'wins': 5, 'losses': 1, 'ties': 0}
    >>> parse_record("Top 8 finish, 4-2-1 in swiss")
    {'wins': 4, 'losses': 2, 'ties': 1}
    >>> parse_record("Deck: 4xOP18-005") is None
    True
    >>> parse_record("the score was 3-2") is None
    True
    """
    if not RESULT_WORDS.search(text):
        return None
    for w, l, t in RECORD.findall(text):
        wins, losses, ties = int(w), int(l), int(t or 0)
        if 0 < wins + losses + ties <= 15:
            return {"wins": wins, "losses": losses, "ties": ties}
    return None


def parse_post(text: str, leader_ids: set[str]) -> dict | None:
    """Leader, 50-card list and record from a post; None if it names no Leader.

    >>> leaders = {"OP18-001"}
    >>> deck = "1xOP18-001 " + " ".join(f"4xOP18-{n:03d}" for n in range(10, 22)) + " 2xOP18-030"
    >>> p = parse_post("Went 4-1! " + deck, leaders)
    >>> p["leader"], sum(p["cards"].values()), p["record"]
    ('OP18-001', 50, {'wins': 4, 'losses': 1, 'ties': 0})
    >>> parse_post("Top 4 with 1xOP18-001, went 3-1", leaders)
    {'leader': 'OP18-001', 'cards': None, 'record': {'wins': 3, 'losses': 1, 'ties': 0}}
    >>> parse_post("1xOP18-001 and nothing else", leaders) is None
    True
    """
    cards = parse_cards(text)
    leaders = [c for c in cards if c in leader_ids]
    if len(leaders) != 1:
        return None
    leader = leaders[0]
    main = {c: n for c, n in cards.items() if c != leader}
    record = parse_record(text)
    full = sum(main.values()) == 50
    if not full and not record:
        return None
    return {"leader": leader, "cards": main if full else None, "record": record}


def leader_ids() -> set[str]:
    ids = set()
    for path in glob.glob(os.path.join(ROOT, "OnePieceTCG", "OnePieceTCG", "CatalogData", "*.json")):
        with open(path, encoding="utf-8") as f:
            for card in json.load(f).get("cards", []):
                if card.get("category") == "Leader":
                    ids.add(card["id"])
    return ids


def search(token: str, since_id: str | None, max_pages: int) -> list[dict]:
    tweets, next_token = [], None
    for _ in range(max_pages):
        params = {"query": QUERY, "max_results": "100", "tweet.fields": "created_at"}
        if since_id:
            params["since_id"] = since_id
        if next_token:
            params["next_token"] = next_token
        req = urllib.request.Request(
            f"{API}?{urllib.parse.urlencode(params)}",
            headers={"Authorization": f"Bearer {token}", "User-Agent": UA},
        )
        with urllib.request.urlopen(req, timeout=60) as resp:
            body = json.load(resp)
        tweets.extend(body.get("data") or [])
        next_token = (body.get("meta") or {}).get("next_token")
        if not next_token:
            break
    return tweets


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--max-pages", type=int, default=3, help="100 posts per page; mind the API plan's monthly read cap")
    ap.add_argument("--keep-days", type=int, default=150)
    ap.add_argument("--out", default=os.path.join(ROOT, "tools", "data", "x_posts.json"))
    args = ap.parse_args()

    token = os.environ.get("X_BEARER_TOKEN", "").strip()
    if not token:
        print("X_BEARER_TOKEN not set; skipping X decklists", file=sys.stderr)
        return 0

    state = {"sinceId": None, "posts": []}
    if os.path.exists(args.out):
        with open(args.out, encoding="utf-8") as f:
            state = json.load(f)
    known = {p["id"] for p in state["posts"]}
    leaders = leader_ids()

    tweets = search(token, state.get("sinceId"), args.max_pages)
    added = 0
    for tw in tweets:
        if tw["id"] in known:
            continue
        parsed = parse_post(tw.get("text", ""), leaders)
        if parsed:
            state["posts"].append({"id": tw["id"], "date": tw["created_at"], **parsed})
            known.add(tw["id"])
            added += 1
    if tweets:
        state["sinceId"] = max(tweets, key=lambda t: int(t["id"]))["id"]

    cutoff = dt.datetime.now(dt.timezone.utc) - dt.timedelta(days=args.keep_days)
    state["posts"] = sorted(
        (p for p in state["posts"] if dt.datetime.fromisoformat(p["date"].replace("Z", "+00:00")) >= cutoff),
        key=lambda p: p["date"],
    )
    os.makedirs(os.path.dirname(os.path.abspath(args.out)), exist_ok=True)
    with open(args.out, "w", encoding="utf-8") as f:
        json.dump(state, f, indent=1)
        f.write("\n")
    print(f"{len(tweets)} posts searched, {added} decklists/results added, {len(state['posts'])} kept", file=sys.stderr)
    return 0


if __name__ == "__main__":
    sys.exit(main())
