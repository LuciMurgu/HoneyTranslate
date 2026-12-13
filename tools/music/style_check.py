"""Listen to the Romanian styles on the live server (made-up story only).

Runs in .github/workflows/style-check.yml. Makes three Romanian sung songs (la rece with
a man's and a woman's voice, lively lautareasca with a man's voice), saves the mp3s and
writes style-report.md. Fails without spending anything if the server doesn't offer the
Romanian styles yet (not deployed).
"""

from __future__ import annotations

import base64
import json
import os
import sys
import time
import urllib.error
import urllib.request

URL = os.environ["HONEY_SERVER_URL"].rstrip("/")
KEY = os.environ["HONEY_APP_KEY"]

# A made-up AI summary, like the phone would send for a song with words.
STORY = {
    "summary": "Îi este tare dor de tine de când ai plecat la Londra. Casa i se pare prea liniștită "
               "și se uită seară de seară la pozele voastre. Înțelege că ai ales asta pentru carieră, "
               "dar simte uneori că a rămas în urmă și ar vrea să o suni, chiar și cinci minute.",
    "key_points": ["Dor mare de când ai plecat", "Casa e prea liniștită", "Ar vrea un telefon, chiar scurt"],
    "voice": "scrie simplu, cald, cu propoziții scurte",
    "names": ["Alex"],
}


def post(path: str, body: dict, token: str | None = None, timeout: int = 300) -> tuple[int, dict]:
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


def main() -> int:
    _, reg = post("/v1/register", {})
    token = reg.get("token")
    code, opts = post("/v1/song/options", {}, token)
    lines = ["# Romanian styles, live", "", f"options: {code} styles={opts.get('styles')}"]
    if "lautareasca_rece" not in (opts.get("styles") or []) or (opts.get("lautar_voice") or 0) < 3:
        lines.append("\nNOT LIVE YET: the server doesn't offer lautareasca_rece (press Manual Deploy).")
        print("\n".join(lines))
        open("style-report.md", "w").write("\n".join(lines) + "\n")
        return 1
    base = {"intensity": 6, "emotions": ["dor", "trist"], "after_goal": "feel", "language": "ro"}
    songs = [
        ("lautareasca-la-rece-voce-barbat", {**base, "style": "lautareasca_rece", "voice": "male",
                                             "words": True, "story": STORY}),
        ("lautareasca-la-rece-voce-femeie", {**base, "style": "lautareasca_rece", "voice": "female",
                                             "words": True, "story": STORY}),
        ("lautareasca-voce-barbat", {**base, "style": "lautareasca", "voice": "male", "intensity": 8,
                                     "words": True, "story": STORY}),
    ]
    for name, body in songs:
        if body.get("words") and not opts.get("lyrics_available"):
            lines.append(f"\n{name}: skipped (no singing on the server)")
            continue
        t0 = time.time()
        code, song = post("/v1/song", body, token)
        lines.append(f"\n## {name}\nHTTP {code} in {round(time.time() - t0, 1)} s, '{song.get('describe')}', "
                     f"model {song.get('model')}" + ("" if code == 200 else f" {json.dumps(song)[:300]}"))
        if code == 200:
            ext = "mp3" if "mpeg" in (song.get("mime") or "") else "wav"
            open(f"{name}.{ext}", "wb").write(base64.b64decode(song["audio_b64"]))
            if song.get("lyrics"):
                lines += ["", "```", song["lyrics"], "```"]
    out = "\n".join(lines)
    print(out)
    open("style-report.md", "w").write(out + "\n")
    return 0


if __name__ == "__main__":
    sys.exit(main())
