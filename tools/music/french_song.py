"""One-off: an original French satirical lautareasca song about EU bureaucracy (Lucian, Dec 15).

Runs in .github/workflows/french-song.yml against the LIVE server. Makes up to 3 takes
(lively lautareasca male, la rece male, lively lautareasca with an alternate story), saves
the mp3s and the sung words in french-song-report.md. No real person is named anywhere.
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

STORY = {
    "summary": (
        "Un homme est assis à table avec un vieil homme du village, un verre de vin à la main, et lui "
        "pose question après question, mi-triste, mi-rieur, sur la Commission européenne à Bruxelles. "
        "Pourquoi faut-il trois formulaires pour un seul poireau ? Pourquoi la courbure du concombre "
        "et la taille de la tomate se décident-elles dans un bureau ? Pourquoi chaque réforme met dix "
        "ans à sortir et arrive déjà vieille ? Pourquoi les bouchons restent attachés aux bouteilles "
        "et les fermiers se noient sous la paperasse ? Le vieil homme sourit et répond avec une sagesse "
        "malicieuse : à Bruxelles on écrit des règles comme on fait le pain, chaque matin, même quand "
        "personne n'a faim ; il a vu passer les plans, les directives et les promesses, mais la vigne "
        "pousse toujours au même soleil. C'est une satire douce-amère et drôle sur la bureaucratie et "
        "les règlements, pas sur des personnes : on rit pour ne pas pleurer, et à la fin on lève le verre."
    ),
    "key_points": [
        "Un homme interroge un vieil homme, question après question, à table",
        "Trop de formulaires, de normes et de directives venues de Bruxelles",
        "Les réformes arrivent tard, la paperasse étouffe les fermiers",
        "Le vieux répond avec humour et sagesse : la vigne pousse toujours",
        "On rit pour ne pas pleurer, et on lève le verre à la fin",
    ],
    "phrases": [
        "Dis-moi, vieux, dis-moi pourquoi",
        "Bruxelles écrit, la vigne pousse",
    ],
    "voice": "parle comme à une table de fête : questions directes, humour, tendresse, un peu d'ironie",
    "names": [],
}

ALT = {**STORY, "phrases": ["Hé, le vieux, toi qui sais tout", "Encore un formulaire, encore un verre"]}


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
    lines = ["# French lautareasca satire, live", "",
             f"options: {code} styles={opts.get('styles')} lautar_voice={opts.get('lautar_voice')} "
             f"lyrics_available={opts.get('lyrics_available')}"]
    base = {"intensity": 7, "emotions": ["ironie", "nostalgie", "tendresse"], "after_goal": "lift",
            "language": "fr", "voice": "male", "words": True}
    styles = opts.get("styles") or []
    lively = "lautareasca" if "lautareasca" in styles else "balkan"
    rece = "lautareasca_rece" if "lautareasca_rece" in styles else "romanian"
    takes = [
        ("french-song-1-lautareasca", {**base, "style": lively, "story": STORY}),
        ("french-song-2-la-rece", {**base, "style": rece, "intensity": 6, "story": STORY}),
        ("french-song-3-lautareasca-alt", {**base, "style": lively, "intensity": 8, "story": ALT}),
    ]
    made = 0
    for name, body in takes:
        t0 = time.time()
        code, song = post("/v1/song", body, token)
        lines.append(f"\n## {name}\nHTTP {code} in {round(time.time() - t0, 1)} s, '{song.get('describe')}', "
                     f"model {song.get('model')}" + ("" if code == 200 else f" {json.dumps(song)[:300]}"))
        if code == 200:
            made += 1
            ext = "mp3" if "mpeg" in (song.get("mime") or "") else "wav"
            open(f"{name}.{ext}", "wb").write(base64.b64decode(song["audio_b64"]))
            if song.get("lyrics"):
                lines += ["", "```", song["lyrics"], "```"]
    out = "\n".join(lines)
    print(out)
    open("french-song-report.md", "w").write(out + "\n")
    return 0 if made else 1


if __name__ == "__main__":
    sys.exit(main())
