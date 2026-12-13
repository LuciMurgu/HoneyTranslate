"""Resolve refs.json to Deezer 30 s preview clips and download them to a folder.

Usage: python fetch_refs.py refs.json OUT_DIR
Writes OUT_DIR/refs_resolved.json (group, artist, title, deezer id, file). The previews are
for measurement only; the workflow deletes them after analysis and never publishes them.
"""
import json
import sys
import time
import unicodedata
import urllib.parse
import urllib.request
from pathlib import Path


def fold(s):
    return unicodedata.normalize("NFKD", s).encode("ascii", "ignore").decode().lower()


def get(url):
    for attempt in range(4):
        try:
            with urllib.request.urlopen(url, timeout=20) as r:
                return r.read()
        except Exception as exc:
            print("retry", attempt, exc, flush=True)
            time.sleep(2 + 3 * attempt)
    raise RuntimeError("failed " + url)


BAD = ("remix", "karaoke", "instrumental version", "8d", "sped up", "slowed")


def itunes(spec, group, out, resolved, seen):
    """Apple iTunes Search API 30 s previews, Romanian storefront by default (the old
    lautari catalogue is region-locked elsewhere)."""
    term = spec.get("term", spec["artist"])
    url = "https://itunes.apple.com/search?" + urllib.parse.urlencode(
        {"term": term, "country": spec.get("country", "RO"), "media": "music", "entity": "song", "limit": 50})
    res = json.loads(get(url)).get("results", [])
    want = fold(spec["artist"])
    hits = [h for h in res if h.get("previewUrl") and want in fold(h.get("artistName", ""))
            and not any(b in fold(h.get("trackName", "")) for b in BAD)]
    if spec.get("exact"):
        hits = [h for h in hits if fold(h["artistName"]).startswith(want)]
    print("  itunes", term, "->", len(res), "results,", len(hits), "usable", flush=True)
    kept = 0
    for h in hits:
        key = (fold(h["artistName"]), fold(h["trackName"]).split("(")[0].strip())
        if key in seen:
            continue
        seen.add(key)
        fn = f"ref-it{h['trackId']}.m4a"
        (out / fn).write_bytes(get(h["previewUrl"]))
        resolved.append({"group": group, "artist": h["artistName"], "title": h["trackName"], "itunes_id": h["trackId"],
                         "year": (h.get("releaseDate") or "")[:4], "file": fn})
        print(group, "|", h["artistName"], "-", h["trackName"], (h.get("releaseDate") or "")[:4], flush=True)
        kept += 1
        time.sleep(0.5)
        if kept >= spec.get("n", 1):
            break
    if kept == 0:
        print(group, "| NOTHING FOUND for", term, flush=True)


def main(cfg_path, out_dir):
    cfg = json.loads(Path(cfg_path).read_text())
    out = Path(out_dir)
    out.mkdir(parents=True, exist_ok=True)
    resolved, seen = [], set()
    for group, specs in cfg["groups"].items():
        for spec in specs:
            if spec.get("src") == "itunes":
                itunes(spec, group, out, resolved, seen)
                continue
            hits = []
            if spec.get("q"):
                q = spec["q"]
                data = json.loads(get("https://api.deezer.com/search?" + urllib.parse.urlencode({"q": q, "order": "RANKING", "limit": 50})))
                hits = data.get("data", [])
                print("  search", q, "->", data.get("total"), flush=True)
            if not hits and not spec.get("track_only"):
                # artist lookup -> that artist's top tracks (robust for catalog artists)
                q = spec.get("name", spec["artist"])
                arts = json.loads(get("https://api.deezer.com/search/artist?" + urllib.parse.urlencode({"q": q, "limit": 10}))).get("data", [])
                arts = [a for a in arts if fold(spec["artist"]) in fold(a["name"])]
                print("  artists for", q, "->", [a["name"] for a in arts][:3], flush=True)
                for a in arts[:2]:
                    hits += json.loads(get(f"https://api.deezer.com/artist/{a['id']}/top?limit=25")).get("data", [])
            hits = [h for h in hits if h.get("preview") and fold(spec["artist"]) in fold(h["artist"]["name"])]
            hits.sort(key=lambda h: -h.get("rank", 0))
            kept = 0
            for h in hits:
                key = (fold(h["artist"]["name"]), fold(h["title_short"]).split("(")[0].strip())
                if key in seen:
                    continue
                seen.add(key)
                fn = f"ref-{h['id']}.mp3"
                (out / fn).write_bytes(get(h["preview"]))
                resolved.append({"group": group, "artist": h["artist"]["name"], "title": h["title"], "deezer_id": h["id"], "rank": h.get("rank"), "file": fn})
                print(group, "|", h["artist"]["name"], "-", h["title"], flush=True)
                kept += 1
                time.sleep(0.3)
                if kept >= spec.get("n", 1):
                    break
            if kept == 0:
                print(group, "| NOTHING FOUND for", q, flush=True)
    (out / "refs_resolved.json").write_text(json.dumps(resolved, indent=1, ensure_ascii=False))


if __name__ == "__main__":
    main(sys.argv[1], sys.argv[2])
