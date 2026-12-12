"""Live music check: what songs does the real server return for a few made-up messages?

Runs in .github/workflows/music-check.yml against HONEY_SERVER_URL with HONEY_APP_KEY.
Prints and writes music-report.md: per message, the songs for Feel it (message_songs),
Lift me (gentle_songs) and Calm me (calm_songs), timing, and what Play returns.
All messages are made up.
"""

from __future__ import annotations

import json
import os
import sys
import time
import urllib.request

URL = os.environ["HONEY_SERVER_URL"].rstrip("/")
KEY = os.environ["HONEY_APP_KEY"]

CASES = {
    "EN hurt (plans)": ["I waited at the restaurant for forty minutes and you didn't text.",
                        "This is the third time this month and I'm starting to feel like an afterthought.",
                        "I'm not trying to fight, I just need to know I matter to you.",
                        "Please call me when you see this, I don't want to sleep feeling like this."],
    "EN angry": ["I am so done with this. You promised you'd handle the rent and you didn't.",
                 "Now the landlord is calling ME and I look like an idiot.",
                 "Every single time I trust you with something it blows up in my face.",
                 "Don't text me tonight. I'm too angry to talk."],
    "EN joyful": ["I GOT THE JOB!!! I can't believe it, after all those interviews!",
                  "I wanted you to be the first to know, you believed in me when I didn't.",
                  "Let's celebrate this weekend, dinner is on me, anywhere you want!",
                  "Honestly I'm shaking, I'm so happy right now."],
    "EN grief": ["Grandma passed away this morning. I keep picking up the phone to call her.",
                 "I don't know how to tell the kids yet.",
                 "Everything in the house smells like her cooking still.",
                 "I just needed to say it to someone."],
    "RO dor": ["Mi-e tare dor de tine. De când ai plecat la Londra casa e prea liniștită.",
               "Mă uit la pozele noastre în fiecare seară și nu știu dacă e bine sau rău.",
               "Știu că ai ales asta pentru carieră, dar uneori simt că am rămas în urmă.",
               "Sună-mă când poți, chiar și cinci minute."],
    "RO supărare": ["Nu pot să cred că ai uitat iar de ziua mamei mele.",
                    "Ți-am zis de trei ori săptămâna asta și tot ai uitat.",
                    "Nu e vorba de cadou, e vorba că nu pare să-ți pese de familia mea.",
                    "Am nevoie să vorbim serios când ajungi acasă."],
}


def post(path: str, body: dict, token: str | None = None, timeout: int = 180) -> tuple[int, dict]:
    req = urllib.request.Request(URL + path, data=json.dumps(body).encode(), method="POST",
                                 headers={"Content-Type": "application/json", "X-Honey-Key": KEY,
                                          **({"Authorization": f"Bearer {token}"} if token else {})})
    try:
        with urllib.request.urlopen(req, timeout=timeout) as r:
            return r.status, json.loads(r.read() or b"{}")
    except urllib.error.HTTPError as e:
        try:
            return e.code, json.loads(e.read() or b"{}")
        except Exception:  # noqa: BLE001
            return e.code, {}


def songs(lst) -> str:
    def one(s):
        pop = s.get("popularity")
        return f"{s['title']} — {s['artist']}" + (f" ({pop // 10000}%)" if pop is not None else "")
    return "; ".join(one(s) for s in (lst or [])) or "**(none)**"


def main() -> int:
    for _ in range(18):
        try:
            urllib.request.urlopen(URL + "/health", timeout=20).read()
            break
        except Exception:  # noqa: BLE001
            time.sleep(10)
    # Does Deezer's search answer the way the server's DeezerCatalog expects? (from this runner)
    try:
        sys.path.insert(0, "backend")
        from honey_core.music import DeezerCatalog
        dz = DeezerCatalog()
        probe = [(t, a, dz.find(t, a)) for t, a in (("Holocene", "Bon Iver"), ("Fix You", "Coldplay"),
                                                     ("Leaving on a Jet Plane", "John Denver"))]
        deezer_line = "Deezer from the runner: " + "; ".join(f"{t}: {'found' if m else 'NOT found'}" for t, a, m in probe)
    except Exception as e:  # noqa: BLE001
        deezer_line = f"Deezer from the runner: error {e}"
    print(deezer_line)
    code, reg = post("/v1/register", {})
    token = reg.get("token")
    lines = ["# Live music check", "", f"register: {code}", "", deezer_line, ""]
    code, opts = post("/v1/song/options", {}, token)
    lines.append(f"Make a song options: {code} {json.dumps(opts)[:300]}")
    lines += ["", "| Message | Lang | Feel it | Lift me | Calm me | Seconds |", "|---|---|---|---|---|---|"]
    first_song = None
    empty = 0
    summaries: dict[str, dict] = {}
    for name, msgs in CASES.items():
        t0 = time.time()
        code, res = post("/v1/summarize", {"messages": [{"sender": "them", "text": m} for m in msgs],
                                           "sender_name": "Alex"}, token)
        dt = round(time.time() - t0, 1)
        if code != 200:
            lines.append(f"| {name} | | HTTP {code} {json.dumps(res)[:120]} | | | {dt} |")
            continue
        summaries[name] = res
        music = res.get("music") or {}
        if not music:
            lines.append(f"| {name} | {res.get('language')} | music: null (safety={res.get('mentions_safety_concern')}) | | | {dt} |")
        ms, gs, cs = music.get("message_songs"), music.get("gentle_songs"), music.get("calm_songs")
        empty += sum(1 for x in (ms, gs, cs) if not x)
        first_song = first_song or (ms or gs or cs or [None])[0]
        lines.append(f"| {name} | {res.get('language')} ({res.get('served_by', '')}) | {songs(ms)} | {songs(gs)} | {songs(cs)} | {dt} |")
        if (ms or gs or cs):
            s = (ms or gs or cs)[0]
            lines.append(f"|  | | translation: {s.get('translation', '')[:140]} | links: {s.get('spotify_url', '')[:60]} | | |")
    if first_song:
        # Play lookups as a phone in Romania would make them (each costs a YouTube search, so at most 10).
        seen, tried, playable = set(), 0, 0
        lines += ["", "In-app play (region RO):", "| Song | HTTP | Video | Backups | Reason |", "|---|---|---|---|---|"]
        for r in summaries.values():
            for k in ("message_songs", "gentle_songs", "calm_songs"):
                for p in (r.get("music") or {}).get(k) or []:
                    key = (p["title"].casefold(), p["artist"].casefold())
                    if key in seen or tried >= 10:
                        continue
                    seen.add(key)
                    tried += 1
                    code, play = post("/v1/play", {"title": p["title"], "artist": p["artist"], "region": "RO"}, token)
                    vid = play.get("video_id")
                    playable += bool(vid)
                    backups = play.get("backup_ids", "field missing (old server)")
                    lines.append(f"| {p['title']} - {p['artist']} | {code} | {vid} | {backups} | {play.get('reason')} |")
        lines += [f"Songs with a video to play: {playable} of {tried}"]
    lines += ["", f"Empty choices: {empty} of {3 * len(CASES)}"]
    src = {"checked on Deezer": 0, "checked on MusicBrainz": 0, "backup list": 0}
    for r in summaries.values():
        for lst in ((r.get("music") or {}).get(k) or [] for k in ("message_songs", "gentle_songs", "calm_songs")):
            for p in lst:
                u = p.get("source_url", "")
                src["checked on Deezer" if "deezer" in u else "backup list" if "/search" in u else "checked on MusicBrainz"] += 1
    lines += [f"Where the picks came from: {src}"]
    if opts.get("instrumental_available"):
        t0 = time.time()
        code, song = post("/v1/song", {"intensity": 7, "emotions": ["hurt", "lonely"], "style": "piano",
                                       "after_goal": "calm", "language": "en"}, token, timeout=300)
        size = len(song.get("audio_b64", "")) * 3 // 4
        lines += ["", f"One instrumental: HTTP {code} in {round(time.time() - t0, 1)} s, {size // 1024} KB "
                      f"{song.get('mime')}, {song.get('duration_s')} s, '{song.get('describe')}', model {song.get('model')}"
                      + ("" if code == 200 else f" {json.dumps(song)[:200]}")]
        if code == 200:
            import base64
            open("instrumental-sample." + ("mp3" if "mpeg" in (song.get("mime") or "") else "wav"), "wb").write(
                base64.b64decode(song["audio_b64"]))
    if opts.get("lyrics_available") and os.environ.get("SING", "1") == "1":
        import base64
        for case, lang, fname in (("EN hurt (plans)", "en", "sung-en"), ("RO dor", "ro", "sung-ro")):
            r = summaries.get(case) or {}
            story = {"summary": r.get("summary", "")[:2000] or "x",
                     "key_points": (r.get("key_points") or [])[:8],
                     "voice": (r.get("sender_voice") or "")[:120], "names": ["Alex"]}
            emo = r.get("emotional_state") or {}
            t0 = time.time()
            code, song = post("/v1/song", {"intensity": r.get("intensity", 6),
                                           "emotions": [emo.get("primary", "hurt")] + (emo.get("secondary") or [])[:2],
                                           "style": "acoustic", "after_goal": "calm", "language": lang,
                                           "words": True, "story": story}, token, timeout=300)
            lines += ["", f"Sung song ({lang}): HTTP {code} in {round(time.time() - t0, 1)} s, "
                          f"{song.get('duration_s')} s, '{song.get('describe')}', model {song.get('model')}"
                          + ("" if code == 200 else f" {json.dumps(song)[:300]}")]
            if code == 200:
                ext = "mp3" if "mpeg" in (song.get("mime") or "") else "wav"
                open(f"{fname}.{ext}", "wb").write(base64.b64decode(song["audio_b64"]))
                lines += ["", "Words:", "", "```", song.get("lyrics") or "", "```"]
    else:
        lines += ["", "Songs with words: not available on the server (lyrics_available=false)."]
    try:
        lines += ["", "Server /health: " + urllib.request.urlopen(URL + "/health", timeout=20).read().decode()[:600]]
    except Exception as e:  # noqa: BLE001
        lines += ["", f"Server /health: {e}"]
    out = "\n".join(lines)
    print(out)
    open("music-report.md", "w").write(out + "\n")
    return 0


if __name__ == "__main__":
    sys.exit(main())
