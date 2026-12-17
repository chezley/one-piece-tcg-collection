#!/usr/bin/env python3
"""Exit 0 if a regenerated data file has meaningful changes, 1 if not.

The data refreshes (.github/workflows/playrates.yml and spoilers.yml) use this so it only
commits when the stats change. Some fields change on every run by design and
are ignored:
- playrates.json: generatedAt, to, windowDays (the run time and the window's end)
- tournaments.json: generatedAt (the run time)
- spoilers.json:    generatedAt (the run time)
- x_posts.json:   sinceId (the X search cursor)
- prices.json:    updated (the run date; price_history.json gains a day only
                  when the price API has new prices)
- links.json:     updated (the run date)

Compares the working-tree file with its committed version (git HEAD). A file
that is new or that git doesn't track counts as changed.

    python3 tools/data_changed.py OnePieceTCG/OnePieceTCG/PlayRates/playrates.json
    python3 -m doctest tools/data_changed.py
"""
from __future__ import annotations

import json
import subprocess
import sys

IGNORED = {"generatedAt", "to", "windowDays", "sinceId", "updated"}


def meaningful(data: dict) -> dict:
    """The data without fields that change on every run.

    >>> meaningful({"generatedAt": "a", "to": "b", "windowDays": 3, "leaders": {}})
    {'leaders': {}}
    """
    return {k: v for k, v in data.items() if k not in IGNORED}


def changed(old: dict | None, new: dict) -> bool:
    """
    >>> base = {"generatedAt": "2026-12-01T05:17:00Z", "to": "2026-12-01", "windowDays": 16, "leaders": {"A": {"wins": 1}}}
    >>> changed(base, {**base, "generatedAt": "2026-12-02T05:17:00Z", "to": "2026-12-02", "windowDays": 17})
    False
    >>> changed(base, {**base, "leaders": {"A": {"wins": 2}}})
    True
    >>> changed(None, base)
    True
    >>> changed({"sinceId": "1", "posts": []}, {"sinceId": "9", "posts": []})
    False
    >>> prices = {"updated": "2026-12-01", "prices": {"OP01-001": {"low": 1.0}}}
    >>> changed(prices, {**prices, "updated": "2026-12-02"})
    False
    >>> changed(prices, {**prices, "prices": {"OP01-001": {"low": 2.0}}})
    True
    """
    return old is None or meaningful(old) != meaningful(new)


def committed(path: str) -> dict | None:
    result = subprocess.run(["git", "show", f"HEAD:{path}"], capture_output=True, text=True)
    return json.loads(result.stdout) if result.returncode == 0 else None


def main(paths: list[str]) -> int:
    any_changed = False
    for path in paths:
        with open(path, encoding="utf-8") as f:
            new = json.load(f)
        if changed(committed(path), new):
            print(f"{path}: changed")
            any_changed = True
        else:
            print(f"{path}: no meaningful change")
    return 0 if any_changed else 1


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
