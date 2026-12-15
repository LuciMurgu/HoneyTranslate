"""One-off v2 of the French song: Lyria 3.5 directly, with a band/voice description built from
the four-lautari measurements (no artist names, no song titles, no reference audio) and our exact
lyrics. Needs HONEY_GEMINI_API_KEY as a GitHub Actions secret. Makes 3 takes (~$0.25)."""

import base64
import json
import os
import sys
import urllib.error
import urllib.request

KEY = os.environ.get("HONEY_GEMINI_API_KEY", "")
URL = "https://generativelanguage.googleapis.com/v1beta/interactions"

BAND = (
    "Romanian lautareasca party song from a wedding band, warm and humorous, bittersweet. "
    "Lead instrument is a bright, virtuoso piano accordion; also a cimbalom, one violin answering the voice, "
    "and clarinet runs in the breaks. Strong, steady off-beat pulse: accordion and keyboard chops on every "
    "'and', a big round bass guitar on beats 1 and 3, light tambal-like percussion; only the voice phrases freely. "
    "No string section, no orchestra, no banjo, no country fiddle, no yodeling, no synth pads. "
    "Verses in D hijaz (D Eb F# G A Bb C), chorus lifts to the relative major, ending back in hijaz on a held note. "
    "112 BPM, 2/4 feel. Bright, punchy, loud mix with strong low end, accents and swells, like a live "
    "restaurant band in the 2000s. "
)
VOICE = {
    "a": "Male singer: warm, powerful, slightly husky baritone-tenor, conversational and cheeky, wide vibrato, "
         "melismatic turns at line ends, half-spoken asides, narrow comfortable range.",
    "b": "Male singer: big, open, emotional voice with sob-like ornaments and long held notes, wide vibrato, "
         "playful and ironic in the verses, full-throated in the chorus.",
}
LYRICS = """[Intro: accordion solo, then spoken]
Hé, mon vieux, verse-moi un verre, j'ai des questions...

[Verse 1]
Dis-moi, vieux, dis-moi pourquoi
Trois formulaires pour un poireau ?
Le concombre droit, la tomate ronde,
Mesurés dans un bureau là-haut.

[Chorus]
Of, lume, on rit pour ne pas pleurer,
Bruxelles écrit, la vigne pousse,
Une règle le matin, une autre le soir,
Hai, mon vieux, lève ton verre !

[Verse 2]
Dis-moi, vieux, toi qui sais tout,
Pourquoi la réforme arrive vieille ?
Le bouchon tient à la bouteille,
Et le fermier perd le sommeil.

[Verse 3: the old man answers]
Le vieux sourit, l'œil malin :
Là-bas on fait la loi comme le pain,
Chaque matin, même sans faim,
Mais le soleil n'a rien signé, mon gars.

[Instrumental break: fast accordion and clarinet]

[Chorus]
Of, lume, on rit pour ne pas pleurer,
Bruxelles écrit, la vigne pousse,
Une règle le matin, une autre le soir,
Hai, mon vieux, lève ton verre !

[Outro]
Măi, Bruxelles, écris encore,
Nous, on chante, et la vigne pousse."""


def make(name: str, voice: str) -> str:
    prompt = (BAND + VOICE[voice] + " Sung in French. About two and a half minutes long. "
              "Sing only the lyrics below, exactly as written and in this order; add no other words.\n\n"
              "Lyrics:\n" + LYRICS)
    req = urllib.request.Request(URL, data=json.dumps({"model": "lyria-3.5", "input": prompt}).encode(),
                                 headers={"x-goog-api-key": KEY, "Api-Revision": "2026-05-20",
                                          "Content-Type": "application/json"}, method="POST")
    try:
        with urllib.request.urlopen(req, timeout=300) as r:
            body = json.loads(r.read())
    except urllib.error.HTTPError as e:
        return f"{name}: HTTP {e.code} {e.read()[:300]!r}"
    stack = [body]
    while stack:
        n = stack.pop(0)
        if isinstance(n, dict):
            if n.get("type") == "audio" and isinstance(n.get("data"), str):
                open(f"french-song-v2-{name}.mp3", "wb").write(base64.b64decode(n["data"]))
                return f"{name}: ok"
            stack.extend(n.values())
        elif isinstance(n, list):
            stack.extend(n)
    return f"{name}: no audio"


if __name__ == "__main__":
    if not KEY:
        open("french-song-v2-report.md", "w").write("No HONEY_GEMINI_API_KEY secret.\n")
        sys.exit(1)
    lines = [make("1-warm", "a"), make("2-big-voice", "b"), make("3-warm-again", "a")]
    open("french-song-v2-report.md", "w").write("\n".join(lines) + "\n\n```\n" + LYRICS + "\n```\n")
    print("\n".join(lines))
