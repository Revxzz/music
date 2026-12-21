#!/usr/bin/env python3
"""Probe search filters live on simple-ytapi (https://ytapi.apime.cyou).

Filters `albums`, `artists`, `playlists` were never probed live before
(only `songs` and no-filter were verified in docs/api-samples/).
This script probes each filter (plus `songs` as control) with the same
query, saves one valid example response per filter to
docs/api-samples/search_filter_<name>.json, and reports whether each
filter returns results of the expected type, ignores the filter, or
errors.

Usage: python3 scripts/probe_filters.py
Only reads the public API (GET /api/music/search); no writes, no auth.
"""
import json
import sys
import urllib.parse
import urllib.request
import urllib.error
from collections import Counter

BASE = "https://ytapi.apime.cyou"
OUT = "docs/api-samples"
TIMEOUT = 25

QUERY = "payung teduh"  # same query as the verified songs/all samples

# Expected item type per filter value, per the YouTube Music convention
# (filter name is plural, item `type` is singular).
EXPECTED_TYPE = {
    "songs": "song",
    "albums": "album",
    "artists": "artist",
    "playlists": "playlist",
}

# Cloudflare (error 1010) rejects the default Python-urllib User-Agent
# with 403; a browser User-Agent gets 200. Same rule as probe_api.py.
DEFAULT_HEADERS = {
    "User-Agent": "Mozilla/5.0 (Linux; Android 13; Pixel 7) "
                  "AppleWebKit/537.36 (KHTML, like Gecko) "
                  "Chrome/120.0.0.0 Mobile Safari/537.36",
    "Accept": "application/json",
}


def get(path):
    req = urllib.request.Request(BASE + path, headers=DEFAULT_HEADERS)
    try:
        with urllib.request.urlopen(req, timeout=TIMEOUT) as r:
            return r.status, r.read()
    except urllib.error.HTTPError as e:
        return e.code, e.read()
    except Exception as e:  # timeout, DNS, connection
        return None, str(e).encode()


def probe(filter_name):
    """Probe one filter value. Returns (verdict, detail)."""
    q = urllib.parse.urlencode({"q": QUERY, "filter": filter_name})
    status, body = get(f"/api/music/search?{q}")
    name = f"search_filter_{filter_name}"
    if status is None:
        return "ERROR", f"request failed: {body.decode(errors='replace')[:120]}"
    if status != 200:
        try:
            data = json.loads(body)
            detail = f"HTTP {status} success={data.get('success')} " \
                     f"error={data.get('error')!r}"
        except Exception:
            detail = f"HTTP {status} non-JSON len={len(body)}"
        return "ERROR", detail

    try:
        data = json.loads(body)
    except Exception:
        return "ERROR", f"HTTP 200 but NOT-JSON len={len(body)}"
    if not isinstance(data, dict) or data.get("success") is not True:
        return "ERROR", f"success={data.get('success')} keys={sorted(data)[:8]}"

    # Save a valid example response for the Rust tests / docs.
    with open(f"{OUT}/{name}.json", "wb") as f:
        f.write(body)

    results = data.get("results") or []
    types = Counter(r.get("type") for r in results)
    echo = data.get("filter")
    expected = EXPECTED_TYPE[filter_name]
    n_expected = types.get(expected, 0)
    detail = (f"filter_echo={echo!r} n={len(results)} "
              f"types={dict(types)} "
              f"topResult_type={(data.get('topResult') or {}).get('type')!r}")
    if not results:
        return "EMPTY", detail + " — no results at all"
    if n_expected == len(results):
        return "OK", detail
    if n_expected == 0:
        return "IGNORED", detail + f" — no {expected} results; filter ignored?"
    return "MIXED", detail + f" — only {n_expected}/{len(results)} are {expected}"


def main():
    print(f"query={QUERY!r}  base={BASE}")
    verdicts = {}
    for filter_name in ("songs", "albums", "artists", "playlists"):
        verdict, detail = probe(filter_name)
        verdicts[filter_name] = verdict
        print(f"{filter_name:10} {verdict:8} {detail[:200]}")

    ok = [f for f, v in verdicts.items() if v == "OK"]
    print(f"\n{len(ok)}/{len(verdicts)} filters return only the expected type; "
          f"verdicts: {verdicts}")
    # Exit non-zero only on hard errors (network / non-JSON / HTTP error),
    # not on IGNORED/MIXED/EMPTY — those are findings, not probe failures.
    return 0 if all(v != "ERROR" for v in verdicts.values()) else 1


if __name__ == "__main__":
    sys.exit(main())
