#!/usr/bin/env python3
"""Build the tournament results the apps' Tournaments tab shows.

Three sources, two from Limitless TCG and one from OPTCG.GG:

* **Official Bandai events** (World Finals, Championship Finals, Regionals,
  Treasure Cups and the ChinoizeCup season qualifiers) from
  https://onepiece.limitlesstcg.com, which publishes each event's top players
  with their full decklists. That site has no API, so its HTML is parsed.
* **ChinoizeCups** and other big online events from the public
  play.limitlesstcg.com API (the same one tools/fetch_playrates.py uses). Most
  ChinoizeCups publish only each player's Leader and record; when they publish
  lists, those are kept too.
* **Store-run Regionals and community events** (Victory Road's Alicante
  Regionals, X3 Invitational, ...) from https://www.optcg.gg, which publishes
  each event's top cut with full decklists. Its robots.txt allows every path.
  The event list and event pages are HTML; each decklist is read from
  /api/deck-lists/<id>, the JSON the decklist page itself loads. ChinoizeCups
  (Limitless has them) and Egman Events' own cups are left out, and so is any
  event Limitless already has.

Events are kept for --days (default 365). Responses of events older than
3 days never change, so --cache keeps them between runs and a scheduled run
needs only a handful of requests.

Output (default OnePieceTCG/OnePieceTCG/Tournaments/tournaments.json):
{
  "generatedAt": "...",
  "events": [                                  # newest first
    {"id": "lo-447", "name": "Treasure Cup Sofia", "date": "2026-07-26",
     "kind": "treasure",                       # worlds | championship | regional | treasure
                                               # | qualifier | chinoize | online | community
     "country": "BG", "format": "OP16", "players": 253,
     "url": "https://onepiece.limitlesstcg.com/tournaments/447",
     "standings": [
       {"place": 1, "player": "Gabi313", "leader": "OP16-022",
        "record": {"wins": 7, "losses": 0, "ties": 0},   # when published
        "cards": {"OP16-034": 4, ...}}                    # main deck, when published
     ]}
  ]
}

Shared parsing helpers are tested with doctests:
    python3 -m doctest tools/fetch_tournaments.py

Stdlib only. Usage:
    python3 tools/fetch_tournaments.py [--cache DIR] [--days 365] [--top 16] [--out FILE]
"""
from __future__ import annotations

import argparse
import datetime as dt
import hashlib
import html
import json
import os
import re
import sys
import time
import urllib.error
import urllib.parse
import urllib.request

OFFICIAL = "https://onepiece.limitlesstcg.com"
API = "https://play.limitlesstcg.com/api"
GG = "https://www.optcg.gg"
UA = "OnePieceTCG-tournament-builder/1.0"
SPACING = {"official": 1.5, "api": 6.5, "gg": 1.5}  # seconds between requests (API: 50 / 5 min)
CACHE_SAFE_AGE = dt.timedelta(days=3)
ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..")
CARD_ID = re.compile(r"^(?:(?:OP|ST|EB|PRB)\d{2}-\d{3}|P-\d{3})$")
# Online events other than ChinoizeCups with at least this many players.
ONLINE_MIN_PLAYERS = 128

_last = {"official": 0.0, "api": 0.0, "gg": 0.0}


def fetch(url: str, kind: str, cache_dir: str | None) -> str:
    cache_path = None
    if cache_dir:
        safe = re.sub(r"[^A-Za-z0-9]+", "_", url.split("://", 1)[1])
        cache_path = os.path.join(cache_dir, safe[:180])
        if os.path.exists(cache_path):
            with open(cache_path, encoding="utf-8") as f:
                return f.read()
    wait = SPACING[kind] - (time.time() - _last[kind])
    if wait > 0:
        time.sleep(wait)
    req = urllib.request.Request(url, headers={"User-Agent": UA})
    for attempt in range(5):
        _last[kind] = time.time()
        try:
            with urllib.request.urlopen(req, timeout=60) as resp:
                text = resp.read().decode("utf-8")
            break
        except urllib.error.HTTPError as exc:
            if exc.code == 429 and attempt < 4:
                print("  rate limited; sleeping 60s", file=sys.stderr)
                time.sleep(60)
                continue
            raise
        except Exception as exc:  # network hiccup
            if attempt == 4:
                raise
            print(f"  retry {url}: {exc}", file=sys.stderr)
            time.sleep(5 * (attempt + 1))
    if cache_path:
        os.makedirs(cache_dir, exist_ok=True)
        with open(cache_path, "w", encoding="utf-8") as f:
            f.write(text)
    return text


# MARK: classification

def event_kind(name: str, online: bool = False, community: bool = False) -> str:
    """The event's tier, from its name. `community`: an in-person or online
    event that isn't one of Bandai's tiers (an invitational, a store cup).

    >>> event_kind("World Finals 2026")
    'worlds'
    >>> event_kind("Championship Finals Las Vegas")
    'championship'
    >>> event_kind("EU Finals Utrecht", community=True)
    'championship'
    >>> event_kind("Regional São Paulo")
    'regional'
    >>> event_kind("Championship 26-27 Regionals Season 2 OPE One Piece Regional Championships - Bristol", community=True)
    'regional'
    >>> event_kind("Treasure Cup Sofia")
    'treasure'
    >>> event_kind("ChinoizeCup Season Qualifier #1")
    'qualifier'
    >>> event_kind("[OP18] ChinoizeCup #142 MONDAY", online=True)
    'chinoize'
    >>> event_kind("Big Online Open", online=True)
    'online'
    >>> event_kind("X3 Invitational", community=True)
    'community'
    """
    n = name.lower()
    if "chinoize" in n and "qualifier" in n:
        return "qualifier"
    if "chinoize" in n:
        return "chinoize"
    if "world" in n:
        return "worlds"
    if "regional" in n:
        return "regional"
    if "championship" in n or re.search(r"\bfinals\b", n):
        return "championship"
    if "treasure" in n:
        return "treasure"
    if community:
        return "community"
    return "online" if online else "regional"


def is_chinoize(name: str) -> bool:
    """
    >>> is_chinoize("[OP18] ChinoizeCup #142 MONDAY"), is_chinoize("Chinoize Cup #3"), is_chinoize("Locals")
    (True, True, False)
    """
    return "chinoize" in re.sub(r"\s+", "", name.lower())


# MARK: onepiece.limitlesstcg.com (HTML)

ROW = re.compile(r"<tr\s+data-date=\"(?P<date>[\d-]+)\"(?P<attrs>.*?)>(?P<body>.*?)</tr>", re.S)
ATTR = re.compile(r'data-(\w+)="([^"]*)"')


def parse_event_list(page: str) -> list[dict]:
    """Rows of the completed-tournaments table.

    >>> rows = parse_event_list('<tr data-date="2026-07-26" data-region="EU" data-country="BG" '
    ...   'data-name="Treasure Cup Sofia" data-format="OP16" data-players="253" data-winner="G">'
    ...   '<td><a href="/tournaments/447">Treasure Cup Sofia</a></td></tr>')
    >>> rows == [{'id': 447, 'date': '2026-07-26', 'name': 'Treasure Cup Sofia', 'country': 'BG',
    ...           'format': 'OP16', 'players': 253}]
    True
    """
    out = []
    for m in ROW.finditer(page):
        attrs = {k: html.unescape(v) for k, v in ATTR.findall(m["attrs"])}
        link = re.search(r'href="/tournaments/(\d+)"', m["body"])
        if not link:
            continue
        out.append({
            "id": int(link[1]),
            "date": m["date"],
            "name": attrs.get("name", "").strip(),
            "country": attrs.get("country") or None,
            "format": attrs.get("format") or None,
            "players": int(attrs["players"]) if attrs.get("players", "").isdigit() else None,
        })
    return out


RESULT_ROW = re.compile(r"<tr>\s*<td>(\d+)</td>(.*?)</tr>", re.S)


def parse_results(page: str) -> list[dict]:
    """Placings of one event: place, player, Leader card ID and decklist ID.

    >>> parse_results('<table class="tournament-results"><tr><td>1</td><td><a href="/players/1">'
    ...   '<span class="lotp-name">Gabi &amp; Co</span></a></td><td><a class="deck-link" href="/decks/102">'
    ...   '<div class="leader-icon" style="background-image: url(https://x/one-piece/OP16/OP16-022_EN.webp)"></div>'
    ...   '</a></td><td> <a href="/decks/list/6697"></a> </td></tr></table>')
    [{'place': 1, 'player': 'Gabi & Co', 'leader': 'OP16-022', 'list': 6697}]
    """
    i = page.find("tournament-results")
    if i < 0:
        return []
    table = page[i: page.find("</table>", i)]
    out = []
    for m in RESULT_ROW.finditer(table):
        body = m[2]
        player = re.search(r'href="/players/\d+">(.*?)</a>', body, re.S)
        name = re.sub(r"<[^>]+>", "", player[1]).strip() if player else re.sub(r"<[^>]+>", " ", body.split("</td>")[0]).strip()
        leader = re.search(r"/((?:OP|ST|EB|PRB)\d{2}-\d{3}|P-\d{3})_[A-Z]{2}\.\w+", body)
        lst = re.search(r'href="/decks/list/(\d+)"', body)
        out.append({
            "place": int(m[1]),
            "player": html.unescape(name),
            "leader": leader[1] if leader else None,
            "list": int(lst[1]) if lst else None,
        })
    return out


DECK_CARD = re.compile(r'class="decklist-card"\s+data-count="(\d+)"\s+data-id="([^"]+)"')


def parse_decklist(page: str, leader: str | None) -> dict[str, int]:
    """Main-deck card ID -> copies (the Leader left out).

    >>> parse_decklist('<div class="decklist-card" data-count="1" data-id="OP16-022">'
    ...   '<div class="decklist-card" data-count="4" data-id="OP16-034">'
    ...   '<div class="decklist-card" data-count="2" data-id="p-021">', "OP16-022")
    {'OP16-034': 4, 'P-021': 2}
    """
    cards: dict[str, int] = {}
    for count, cid in DECK_CARD.findall(page):
        cid = cid.upper()
        if cid == leader or not CARD_ID.match(cid):
            continue
        cards[cid] = cards.get(cid, 0) + int(count)
    return cards


def official_events(args, since: dt.date, now: dt.datetime) -> list[dict]:
    listing = fetch(f"{OFFICIAL}/tournaments?show=100&time=12months", "official", None)
    rows = [r for r in parse_event_list(listing) if dt.date.fromisoformat(r["date"]) >= since]
    events = []
    for i, r in enumerate(rows, 1):
        final = now.date() - dt.date.fromisoformat(r["date"]) > CACHE_SAFE_AGE
        cache = args.cache if final else None
        results = parse_results(fetch(f"{OFFICIAL}/tournaments/{r['id']}", "official", cache))[: args.top]
        standings = []
        for p in results:
            entry = {"place": p["place"], "player": p["player"], "leader": p["leader"]}
            if p["list"]:
                page = fetch(f"{OFFICIAL}/decks/list/{p['list']}", "official", args.cache)  # lists never change
                cards = parse_decklist(page, p["leader"])
                if cards:
                    entry["cards"] = cards
            if entry["leader"]:
                standings.append(entry)
        lists = sum(1 for s in standings if "cards" in s)
        print(f"  official [{i}/{len(rows)}] {lists:3d} lists  {r['name']}", file=sys.stderr)
        events.append({
            "id": f"lo-{r['id']}",
            "name": r["name"],
            "date": r["date"],
            "kind": event_kind(r["name"]),
            "country": r["country"],
            "format": r["format"],
            "players": r["players"],
            "url": f"{OFFICIAL}/tournaments/{r['id']}",
            "standings": standings,
        })
    return events


# MARK: play.limitlesstcg.com API

def api_card_id(entry: dict) -> str | None:
    """
    >>> api_card_id({"set": "op18", "number": "005"}), api_card_id({"set": "P", "number": "021"}), api_card_id({})
    ('OP18-005', 'P-021', None)
    """
    s, n = entry.get("set"), entry.get("number")
    if not s or not n:
        return None
    s = s.upper()
    return f"P-{n}" if s in ("P", "PROMO") else f"{s}-{n}"


def api_deck(player: dict) -> tuple[str | None, dict[str, int]]:
    """A standing's Leader and main deck from the API's `decklist` / `deck` fields.

    >>> api_deck({"deck": {"id": "OP09-042"}})
    ('OP09-042', {})
    >>> api_deck({"decklist": {"leader": {"set": "OP18", "number": "001", "count": 1},
    ...   "character": [{"set": "OP18", "number": "005", "count": 4}],
    ...   "event": [{"set": "ST30", "number": "004", "count": 2}]}})
    ('OP18-001', {'OP18-005': 4, 'ST30-004': 2})
    """
    decklist = player.get("decklist") or {}
    leader = api_card_id(decklist.get("leader") or {}) or ((player.get("deck") or {}).get("id") or "").upper() or None
    if leader and not CARD_ID.match(leader):
        leader = None
    cards: dict[str, int] = {}
    for section, entries in decklist.items():
        if section == "leader" or not isinstance(entries, list):
            continue
        for e in entries:
            cid = api_card_id(e)
            if cid and CARD_ID.match(cid) and cid != leader:
                cards[cid] = cards.get(cid, 0) + int(e.get("count") or 0)
    return leader, cards


def online_events(args, since: dt.date, now: dt.datetime) -> list[dict]:
    listed, page = [], 1
    while page <= 30:
        batch = json.loads(fetch(f"{API}/tournaments?game=OP&limit=100&page={page}", "api", None))
        if not batch:
            break
        listed.extend(batch)
        if dt.date.fromisoformat(batch[-1]["date"][:10]) < since:
            break
        page += 1
    picked = [
        t for t in listed
        if dt.date.fromisoformat(t["date"][:10]) >= since
        and t.get("format") not in ("EXTRA", "CUSTOM")
        and (t.get("players") or 0) >= 8
        and (is_chinoize(t["name"]) or (t.get("players") or 0) >= ONLINE_MIN_PLAYERS)
    ]
    events = []
    for i, t in enumerate(picked, 1):
        final = now - dt.datetime.fromisoformat(t["date"].replace("Z", "+00:00")) > CACHE_SAFE_AGE
        cache = args.cache if final else None
        standings = json.loads(fetch(f"{API}/tournaments/{t['id']}/standings", "api", cache))
        rows = []
        for p in sorted(standings, key=lambda p: p.get("placing") or 10**6)[: args.top]:
            leader, cards = api_deck(p)
            if not leader or not p.get("placing"):
                continue
            entry = {"place": p["placing"], "player": p.get("name") or p.get("player") or "?", "leader": leader}
            rec = p.get("record") or {}
            if rec:
                entry["record"] = {k: int(rec.get(k) or 0) for k in ("wins", "losses", "ties")}
            if cards:
                entry["cards"] = cards
            rows.append(entry)
        if not rows:
            continue
        name = re.sub(r"^\s*\[[^\]]*\]\s*", "", t["name"]).strip()  # drop the "[OP18]" tag
        tag = re.search(r"\b(OP-?\d{2}(?:\.5)?)\b", t["name"], re.I)
        print(f"  online [{i}/{len(picked)}] {sum(1 for r in rows if 'cards' in r):3d} lists  {t['name']}", file=sys.stderr)
        events.append({
            "id": f"lp-{t['id']}",
            "name": name,
            "date": t["date"][:10],
            "kind": event_kind(t["name"], online=True),
            "country": None,
            "format": tag[1].upper().replace("-", "") if tag else (t.get("format") or None),
            "players": t.get("players"),
            "url": f"https://play.limitlesstcg.com/tournament/{t['id']}/standings",
            "standings": rows,
        })
    return events


# MARK: www.optcg.gg

GG_INDEX_ROW = re.compile(
    r'href="/deck-lists/tournaments/(?P<slug>[^"]+)"><div[^>]*><h6[^>]*>(?P<name>.*?)</h6><h6[^>]*>(?P<date>.*?)</h6>', re.S)
GG_DECK = re.compile(r'href="/deck-lists/(?P<id>[0-9a-f-]{36})">.*?<h6[^>]*>(?P<title>.*?)</h6>', re.S)
GG_TITLE = re.compile(r"^(\d+)\w*\s+\[([A-Z0-9-]+)\][^<]*?<!-- --> - <!-- -->(.*)$", re.S)


def gg_date(text: str) -> str | None:
    """
    >>> gg_date("Nov 29 2026"), gg_date("Dec 01 2026"), gg_date("soon")
    ('2026-11-29', '2026-12-01', None)
    """
    try:
        return dt.datetime.strptime(text.strip(), "%b %d %Y").date().isoformat()
    except ValueError:
        return None


def parse_gg_index(page: str) -> list[dict]:
    """Events on the tournament list: URL slug, name and day.

    >>> parse_gg_index('<a style="x" href="/deck-lists/tournaments/Victory%20Road&#x27;s%20Alicante%20Regionals">'
    ...   '<div class="a"><h6 class="b">Victory Road&#x27;s Alicante Regionals</h6><h6 class="c">Nov 29 2026</h6></div></a>')
    [{'slug': "Victory%20Road's%20Alicante%20Regionals", 'name': "Victory Road's Alicante Regionals", 'date': '2026-11-29'}]
    """
    out, seen = [], set()
    for m in GG_INDEX_ROW.finditer(page):
        slug = html.unescape(m["slug"])
        date = gg_date(html.unescape(re.sub(r"<[^>]+>", "", m["date"])))
        if slug in seen or not date:
            continue
        seen.add(slug)
        out.append({"slug": slug, "name": html.unescape(re.sub(r"<[^>]+>", "", m["name"])).strip(), "date": date})
    return out


def parse_gg_event(page: str) -> list[dict]:
    """Placings of one event: decklist ID, place, Leader and player.

    >>> parse_gg_event('<a href="/deck-lists/f268cef5-324d-4821-83b5-7e03490bac27"><article><div>'
    ...   '<h6 class="t">1st [OP18-021] Franky<!-- --> - <!-- -->Ninja &amp; Co - EU</h6>'
    ...   '<h6>Alicante<!-- --> - <!-- -->Nov 29 2026</h6></div></article></a>')
    [{'id': 'f268cef5-324d-4821-83b5-7e03490bac27', 'place': 1, 'leader': 'OP18-021', 'player': 'Ninja & Co - EU'}]
    """
    out, seen = [], set()
    for m in GG_DECK.finditer(page):
        t = GG_TITLE.match(m["title"].strip())
        if not t or m["id"] in seen:
            continue
        seen.add(m["id"])
        leader = t[2].upper()
        out.append({"id": m["id"], "place": int(t[1]),
                    "leader": leader if CARD_ID.match(leader) else None,
                    "player": html.unescape(re.sub(r"<[^>]+>", "", t[3])).strip()})
    return out


def gg_deck(deck: dict) -> tuple[str | None, dict[str, int]]:
    """A decklist's Leader and main deck. The API lists every copy as its own entry.

    >>> gg_deck({"cards": [{"id": "OP18-021", "base_id": "OP18-021", "type": "LEADER"},
    ...   {"id": "OP18-034_p1", "base_id": "OP18-034", "type": "CHARACTER"},
    ...   {"id": "OP18-034", "base_id": "OP18-034", "type": "CHARACTER"},
    ...   {"id": "P-021", "base_id": "p-021", "type": "EVENT"}, {"id": "junk"}]})
    ('OP18-021', {'OP18-034': 2, 'P-021': 1})
    """
    leader, cards = None, {}
    for c in deck.get("cards") or []:
        cid = (c.get("base_id") or c.get("id") or "").upper()
        if not CARD_ID.match(cid):
            continue
        if (c.get("type") or "").upper() == "LEADER":
            leader = leader or cid
            continue
        cards[cid] = cards.get(cid, 0) + 1
    return leader, cards


GENERIC_WORDS = {
    "regional", "regionals", "championship", "championships", "finals", "final", "cup", "treasure",
    "events", "event", "games", "season", "the", "one", "piece", "card", "game", "tcg", "open",
    "january", "february", "march", "april", "june", "july", "august", "september", "october",
    "november", "december", "official", "store", "play", "tournament",
}


def name_words(name: str) -> set[str]:
    """Distinctive words of an event name (usually its city).

    >>> sorted(name_words("Victory Road's Alicante Regionals"))
    ['alicante', 'road', 'victory']
    >>> sorted(name_words("Regional Peoria, IL"))
    ['peoria']
    """
    words = re.findall(r"[a-zà-ÿ]+", name.lower())
    return {w for w in words if len(w) >= 4 and w not in GENERIC_WORDS}


def is_duplicate(event: dict, others: list[dict]) -> bool:
    """Whether another source already has this event: same day (±1) and a shared distinctive word.

    >>> a = {"name": "PECO Bordeaux Regionals", "date": "2026-11-15"}
    >>> is_duplicate(a, [{"name": "Regional Bordeaux", "date": "2026-11-14"}])
    True
    >>> is_duplicate(a, [{"name": "Regional Bordeaux", "date": "2026-10-14"}, {"name": "Regional Lille", "date": "2026-11-15"}])
    False
    """
    day = dt.date.fromisoformat(event["date"])
    words = name_words(event["name"])
    for o in others:
        if abs((dt.date.fromisoformat(o["date"]) - day).days) <= 1 and words & name_words(o["name"]):
            return True
    return False


def gg_events(args, since: dt.date, now: dt.datetime, known: list[dict]) -> list[dict]:
    listing = parse_gg_index(fetch(f"{GG}/deck-lists/tournaments", "gg", None))
    picked = [
        r for r in listing
        if dt.date.fromisoformat(r["date"]) >= since
        and not is_chinoize(r["name"])
        and "egman" not in r["name"].lower()
    ]
    events = []
    for i, r in enumerate(picked, 1):
        final = now.date() - dt.date.fromisoformat(r["date"]) > CACHE_SAFE_AGE
        url = f"{GG}/deck-lists/tournaments/{urllib.parse.quote(urllib.parse.unquote(r['slug']), safe='')}"
        placings = sorted(parse_gg_event(fetch(url, "gg", args.cache if final else None)), key=lambda p: p["place"])
        name = re.sub(r"^\s*【[^】]*】\s*", "", r["name"]).strip()  # drop the "【November】" tag
        rows, fmt = [], None
        for p in placings[: args.top]:
            entry = {"place": p["place"], "player": p["player"] or "?", "leader": p["leader"]}
            try:
                deck = json.loads(fetch(f"{GG}/api/deck-lists/{p['id']}", "gg", args.cache))  # lists never change
            except Exception as exc:  # one missing list shouldn't drop the event
                print(f"  gg list {p['id']}: {exc}", file=sys.stderr)
                deck = {}
            leader, cards = gg_deck(deck)
            entry["leader"] = entry["leader"] or leader
            if cards:
                entry["cards"] = cards
            fmt = fmt or deck.get("format")
            if entry["leader"]:
                rows.append(entry)
        if not rows:
            continue
        event = {
            "id": "gg-" + hashlib.sha1(r["slug"].encode("utf-8")).hexdigest()[:10],
            "name": name,
            "date": r["date"],
            "kind": event_kind(name, community=True),
            "country": None,
            "format": fmt.upper() if isinstance(fmt, str) and re.match(r"^[A-Za-z]+\d", fmt) else None,
            "players": None,
            "url": url,
            "standings": rows,
        }
        if is_duplicate(event, known):
            print(f"  gg [{i}/{len(picked)}] already listed  {name}", file=sys.stderr)
            continue
        print(f"  gg [{i}/{len(picked)}] {sum(1 for x in rows if 'cards' in x):3d} lists  {name}", file=sys.stderr)
        events.append(event)
    return events


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--days", type=int, default=365, help="keep events from this many days back")
    ap.add_argument("--online-days", type=int, default=120, help="keep ChinoizeCups / online events this many days back")
    ap.add_argument("--top", type=int, default=16, help="placings kept per event")
    ap.add_argument("--cache", default=None, help="cache responses of finished events here")
    ap.add_argument("--out", default=os.path.join(ROOT, "OnePieceTCG", "OnePieceTCG", "Tournaments", "tournaments.json"))
    args = ap.parse_args()

    now = dt.datetime.now(dt.timezone.utc)
    events = official_events(args, now.date() - dt.timedelta(days=args.days), now)
    events += online_events(args, now.date() - dt.timedelta(days=args.online_days), now)
    try:
        events += gg_events(args, now.date() - dt.timedelta(days=args.days), now, events)
    except Exception as exc:  # OPTCG.GG down: keep the Limitless events
        print(f"OPTCG.GG skipped: {exc}", file=sys.stderr)
    events.sort(key=lambda e: (e["date"], e["players"] or 0), reverse=True)
    if not events:
        print("No events found; keeping the old file", file=sys.stderr)
        return 1

    os.makedirs(os.path.dirname(args.out), exist_ok=True)
    with open(args.out, "w", encoding="utf-8") as f:
        json.dump({"generatedAt": now.strftime("%Y-%m-%dT%H:%M:%SZ"), "events": events}, f, ensure_ascii=False, separators=(",", ":"))
        f.write("\n")
    lists = sum(1 for e in events for s in e["standings"] if "cards" in s)
    print(f"wrote {len(events)} events, {lists} decklists -> {args.out}", file=sys.stderr)
    return 0


if __name__ == "__main__":
    sys.exit(main())
