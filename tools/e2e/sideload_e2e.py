"""Emulator check of the file-installed test app ("Honey Test", com.honeytranslate.app.test).

Runs in .github/workflows/sideload-apk.yml on the same APK that goes to the phone. Reuses the
adb helpers of run_e2e.py. Checks that the app declares nothing that makes Play Protect block
a file install (notification listener, SMS, accessibility), that the first run leads with
sharing and pasting, that messages come in by paste, share, exported chat and screenshot,
and that the music works: song picks, in-app playback, made songs with and without words.
"Keep this song" must not appear. All message text is made up.
"""

from __future__ import annotations

import argparse
import re
import sys
import time
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import run_e2e as r  # noqa: E402

PKG = "com.honeytranslate.app.test"
r.PKG = PKG
r.ACTIVITY = f"{PKG}/com.honeytranslate.app.MainActivity"
FAKE_SHARE = "com.whatsapp/com.honeytranslate.fakechat.ShareActivity"


def share_from_fake(kind: str, chat: str = "Alex") -> None:
    """Like WhatsApp sharing a chat export or screenshot, to the test app."""
    r.sh(f"am start --activity-clear-task -n {FAKE_SHARE} --es kind {kind} --es chat {chat} --es target {PKG}")
    time.sleep(2)

# Play Protect blocks file installs of apps declaring any of these.
BLOCKED = ("BIND_NOTIFICATION_LISTENER_SERVICE", "RECEIVE_SMS", "READ_SMS", "BIND_ACCESSIBILITY_SERVICE")

PASTED = (
    "I really needed you today and you were on your phone the whole evening. "
    "I tried to tell you about my day twice and you just nodded. "
    "I'm tired of feeling like I'm talking to a wall. I'm going to bed early, we can talk tomorrow."
)


INTENSITY = re.compile(r"^Intensity( of your message)? (\d+) of 10, ")
VERDICTS = ("Someone Like You", "The Night We Met", "Fix You", "Someone You Loved", "Skinny Love")


def intensity_shown() -> str | None:
    """The intensity line ("Intensity 4 of 10, mild"), read as TalkBack reads it."""
    return next((t for t in r.texts() if INTENSITY.match(t)), None)


def song_labels() -> list[str]:
    """'Artist · Mood' lines under the song titles in view."""
    return [t for t in r.texts() if " · " in t and not t.startswith(("Intensity", "Ana"))]


def open_row(name: str) -> None:
    """Opens a message in the list by its sender, scrolling down to it if needed."""
    for _ in range(5):
        nodes = r.dump()
        if r.find(nodes, "Calm me"):
            return
        row = r.find(nodes, name, exact=True)
        if row:
            r.tap_node(row)
            time.sleep(1.5)
            return
        r.swipe_up()


def gesture_back() -> None:
    """Back as a Pixel with gesture navigation does it: a swipe in from the left edge."""
    w, h = r.screen_size()
    r.sh(f"input swipe 1 {h // 2} {w // 2} {h // 2} 250")
    time.sleep(1.5)


def back_lands_on_list(rec, how: str) -> None:
    gesture_back()
    fg = r.foreground_pkg()
    rec["shots"].append(r.shot("after-back-" + how))
    assert fg == PKG, f"Back after a {how} message left the app (now in {fg})"
    nodes = r.dump()
    assert r.find(nodes, "Messages", exact=True), f"Back after a {how} message didn't show the list"
    assert not r.find(nodes, "Calm me"), f"Back after a {how} message didn't close it"
    r.note(rec, f"Back (edge swipe) after a {how} message: on the list, inside the app")


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--out", default="sideload-out")
    ap.add_argument("--apk", required=True)
    ap.add_argument("--fake-apk", default="android/fakechat/build/outputs/apk/debug/fakechat-debug.apk")
    ap.add_argument("--sung", action="store_true", help="also make one song with words (costs a little)")
    ap.add_argument("--ro", action="store_true", help="check Honey Test RO (Romanian song styles) instead")
    args = ap.parse_args()
    global PKG
    if args.ro:
        PKG = "com.honeytranslate.app.testro"
        r.PKG = PKG
        r.ACTIVITY = f"{PKG}/com.honeytranslate.app.MainActivity"
    r.OUT = Path(args.out)
    r.OUT.mkdir(parents=True, exist_ok=True)
    ai_wait = 150
    step, note, shot, sh, tap, wait_for, find, dump = r.step, r.note, r.shot, r.sh, r.tap, r.wait_for, r.find, r.dump

    def consent_if_asked():
        c = wait_for("OK, summarize", timeout=5)
        if c:
            r.tap_node(c)

    @step("Install; nothing that makes Play Protect block a file install", critical=True)
    def install(rec):
        r.adb("install", "-r", "-g", args.fake_apk, check=True, timeout=240)
        r.adb("install", "-r", args.apk, check=True, timeout=240)
        r.adb("logcat", "-c")
        r.adb("logcat", "-b", "crash", "-c")
        sh("settings put system screen_off_timeout 1800000")
        sh("svc power stayon true")
        sh("input keyevent KEYCODE_WAKEUP")
        sh("wm dismiss-keyguard")
        # Gesture navigation, as on Lucian's Pixel (Back = swipe in from the edge).
        sh("cmd overlay enable-exclusive --category com.android.internal.systemui.navbar.gestural")
        time.sleep(3)
        pkgs = sh("pm list packages honeytranslate")
        note(rec, f"installed: {pkgs.split()}")
        assert f"package:{PKG}" in pkgs, "test app id not installed"
        dump_pkg = sh(f"dumpsys package {PKG}")
        found = [p for p in BLOCKED if p in dump_pkg]
        assert not found, f"declares {found}"
        assert "NotificationListenerService" not in dump_pkg, "a notification listener is declared"
        ver = next((l.strip() for l in dump_pkg.splitlines() if "versionName=" in l), "")
        note(rec, ver)
        assert ver.endswith("-test-ro" if args.ro else "-test"), "versionName doesn't end in -test"
        assert "DEBUGGABLE" not in dump_pkg.split("pkgFlags=")[1][:200], "build is debuggable"
        note(rec, "no notification listener, SMS or accessibility declared; not debuggable")

    @step("First run leads with sharing and pasting", critical=True)
    def first_run(rec):
        time.sleep(5)
        r.dismiss_anr(dump())
        sh(f"am start -W -n {r.ACTIVITY}")
        # The value comes first: a worked example before any question.
        assert wait_for("Try it with my messages", timeout=30), "the example isn't the first screen"
        body = " ".join(r.texts())
        assert "Example" in body and "They may be feeling" in body, "the example has no reading"
        assert intensity_shown(), "the example doesn't show the intensity"
        assert "Your name" not in body, "asks for a name before showing the example"
        rec["shots"].append(shot("first-run-example"))
        tap("Try it with my messages", exact=True)
        assert wait_for("What should we call you", timeout=30), "name step not shown"
        rec["shots"].append(shot("first-run-name"))
        tap("Continue", exact=True)
        assert wait_for("Bring it here in a few taps", timeout=10), "share/paste step not shown"
        body = " ".join(r.texts())
        assert "Press and hold the message" in body and "Open WhatsApp" in body, "share steps not shown first"
        rec["shots"].append(shot("first-run-share-paste"))
        body = " ".join(r.texts())
        assert "Connect WhatsApp" not in body and "Whose long messages" not in body, "still asks to connect WhatsApp"
        tap("Go to my messages", exact=True)
        assert wait_for("Messages", timeout=8, exact=True), "list not shown"
        rec["shots"].append(shot("empty-list"))
        body = " ".join(r.texts())
        assert "Got a long message?" in body and "Paste" in body and "Open WhatsApp" in body, "empty list doesn't show how to bring a message in"
        assert "Connect WhatsApp" not in body, "empty list still says Connect WhatsApp"

    @step("Paste a message")
    def paste(rec):
        tap("Paste", exact=True)  # nothing copied on the emulator: opens the paste box
        field = next((n for n in dump() if n.cls.endswith("EditText")), None)
        assert field, "no message field"
        r.tap_node(field)
        r.type_text(PASTED)
        r.back()
        tap("Read it for me", exact=True)
        consent_if_asked()
        n = wait_for(*r.SUMMARY_MARKS, timeout=ai_wait)
        rec["shots"].append(shot("pasted-result"))
        assert n, "no summary for the pasted message"
        shown = intensity_shown()
        assert shown, "the intensity isn't shown on the open message"
        note(rec, f"intensity: {shown}")
        assert find(dump(), "Who sent this?"), "a pasted message without a name doesn't ask who sent it"
        back_lands_on_list(rec, "pasted")

    @step("Share text from a chat app (share sheet)")
    def share_text(rec):
        sh(f"am start -a android.intent.action.SEND -t text/plain --es android.intent.extra.TEXT "
           f"{r.shell_quote(r.SHARED_TEXT)} -n {r.ACTIVITY}")
        consent_if_asked()
        n = wait_for(*r.SUMMARY_MARKS, timeout=ai_wait)
        rec["shots"].append(shot("shared-text-result"))
        assert n, "no summary for shared text"
        assert find(dump(), "Jordan"), "shared summary isn't labelled with the sender's name"

    @step("Share one message from the chat app, then Back")
    def share_from_chat(rec):
        msg = ("Ava: I get that you're tired, but you promised to call when you landed and I sat up "
               "worrying until two in the morning. A two-word text would have been enough for me to sleep.")
        sh(f"am start --activity-clear-task -n {FAKE_SHARE} --es kind text --es text {r.shell_quote(msg)} --es target {PKG}")
        consent_if_asked()
        n = wait_for(*r.SUMMARY_MARKS, timeout=ai_wait)
        rec["shots"].append(shot("shared-from-chat-result"))
        assert n, "no summary for the message shared from the chat app"
        # One shared message carries no name: the app asks, and keeps the name.
        assert wait_for("Who sent this?", timeout=5), "doesn't ask who sent the shared message"
        tap("Add a name", exact=True)
        field = next((x for x in dump() if x.cls.endswith("EditText")), None)
        assert field, "no name field"
        r.tap_node(field)
        r.type_text("Ava")
        tap("Save", exact=True)
        time.sleep(1.5)
        rec["shots"].append(shot("shared-named-ava"))
        assert find(dump(), "Ava", exact=True), "the shared message isn't titled with the name given"
        assert not find(dump(), "Who sent this?"), "still asks who sent it after naming"
        note(rec, "shared message named 'Ava' with two taps")
        back_lands_on_list(rec, "shared")

    @step("Share sheet lists Honey Test")
    def share_sheet(rec):
        out = sh("cmd package query-activities -a android.intent.action.SEND -t text/plain")
        assert PKG in out, "not offered for shared text"
        note(rec, "offered in the share sheet for text")

    @step("Import an exported WhatsApp chat (.txt)")
    def export_en(rec):
        r.ensure_home()
        share_from_fake("export", "Alex")
        # The newest long message opens as a summary; the others wait to be tapped.
        n = wait_for("From the chats you brought in", "Read it", "Calm me", timeout=ai_wait)
        time.sleep(2)
        rec["shots"].append(shot("export-en"))
        assert n, "export not read"
        assert find(dump(), "Alex", exact=True), "the export's summary isn't Alex's"
        assert not find(dump(), "No long messages here"), "no long moments found in the export"

    @step("Share a chat screenshot")
    def screenshot(rec):
        r.ensure_home()
        share_from_fake("shot")
        consent_if_asked()
        end = time.time() + ai_wait + 30
        ok = False
        while time.time() < end and not ok:
            labels = r.texts()
            # The drawn chat: Alex waited an hour, the phone died, feels like the only one trying.
            ok = any(len(t) > 80 and any(w in t.lower() for w in ("hour", "died", "only one", "battery")) for t in labels)
            if any("Couldn't read these" in t for t in labels):
                break
            time.sleep(3)
        rec["shots"].append(shot("screenshot-result"))
        assert ok, "no summary of Alex's screenshot"

    @step("Bring in messages: copy in WhatsApp, come back, one tap to paste")
    def copy_handoff(rec):
        r.ensure_home()
        tap("More", exact=True)
        tap("A past message", exact=True)
        more = wait_for("Add another chat", "Open WhatsApp to copy", timeout=6)
        if more and more.label == "Add another chat":
            r.tap_node(more)  # the export's other moments are waiting: go to the how-to
        assert wait_for("Open WhatsApp to copy", timeout=6), "no 'Open WhatsApp to copy'"
        body = " ".join(r.texts())
        assert "tap copy" in body.lower() and "Paste what I copied" in body, "copy steps not explained"
        assert "Honey Test" in body, "steps don't name Honey Test"
        rec["shots"].append(shot("bring-in-howto"))
        tap("Open WhatsApp to copy", exact=True)
        time.sleep(2)
        if r.foreground_pkg() != PKG:
            note(rec, f"opened {r.foreground_pkg()}")
            sh(f"am start -n {r.ACTIVITY}")  # like switching back with Recents
        assert wait_for("Copied them in WhatsApp?", timeout=8), "no paste offer after coming back"
        rec["shots"].append(shot("back-from-whatsapp"))
        r.back()

    @step("Song picks: Calm me / Feel it / Lift me, play one in the app")
    def picks(rec):
        r.ensure_home()
        open_row("Jordan")
        assert wait_for("Calm me", "Feel it", timeout=8), "message did not open with song choices"
        for label in ("Feel it", "Lift me", "Calm me"):
            n = wait_for(label, timeout=5, exact=True)
            if not n:
                r.swipe_up()
                n = wait_for(label, timeout=3, exact=True)
            assert n, f"'{label}' not found"
            r.tap_node(n)
            time.sleep(2)
            rec["shots"].append(shot("songs-" + label.lower().replace(" ", "-")))
        assert wait_for("Play ", timeout=ai_wait), "no song to play"
        labels = song_labels()
        note(rec, "song labels in view: " + "; ".join(labels[:6]))
        titles = [x.desc.removeprefix("Play ") for x in dump() if x.desc.startswith("Play ")]
        bad = [t for t in titles if any(v.lower() == t.lower() for v in VERDICTS)]
        if bad:
            note(rec, f"WARNING breakup/verdict song offered (server not updated yet?): {bad}")
        played = None
        for _ in range(4):
            buttons = [x for x in dump() if x.desc.startswith("Play ") and x.desc not in ("Play the song",)]
            tried = rec.setdefault("tried", [])
            nxt = next((b for b in buttons if b.desc not in tried), None)
            if nxt is None:
                r.swipe_up()
                continue
            tried.append(nxt.desc)
            r.tap_node(nxt)
            n = wait_for("Playing from YouTube", "doesn't let it play", "can't be played", "Couldn't find this song", timeout=25)
            if n and "Playing from YouTube" in n.label:
                time.sleep(8)  # YouTube may still refuse the video a moment later
                c = find(dump(), "Close", exact=True)
                if c and find(dump(), "Playing from YouTube"):
                    played = nxt.desc
                    rec["shots"].append(shot("song-playing-in-app"))
                    r.tap_node(c)  # a visible way out, no swipe needed
                    time.sleep(1)
                    assert not find(dump(), "Playing from YouTube"), "Close didn't close the player"
                    break
                n = wait_for("doesn't let it play", "can't be played", "Couldn't find this song", timeout=3)
            note(rec, f"{nxt.desc}: {n.label if n else 'nothing happened'}")
            c = find(dump(), "Close", exact=True)
            if c:
                r.tap_node(c)
        rec.pop("tried", None)
        if played:
            note(rec, f"{played}: kept playing in the in-app player; closed with its Close button")
        else:
            # YouTube refused every pick for playing inside apps: the app must say so.
            rec["shots"].append(shot("songs-refused-by-youtube"))
            assert any(find(dump(), t) for t in ("doesn't let it play", "can't be played", "Couldn't find this song")), "no song played and the app said nothing"
            note(rec, "YouTube refused every pick inside the app here; the app said so and pointed to Spotify/YouTube")

    @step("Make a song (instrumental) and play it; no 'Keep this song'")
    def make_song(rec):
        n = wait_for("Make a song", "Hear this message as music", timeout=4)
        tries = 0
        while not n and tries < 5:
            r.swipe_up()
            n = wait_for("Make a song", "Hear this message as music", timeout=2)
            tries += 1
        assert n, "no 'Make a song'"
        r.tap_node(n)
        # The style chip: opens Style (and Pace / Voice on servers that offer them).
        chip = wait_for("Choose the song's style", "Style:", timeout=6)
        assert chip, "no style chip under 'Make a song'"
        r.tap_node(chip)
        assert wait_for("Piano", exact=True, timeout=6), "style choices didn't open"
        styles = [s for s in ("Any", "Piano", "Rock", "Pop", "Romanian folk", "Electronic", "Jazz") if find(dump(), s, exact=True)]
        has_pace = bool(find(dump(), "Medium", exact=True))
        rec["shots"].append(shot("song-style-choices"))
        jazz = find(dump(), "Jazz", exact=True)
        if jazz:
            r.tap_node(jazz)
        tap("Done", exact=True, timeout=6)
        assert wait_for("Style: Jazz", timeout=6) or not jazz, "the chosen style didn't show on the chip"
        note(rec, f"style choices shown: {', '.join(styles)}; pace offered: {has_pace}; picked Jazz")
        tap("Create", exact=True, timeout=8)
        if wait_for("Sing it with words?", timeout=4):
            tap("No words", exact=True)
        made = wait_for("Pause the song", "Play the song", timeout=ai_wait + 90)
        rec["shots"].append(shot("song-made"))
        assert made, "song not made"
        p = find(dump(), "Play the song")
        if p:
            r.tap_node(p)
            time.sleep(1.5)
        rec["shots"].append(shot("made-song-playing"))
        assert find(dump(), "Pause the song"), "made song is not playing"
        for _ in range(2):
            assert not find(dump(), "Keep this song"), "'Keep this song' is shown"
            r.swipe_up()
        p = find(dump(), "Pause the song")
        if p:
            r.tap_node(p)

    @step("One song at a time: starting a pick stops the made song")
    def one_at_a_time(rec):
        p = find(dump(), "Play the song")
        for _ in range(3):
            if p:
                break
            r.swipe_down()
            p = find(dump(), "Play the song")
        assert p, "made song player not in view"
        r.tap_node(p)
        assert wait_for("Pause the song", timeout=5), "made song didn't start"
        pick = next((x for x in dump() if x.desc.startswith("Play ") and x.desc != "Play the song"), None)
        if pick is None:
            r.swipe_down()
            pick = next((x for x in dump() if x.desc.startswith("Play ") and x.desc != "Play the song"), None)
        assert pick, "no pick to start"
        r.tap_node(pick)
        time.sleep(3)
        rec["shots"].append(shot("pick-started-made-song-stopped"))
        c = find(dump(), "Close", exact=True)
        if c:
            r.tap_node(c)
        assert not find(dump(), "Pause the song"), "the made song kept playing after a pick started"
        note(rec, f"started {pick.desc}: the made song stopped by itself")

    @step("Make a song with words (sung)")
    def sung(rec):
        if not args.sung:
            note(rec, "skipped (run with sung=true)")
            return
        text = ("[12/12/26, 20:02] Riley: You promised you'd come to my mum's birthday and then cancelled an hour before. "
                "She asked about you all night and I had no answer.\n"
                "[12/12/26, 20:04] Riley: I'm not asking for much. Just show up when you say you will.")
        sh(f"am start -a android.intent.action.SEND -t text/plain --es android.intent.extra.TEXT "
           f"{r.shell_quote(text)} -n {r.ACTIVITY}")
        consent_if_asked()
        assert wait_for(*r.SUMMARY_MARKS, timeout=ai_wait), "no summary for Riley's message"
        sub = None
        for _ in range(5):
            sub = wait_for("AI-made from this message, instrumental", "AI-made from this message, with words", timeout=3)
            if sub:
                break
            r.swipe_up()
        assert sub, "no Make a song row"
        if "instrumental" in sub.label:
            r.tap_node(sub)
            assert wait_for("AI-made from this message, with words", timeout=6), "couldn't switch to words"
        tap("Create", exact=True)
        if wait_for("Sing it with words?", timeout=5):
            rec["shots"].append(shot("sing-with-words-consent"))
            tap("Sing it", exact=True)
        done = wait_for("Show the words", "Hide the words", timeout=ai_wait + 150)
        rec["shots"].append(shot("song-with-words"))
        assert done, "song with words not made"
        p = find(dump(), "Play the song")
        if p:
            r.tap_node(p)
            time.sleep(2)
        rec["shots"].append(shot("sung-song-playing"))
        p = find(dump(), "Pause the song")
        if p:
            r.tap_node(p)

    @step("After a song: a visible way back to all messages")
    def back_to_list(rec):
        n = wait_for("All messages", timeout=5, exact=True)
        assert n, "no back arrow ('All messages') with a message open"
        rec["shots"].append(shot("open-message-with-back-arrow"))
        r.tap_node(n)
        time.sleep(1.5)
        assert not find(dump(), "Calm me"), "the message didn't close"
        rec["shots"].append(shot("back-on-all-messages"))
        names = [n for n in ("Riley", "Alex", "Ava", "Jordan") if find(dump(), n, exact=True)]
        assert len(names) >= 2, "the other messages aren't in view"

    @step("See how my reply may come across, from under a message")
    def reply_vibe(rec):
        r.ensure_home()
        open_row("Jordan")
        n = None
        for _ in range(6):
            n = wait_for("See how my reply may come across", timeout=2)
            if n:
                break
            r.swipe_up()
        assert n, "no 'See how my reply may come across' under the message"
        r.tap_node(n)
        assert wait_for("Get the vibe", timeout=8), "the reply box didn't open"
        field = next((x for x in dump() if x.cls.endswith("EditText")), None)
        assert field, "no reply field"
        r.tap_node(field)
        r.type_text("I'm sorry I was on my phone all evening. I want to hear about your day, can we talk tomorrow morning?")
        r.back()
        tap("Get the vibe", exact=True)
        consent_if_asked()
        n = wait_for("You may come across", "Your message has feeling", timeout=ai_wait)
        rec["shots"].append(shot("reply-vibe"))
        assert n, "no reading of the reply"
        assert find(dump(), "Your message", exact=True), "the reply isn't titled 'Your message'"
        assert not find(dump(), "See how my reply may come across"), "the reply offers a reply-to-the-reply"
        note(rec, f"reply read: {n.label}")

    @step("Settings: no WhatsApp reading, explains share and paste")
    def settings(rec):
        r.ensure_home()
        tap("More", exact=True)
        tap("Settings", exact=True)
        assert wait_for("Bring in messages", timeout=5), "no 'Bring in messages' card"
        rec["shots"].append(shot("settings"))
        seen = []
        for i in range(3):
            seen += r.texts()
            r.swipe_up()
            rec["shots"].append(shot(f"settings-scroll-{i + 1}"))
        body = " ".join(seen)
        for bad in ("Automatic summaries", "Allow notification access", "What you play", "Connect WhatsApp"):
            assert bad not in body, f"Settings still shows '{bad}'"
        r.back()

    @step("Honey Test RO: Lăutărească styles under Style, make a la rece song")
    def ro_styles(rec):
        open_row("A message")
        n = None
        for _ in range(6):
            n = wait_for("Choose the song's style", "Style:", timeout=3)
            if n:
                break
            r.swipe_up()
        assert n, "no style chip under 'Make a song'"
        r.tap_node(n)
        assert wait_for("Lăutărească la rece", exact=True, timeout=10), "Lăutărească la rece not offered"
        shown = [t for t in ("Any", "Lăutărească la rece", "Lăutărească", "Oriental", "Doină", "Horă", "Romanian folk", "Piano")
                 if find(dump(), t, exact=True)]
        rec["shots"].append(shot("ro-style-choices"))
        note(rec, f"styles in view: {', '.join(shown)}; pace offered: {bool(find(dump(), 'Medium', exact=True))}")
        tap("Lăutărească la rece", exact=True)
        inst = find(dump(), "Instrumental", exact=True)
        if not inst:
            r.swipe_up()
            inst = find(dump(), "Instrumental", exact=True)
        if inst:
            r.tap_node(inst)
        tap("Done", exact=True, timeout=6)
        assert wait_for("Style: Lăutărească la rece", timeout=6), "the chip doesn't show the chosen style"
        tap("Create", exact=True, timeout=8)
        if wait_for("Sing it with words?", timeout=4):
            tap("No words", exact=True)
        made = wait_for("Pause the song", "Play the song", timeout=ai_wait + 90)
        rec["shots"].append(shot("ro-song-made"))
        assert made, "song not made"
        line = next((t for t in r.texts() if "BPM" in t), "")
        note(rec, f"made: {line}")
        assert "lăutărească la rece" in line, "the made song isn't lăutărească la rece"

    @step("Relaunch keeps the list (no crash)")
    def relaunch(rec):
        sh(f"am force-stop {PKG}")
        sh(f"am start -W -n {r.ACTIVITY}")
        assert wait_for("Messages", timeout=10, exact=True), "list not shown after relaunch"
        assert wait_for("Riley", "Alex", "Jordan", "A message", timeout=5), "history lost after relaunch"
        rec["shots"].append(shot("after-relaunch"))

    steps = (install, first_run, paste, ro_styles, relaunch) if args.ro else (
        install, first_run, paste, share_text, share_from_chat, share_sheet, export_en, screenshot, copy_handoff, picks,
        make_song, one_at_a_time, sung, back_to_list, reply_vibe, settings, relaunch)
    for fn in steps:
        try:
            fn()
        except SystemExit as e:
            print(f"Stopping: {e}", flush=True)
            break

    lines = ["# Honey Test (file-installed test app): emulator check, live server", ""]
    for rec in r.RESULTS:
        lines.append(f"- {'PASS' if rec['ok'] else 'FAIL'} {rec['step']} ({rec.get('seconds', 0)}s)")
        for n in rec["notes"]:
            lines.append(f"    - {n}")
        if rec.get("error"):
            lines.append(f"    - error: {rec['error']}")
        if rec.get("crash"):
            lines.append("    - CRASH (see logcat.txt)")
        for s in rec["shots"]:
            lines.append(f"    - screenshot: {s}")
    ok = sum(1 for x in r.RESULTS if x["ok"])
    lines.insert(1, f"\n{ok}/{len(r.RESULTS)} steps passed.\n")
    (r.OUT / "report.md").write_text("\n".join(lines) + "\n")
    (r.OUT / "ui-texts.log").write_text("\n".join(r.TEXT_LOG))
    (r.OUT / "logcat.txt").write_text(r.adb("logcat", "-d", timeout=120)[-400000:])
    print("\n".join(lines))
    return 0 if all(x["ok"] for x in r.RESULTS) else 1


if __name__ == "__main__":
    sys.exit(main())
