#!/usr/bin/env python3
"""Probe simple-ytapi (https://ytapi.apime.cyou) and save JSON samples.

Usage: python3 scripts/probe_api.py
Writes samples to docs/api-samples/<name>.json and prints a summary table.
Only reads the public API; downloads at most 1 KB from the stream endpoint.
"""
import json
import sys
import urllib.request
import urllib.error

BASE = "https://ytapi.apime.cyou"
OUT = "docs/api-samples"
TIMEOUT = 25

SONG_ID = "BLQPNaBklGA"          # Negoro Angin — Denny Caknan (from /home)
ARTIST_ID = "UCrXRY_7SVVmc6TykwhRGUNQ"  # Denny Caknan
ALBUM_ID = "MPREb_Td7gsVHlRUa"    # Negoro Angin


# Cloudflare (error 1010) rejects the default Python-urllib User-Agent with
# 403, while a browser User-Agent gets 200. The Rust client must do the same.
DEFAULT_HEADERS = {
    "User-Agent": "Mozilla/5.0 (Linux; Android 13; Pixel 7) "
                  "AppleWebKit/537.36 (KHTML, like Gecko) "
                  "Chrome/120.0.0.0 Mobile Safari/537.36",
    "Accept": "application/json",
}


def get(path, headers=None):
    merged = dict(DEFAULT_HEADERS)
    merged.update(headers or {})
    req = urllib.request.Request(BASE + path, headers=merged)
    try:
        with urllib.request.urlopen(req, timeout=TIMEOUT) as r:
            body = r.read()
            return r.status, dict(r.headers), body
    except urllib.error.HTTPError as e:
        return e.code, dict(e.headers), e.read()
    except Exception as e:  # timeout, DNS, connection
        return None, {}, str(e).encode()


def save(name, body):
    with open(f"{OUT}/{name}.json", "wb") as f:
        f.write(body)


def probe(name, path, expect_json=True):
    status, headers, body = get(path)
    ok = False
    detail = ""
    if status is None:
        detail = f"ERROR: {body.decode(errors='replace')[:120]}"
    elif expect_json:
        try:
            data = json.loads(body)
            ok = isinstance(data, dict) and data.get("success") is True
            detail = f"success={data.get('success')} keys={sorted(data.keys())[:8]}"
            save(name, body)
        except Exception:
            detail = f"NOT-JSON status={status} len={len(body)}"
    else:
        detail = f"status={status} content-type={headers.get('Content-Type')} len={len(body)}"
        ok = status == 200
    print(f"{name:28} {str(status):>5}  {'OK ' if ok else 'FAIL'}  {detail[:160]}")
    return ok


def main():
    results = {}
    results["home"] = probe("home", "/api/music/home")
    results["explore"] = probe("explore", "/api/music/explore")
    results["charts"] = probe("charts", "/api/music/charts")
    results["moods"] = probe("moods", "/api/music/moods")

    # mood: params/browseId come from the moods response when available
    mood_path = "/api/music/mood?browseId=FEmusic_moods_and_genres_category"
    try:
        with open(f"{OUT}/moods.json") as f:
            moods = json.load(f)
        items = moods.get("moods") or moods.get("items") or []
        if items:
            first = items[0]
            params = first.get("params") or first.get("browseId") or ""
            mood_path = f"/api/music/mood?params={params}&browseId=FEmusic_moods_and_genres_category"
    except Exception:
        pass
    results["mood"] = probe("mood", mood_path)

    results["search"] = probe("search", "/api/music/search?q=payung%20teduh")
    results["search_filter_songs"] = probe(
        "search_filter_songs", "/api/music/search?q=payung%20teduh&filter=songs")
    results["song"] = probe("song", f"/api/music/song?id={SONG_ID}")
    results["album"] = probe("album", f"/api/music/album?id={ALBUM_ID}")
    results["artist"] = probe("artist", f"/api/music/artist?id={ARTIST_ID}")

    # playlist id: take the first playlist found in the home response
    playlist_id = None
    try:
        with open(f"{OUT}/home.json") as f:
            home = json.load(f)
        for section in home.get("sections", []):
            for item in section.get("items", []):
                if item.get("type") == "playlist":
                    playlist_id = item["id"]
                    break
            if playlist_id:
                break
    except Exception:
        pass
    if playlist_id:
        results["playlist"] = probe(
            "playlist", f"/api/music/playlist?id={playlist_id}")
    else:
        print(f"{'playlist':28} {'-':>5}  SKIP  no playlist id in home response")
        results["playlist"] = None

    results["audio"] = probe("audio", f"/api/music/audio?id={SONG_ID}")
    results["lyrics"] = probe(
        "lyrics",
        f"/api/music/lyrics?id={SONG_ID}&artist=Denny%20Caknan&title=Negoro%20Angin")
    results["download_v3"] = probe(
        "download_v3", f"/api/download/v3?id={SONG_ID}&type=audio")

    # stream: only 1 KB via Range, never a full download
    status, headers, body = get(
        f"/api/download/stream?id={SONG_ID}",
        headers={"Range": "bytes=0-1023"})
    ok = status in (200, 206)
    print(f"{'download_stream_range':28} {str(status):>5}  "
          f"{'OK ' if ok else 'FAIL'}  "
          f"content-type={headers.get('Content-Type')} len={len(body)}")
    results["download_stream_range"] = ok

    # edge cases (expected to fail gracefully, not crash the probe)
    print("--- edge cases ---")
    # lyrics with id only is an edge case, not a main endpoint: the API
    # requires artist AND title (400 otherwise), even though the APK's
    # interface marks them optional.
    probe("edge_lyrics_id_only", f"/api/music/lyrics?id={SONG_ID}")
    probe("edge_search_empty", "/api/music/search?q=")
    probe("edge_song_invalid", "/api/music/song?id=invalid123xyz")
    probe("edge_song_no_param", "/api/music/song")
    probe("edge_audio_invalid", "/api/music/audio?id=invalid123xyz")

    failed = [k for k, v in results.items() if v is False]
    print(f"\n{len(results) - len(failed)}/{len(results)} main endpoints OK; "
          f"failed: {failed or 'none'}")
    return 0 if not failed else 1


if __name__ == "__main__":
    sys.exit(main())
