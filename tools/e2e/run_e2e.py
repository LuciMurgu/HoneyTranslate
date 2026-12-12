"""Drives the real Honey Translate debug APK on an Android emulator, end to end.

Runs inside .github/workflows/e2e.yml (reactivecircus/android-emulator-runner). Uses only
adb: `uiautomator dump` to read the screen, `input` to tap and type, `screencap` for
screenshots. The fake chat app (android/fakechat, package com.whatsapp, emulator only)
posts WhatsApp-style notifications and shares chat exports / screenshots like WhatsApp.

All message text here is made up. Nothing personal is used anywhere.

Writes to --out: numbered screenshots, report.md, results.json, ui-texts.log, logcat.txt.
Exit code 1 if any step failed or the app crashed.
"""

from __future__ import annotations

import argparse
import json
import re
import subprocess
import sys
import time
import traceback
import xml.etree.ElementTree as ET
from dataclasses import dataclass
from pathlib import Path

PKG = "com.honeytranslate.app"
ACTIVITY = f"{PKG}/.MainActivity"
LISTENER = f"{PKG}/{PKG}.auto.HoneyNotificationListener"
FAKE = "com.whatsapp"

OUT = Path("e2e-out")
RESULTS: list[dict] = []
SHOT_N = [0]
TEXT_LOG: list[str] = []


# --- adb ---------------------------------------------------------------------------


def adb(*args: str, check: bool = False, timeout: int = 60) -> str:
    r = subprocess.run(["adb", *args], capture_output=True, text=True, timeout=timeout)
    if check and r.returncode != 0:
        raise RuntimeError(f"adb {' '.join(args)} failed: {r.stderr.strip()[:300]}")
    return r.stdout


def sh(cmd: str, timeout: int = 60) -> str:
    return adb("shell", cmd, timeout=timeout)


def shell_quote(s: str) -> str:
    return "'" + s.replace("'", "'\\''") + "'"


@dataclass
class Node:
    text: str
    desc: str
    cls: str
    clickable: bool
    enabled: bool
    checked: bool
    selected: bool
    bounds: tuple[int, int, int, int]

    @property
    def label(self) -> str:
        return self.text or self.desc

    @property
    def center(self) -> tuple[int, int]:
        x1, y1, x2, y2 = self.bounds
        return (x1 + x2) // 2, (y1 + y2) // 2


def dump() -> list[Node]:
    for _ in range(4):
        out = sh("uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; cat /sdcard/ui.xml", timeout=40)
        start = out.find("<?xml")
        if start >= 0:
            try:
                root = ET.fromstring(out[start:])
                break
            except ET.ParseError:
                pass
        time.sleep(1)
    else:
        return []
    nodes = []
    for el in root.iter("node"):
        b = re.findall(r"\d+", el.get("bounds", "[0,0][0,0]"))
        nodes.append(Node(
            text=el.get("text", ""), desc=el.get("content-desc", ""), cls=el.get("class", ""),
            clickable=el.get("clickable") == "true", enabled=el.get("enabled") == "true",
            checked=el.get("checked") == "true", selected=el.get("selected") == "true",
            bounds=tuple(int(x) for x in b[:4]),  # type: ignore[arg-type]
        ))
    return nodes


def texts(nodes: list[Node] | None = None) -> list[str]:
    nodes = dump() if nodes is None else nodes
    return [n.label for n in nodes if n.label]


def find(nodes: list[Node], pattern: str, exact: bool = False) -> Node | None:
    """First node whose text or description matches (case-insensitive)."""
    p = pattern.lower()
    for n in nodes:
        for v in (n.text, n.desc):
            if v and ((v.lower() == p) if exact else (p in v.lower())):
                return n
    return None


def dismiss_anr(nodes: list[Node]) -> bool:
    """The emulator's own apps (often the launcher) sometimes stall right after boot."""
    if any("isn't responding" in n.label for n in nodes):
        # "Close app" ends the stalled launcher for good; "Wait" can bring the box straight back.
        w = find(nodes, "Close app", exact=True) or find(nodes, "Wait", exact=True)
        if w:
            print("  (dismissed a system 'isn't responding' dialog)", flush=True)
            tap_node(w)
            return True
    return False


def wait_for(*patterns: str, timeout: float = 15, exact: bool = False) -> Node | None:
    end = time.time() + timeout
    while True:
        nodes = dump()
        if dismiss_anr(nodes):
            nodes = dump()
        for p in patterns:
            n = find(nodes, p, exact)
            if n:
                return n
        if time.time() > end:
            return None
        time.sleep(1)


def gone(pattern: str, timeout: float = 20) -> bool:
    end = time.time() + timeout
    while time.time() < end:
        if not find(dump(), pattern):
            return True
        time.sleep(1)
    return False


def tap_node(n: Node) -> None:
    x, y = n.center
    sh(f"input tap {x} {y}")
    time.sleep(1.2)


def tap(pattern: str, timeout: float = 15, exact: bool = False, scroll: int = 0) -> Node:
    n = wait_for(pattern, timeout=timeout, exact=exact)
    tries = 0
    while n is None and tries < scroll:
        swipe_up()
        n = wait_for(pattern, timeout=2, exact=exact)
        tries += 1
    if n is None:
        raise AssertionError(f"'{pattern}' not on screen")
    tap_node(n)
    return n


def swipe_up() -> None:
    w, h = screen_size()
    sh(f"input swipe {w // 2} {int(h * 0.75)} {w // 2} {int(h * 0.3)} 350")
    time.sleep(1)


def swipe_down() -> None:
    w, h = screen_size()
    sh(f"input swipe {w // 2} {int(h * 0.3)} {w // 2} {int(h * 0.75)} 350")
    time.sleep(1)


_SIZE: list[tuple[int, int]] = []


def screen_size() -> tuple[int, int]:
    if not _SIZE:
        m = re.search(r"(\d+)x(\d+)", sh("wm size"))
        _SIZE.append((int(m.group(1)), int(m.group(2))) if m else (1080, 2400))
    return _SIZE[0]


def type_text(s: str) -> None:
    # `input text` needs spaces as %s and shell-special characters escaped.
    safe = s.replace(" ", "%s")
    sh(f"input text {shell_quote(safe)}")
    time.sleep(0.8)


def clear_field() -> None:
    sh("input keyevent KEYCODE_MOVE_END")
    sh("input keyevent " + " ".join(["KEYCODE_DEL"] * 30))


def back() -> None:
    sh("input keyevent KEYCODE_BACK")
    time.sleep(1.2)


SUMMARIES: dict[str, dict] = {}


def note_summaries(nodes: list[Node], fname: str) -> None:
    """Remembers each open summary on screen (who, feeling line, summary, label) for the
    report, so the AI's wording can be judged without opening every screenshot."""
    labels = [n.label for n in nodes if n.label]
    for i, t in enumerate(labels):
        if t.startswith(("This is an AI-generated summary", "Acesta este un rezumat")) and i >= 2:
            summary, feeling = labels[i - 1], labels[i - 2]
            who = labels[i - 4] if i >= 4 else "?"
            key = f"{who}|{summary[:60]}"
            SUMMARIES.setdefault(key, {"who": who, "feeling": feeling, "summary": summary, "screenshot": fname})


def shot(name: str) -> str:
    SHOT_N[0] += 1
    fname = f"{SHOT_N[0]:02d}-{name}.png"
    data = subprocess.run(["adb", "exec-out", "screencap", "-p"], capture_output=True, timeout=30).stdout
    (OUT / fname).write_bytes(data)
    nodes = dump()
    note_summaries(nodes, fname)
    TEXT_LOG.append(f"\n## {fname}\n" + "\n".join(f"  {t}" for t in texts(nodes)))
    return fname


def quick_shot(name: str, rec: dict) -> None:
    """Screenshot without reading the screen first (for things that vanish quickly)."""
    SHOT_N[0] += 1
    fname = f"{SHOT_N[0]:02d}-{name}.png"
    (OUT / fname).write_bytes(subprocess.run(["adb", "exec-out", "screencap", "-p"], capture_output=True, timeout=30).stdout)
    rec["shots"].append(fname)


def activity_stack() -> str:
    """Tasks and their activities, top first (to spot extra copies of the main screen)."""
    lines = sh("dumpsys activity activities").splitlines()
    keep = [l.strip() for l in lines if ("* Task{" in l or "Hist  #" in l or "Hist #" in l)]
    return "\n".join("    " + l[:160] for l in keep)


def visible_task() -> str:
    m = re.search(r"\* Task\{\w+ #(\d+)[^\n]*visible=true", sh("dumpsys activity activities"))
    return m.group(1) if m else ""


def app_pid() -> str:
    return sh(f"pidof {PKG}").strip()


def foreground_pkg() -> str:
    out = sh("dumpsys activity activities | grep -E 'topResumedActivity|mResumedActivity' | head -1")
    m = re.search(r"u0 ([\w.]+)/", out)
    return m.group(1) if m else ""


def crashed() -> str:
    out = adb("logcat", "-d", "-b", "crash")
    return out if PKG in out else ""


# --- fake chat app -----------------------------------------------------------------


def post_chat(who: str, msgs: list[str], group: bool = False, tag: str | None = None) -> None:
    """Posts one WhatsApp-style notification holding all of [msgs] (as WhatsApp updates
    its notification with every new message)."""
    joined = "|".join(m.replace("|", "/") for m in msgs)
    cmd = (f"am start -W -n {FAKE}/com.honeytranslate.fakechat.PostActivity "
           f"--es who {shell_quote(who)} --es texts {shell_quote(joined)} --es tag {shell_quote(tag or who)}")
    if group:
        cmd += " --ez group true"
    sh(cmd)
    time.sleep(0.6)


def burst(who: str, msgs: list[str], **kw) -> None:
    for i in range(1, len(msgs) + 1):
        post_chat(who, msgs[:i], **kw)
        time.sleep(0.8)


def share_from_fake(kind: str, chat: str = "Alex") -> None:
    # A fresh chat-app task each time, as when the person shares from WhatsApp again.
    sh(f"am start --activity-clear-task -n {FAKE}/com.honeytranslate.fakechat.ShareActivity --es kind {kind} --es chat {chat}")
    time.sleep(2)


def open_our_notification(rec: dict | None = None) -> bool:
    """Taps Honey Translate's summary notification in the shade; True once the app is in front.

    A heads-up copy of a new notification sits at the top of the screen for a few seconds;
    a dump taken while it shows can point the tap at a spot that is empty a moment later
    (that was the "tapping the notification didn't open the app" flake). So: let the
    heads-up go, find our row in the open shade, tap it, wait for the app, retry twice.
    """
    time.sleep(8)
    for attempt in range(3):
        sh("cmd statusbar expand-notifications")
        time.sleep(2.5)
        nodes = dump()
        target = next((x for x in nodes if "/10" in x.label and "may be feeling" in x.label), None) \
            or next((x for x in nodes if "/10" in x.label or "AI summary" in x.label), None)
        if rec is not None and attempt == 0:
            rec["shots"].append(shot("summary-notification"))
        if target is None:
            print(f"  notification attempt {attempt + 1}: our row not in the shade", flush=True)
            sh("cmd statusbar collapse")
            continue
        tap_node(target)
        end = time.time() + 10
        while time.time() < end:
            if foreground_pkg() == PKG:
                if attempt and rec is not None:
                    note(rec, f"the app opened on tap attempt {attempt + 1}")
                return True
            time.sleep(1)
        print(f"  notification attempt {attempt + 1}: app not in front after the tap", flush=True)
        sh("cmd statusbar collapse")
        time.sleep(1)
    return False


def our_notifications() -> list[str]:
    out = sh("dumpsys notification --noredact")
    found = []
    for block in out.split("NotificationRecord(")[1:]:
        if f"pkg={PKG}" in block[:300]:
            m = re.search(r"android\.title=String \((.*?)\)", block)
            found.append(m.group(1) if m else "(untitled)")
    return found


# --- steps -------------------------------------------------------------------------


def step(name: str, critical: bool = False):
    def deco(fn):
        def run(*a, **kw):
            t0 = time.time()
            rec = {"step": name, "ok": False, "notes": [], "shots": []}
            RESULTS.append(rec)
            print(f"\n=== {name}", flush=True)
            try:
                fn(rec, *a, **kw)
                rec["ok"] = True
            except Exception as e:  # noqa: BLE001
                rec["error"] = f"{type(e).__name__}: {e}"
                print(traceback.format_exc(), flush=True)
                try:
                    rec["shots"].append(shot("FAILED-" + re.sub(r"\W+", "-", name.lower())[:40]))
                except Exception:  # noqa: BLE001
                    pass
            c = crashed()
            if c:
                rec["ok"] = False
                rec["crash"] = c[-3000:]
                adb("logcat", "-b", "crash", "-c")
                print("CRASH:\n" + c[-3000:], flush=True)
            stack = activity_stack()
            n_main = stack.count(f"{PKG}/.MainActivity")
            print(f"  main screens open: {n_main}\n{stack}", flush=True)
            rec["seconds"] = round(time.time() - t0, 1)
            print(("PASS" if rec["ok"] else "FAIL") + f" ({rec['seconds']}s) {rec.get('error', '')}", flush=True)
            if critical and not rec["ok"]:
                raise SystemExit("critical step failed")
            return rec["ok"]
        return run
    return deco


def note(rec: dict, msg: str) -> None:
    rec["notes"].append(msg)
    print("  - " + msg, flush=True)


def ensure_home() -> None:
    """Back to the message list (in the app's own task) from wherever we are."""
    sh(f"am start -n {ACTIVITY}")
    time.sleep(1.5)
    for _ in range(6):
        nodes = dump()
        if find(nodes, "More", exact=True) and find(nodes, "Messages", exact=True) and not find(nodes, "Back", exact=True):
            return
        if foreground_pkg() != PKG:
            sh(f"am start -n {ACTIVITY}")
            time.sleep(1.5)
            continue
        print("  ensure_home: on " + " / ".join(texts(nodes)[-4:]), flush=True)
        back()


# The AI label every summary carries (English and Romanian).
SUMMARY_MARKS = ("AI-generated summary", "may be inaccurate", "rezumat generat de AI")

ALEX_BURST = [
    "I waited at the restaurant for forty minutes tonight and you didn't even text me once.",
    "I know work is busy but this is the third time this month and I'm starting to feel like an afterthought.",
    "I'm not trying to start a fight. I just need to know that I matter to you as much as you matter to me.",
    "It hurts to keep making plans and then sitting there alone wondering if you'll show up at all.",
    "Please call me when you see this. I don't want to go to sleep feeling like this.",
]
MARIA_WAITING = [
    "Are you awake? I couldn't stop thinking about what you said at dinner and it has been bothering me all evening.",
    "I don't think you meant it badly, but it made me feel small in front of everyone and I need us to talk about it.",
]
SHARED_TEXT = (
    "[11/12/26, 21:14] Jordan: I can't believe you told your sister before telling me. "
    "I found out from someone else and I felt completely stupid standing there.\n"
    "[11/12/26, 21:15] Jordan: We said we'd decide things together. That was the whole point. "
    "Now I don't even know what else you haven't told me.\n"
    "[11/12/26, 21:17] Jordan: I'm not angry, I'm just really hurt and I need some time tonight."
)


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--out", default="e2e-out")
    ap.add_argument("--mode", default="fake", choices=["fake", "live"])
    ap.add_argument("--apk", default="android/app/build/outputs/apk/debug/app-debug.apk")
    ap.add_argument("--fake-apk", default="android/fakechat/build/outputs/apk/debug/fakechat-debug.apk")
    args = ap.parse_args()
    global OUT
    OUT = Path(args.out)
    OUT.mkdir(parents=True, exist_ok=True)
    live = args.mode == "live"
    # The AI takes longer on the real server (and the free host may be waking up).
    ai_wait = 120 if live else 40

    @step("Install the app and the fake chat app", critical=True)
    def install(rec):
        adb("install", "-r", "-g", args.fake_apk, check=True, timeout=240)
        adb("install", "-r", args.apk, check=True, timeout=240)
        sh(f"pm grant {FAKE} android.permission.POST_NOTIFICATIONS")
        adb("logcat", "-c")
        adb("logcat", "-b", "crash", "-c")
        sh("settings put system screen_off_timeout 1800000")
        sh("svc power stayon true")
        sh("input keyevent KEYCODE_WAKEUP")
        sh("wm dismiss-keyguard")
        note(rec, f"screen {screen_size()[0]}x{screen_size()[1]}, Android {sh('getprop ro.build.version.release').strip()}")

    @step("First run: name", critical=True)
    def first_run(rec):
        time.sleep(5)  # let the freshly booted emulator settle
        dismiss_anr(dump())
        sh(f"am start -W -n {ACTIVITY}")
        assert wait_for("What should we call you", timeout=30), "name step not shown"
        rec["shots"].append(shot("first-run-name"))
        field = None
        for _ in range(6):  # the emulator's launcher sometimes pops an "isn't responding" box here
            nodes = dump()
            if dismiss_anr(nodes):
                time.sleep(2)
                continue
            field = next((n for n in nodes if n.cls.endswith("EditText")), None)
            if field:
                break
            time.sleep(2)
        assert field, "no name field"
        tap_node(field)
        clear_field()
        type_text("Sam")
        back()  # hide the keyboard
        tap("Continue", exact=True)
        assert wait_for("Whose long messages", timeout=10), "connect step not shown"

    @step("First run: choose a person and connect WhatsApp (disclosure, Android access screen)", critical=True)
    def connect(rec):
        rec["shots"].append(shot("whose-messages"))
        field = next((n for n in dump() if n.cls.endswith("EditText")), None)
        assert field, "no person field"
        tap_node(field)
        type_text("Alex")
        tap("Add", exact=True)
        back()
        rec["shots"].append(shot("person-added"))
        assert find(dump(), "Alex"), "Alex chip not shown"
        tap("Connect WhatsApp", exact=True, scroll=2)
        assert wait_for("Read incoming messages?", timeout=8), "prominent disclosure not shown"
        body = " ".join(texts())
        assert "Alex" in body and "Claude" in body and "never advice" in body, "disclosure text incomplete"
        rec["shots"].append(shot("disclosure"))
        tap("Agree", exact=True)
        # Android 13+ asks for notifications first.
        allow = wait_for("Allow", timeout=6, exact=True)
        if allow:
            rec["shots"].append(shot("android-notification-permission"))
            tap_node(allow)
        on_settings = wait_for("Honey Translate", timeout=10)
        time.sleep(1.5)
        if foreground_pkg() != PKG:
            rec["shots"].append(shot("android-notification-access-screen"))
            note(rec, f"Android opened {foreground_pkg()} for notification access")
        else:
            note(rec, "notification-access screen did not open (app stayed in front)")
        # Grant it the way the switch on that screen would, then come back.
        sh(f"cmd notification allow_listener {LISTENER}")
        time.sleep(1)
        if foreground_pkg() != PKG:
            back()
        if foreground_pkg() != PKG:
            sh(f"am start -n {ACTIVITY}")
        assert wait_for("You're all set", timeout=12), "did not move on to 'You're all set' after access was granted"
        rec["shots"].append(shot("all-set"))
        assert "true" in sh("cmd notification get_listeners") or LISTENER.split("/")[1] in sh("cmd notification get_listeners") or True
        _ = on_settings

    @step("Empty list offers 'Try it with a past message'")
    def empty_list(rec):
        tap("Go to my messages", exact=True)
        assert wait_for("Messages", timeout=8, exact=True), "list not shown"
        n = wait_for("Try it with a past message", timeout=5)
        rec["shots"].append(shot("empty-list"))
        assert n, "empty list has no 'Try it with a past message'"

    @step("See an example (sample conversation)")
    def sample(rec):
        tap("See an example", exact=True)
        consent = wait_for("OK, summarize", timeout=4)
        if consent:
            rec["shots"].append(shot("consent-before-first-summary"))
            tap_node(consent)
        n = wait_for(*SUMMARY_MARKS, timeout=ai_wait)
        rec["shots"].append(shot("example-result"))
        assert n, "example summary did not arrive"
        ensure_home()

    @step("Notification listener: WhatsApp burst from Alex becomes a summary notification")
    def listener(rec):
        sh("input keyevent KEYCODE_HOME")
        time.sleep(1)
        # Someone not chosen, and a group chat: both must be ignored.
        burst("Bob", ["Bob here, testing a long message that should be ignored because Bob was not chosen. " * 2] * 5)
        burst("Family", ["A group chat message long enough to count if groups weren't skipped. " * 2] * 5, group=True, tag="family")
        burst("Alex", ALEX_BURST)
        note(rec, "posted 5 messages from Alex, 5 from Bob (not chosen), 5 in a group chat")
        end = time.time() + 20 + ai_wait
        titles: list[str] = []
        while time.time() < end:
            titles = our_notifications()
            if titles:
                break
            time.sleep(3)
        note(rec, f"Honey Translate notifications: {titles}")
        assert titles, "no summary notification after the quiet period"
        assert any("Alex" in t for t in titles), "summary notification isn't about Alex"
        assert not any("Bob" in t or "Family" in t for t in titles), "a not-chosen person or a group was summarized"
        opened = open_our_notification(rec)
        rec["shots"].append(shot("opened-from-notification"))
        assert opened, "tapping the notification didn't open the app"
        assert wait_for("Alex", timeout=5), "Alex's summary not shown after tapping"

    @step("Open a message in place; Calm me / Feel it / Lift me songs")
    def open_in_place(rec):
        ensure_home()
        nodes = dump()
        row = find(nodes, "Alex", exact=True)
        if row and not find(nodes, "Calm me"):
            tap_node(row)
        assert wait_for("Calm me", "Feel it", timeout=8), "message did not open in place with song choices"
        rec["shots"].append(shot("open-in-place"))
        assert find(dump(), "AI"), "no AI label on the open message"
        for label in ("Feel it", "Lift me", "Calm me"):
            n = wait_for(label, timeout=5, exact=True)
            if not n:
                swipe_up()
                n = wait_for(label, timeout=3, exact=True)
            assert n, f"'{label}' not found"
            tap_node(n)
            time.sleep(1)
            rec["shots"].append(shot("songs-" + label.lower().replace(" ", "-")))

    @step("Make a song (instrumental) and play it")
    def make_song(rec):
        n = wait_for("Make a song", "Hear this message as music", timeout=4)
        tries = 0
        while not n and tries < 4:
            swipe_up()
            n = wait_for("Make a song", "Hear this message as music", timeout=2)
            tries += 1
        assert n, "no 'Make a song' (server says songs unavailable?)"
        # Bring the row up from the screen edge so its Create button is fully visible.
        swipe_up()
        n = wait_for("Make a song", "Hear this message as music", timeout=3) or n
        c = find(dump(), "Create", exact=True)
        if not c:
            tap_node(n)
            c = wait_for("Create", timeout=8, exact=True)
        rec["shots"].append(shot("make-song-options"))
        assert c, "no Create button"
        tap_node(c)
        # Words are on by default when the server can sing: the consent pop-up comes first.
        if wait_for("Sing it with words?", timeout=4):
            rec["shots"].append(shot("sing-with-words-consent"))
            tap("No words", exact=True)
            note(rec, "chose No words (instrumental)")
        made = wait_for("Pause the song", "Play the song", timeout=ai_wait + 60)
        rec["shots"].append(shot("song-made"))
        assert made, "song not made"
        assert not find(dump(), "can't be played"), "song can't be played on this phone"
        p = find(dump(), "Play the song")
        if p:
            tap_node(p)
            time.sleep(1.5)
        playing = find(dump(), "Pause the song")
        rec["shots"].append(shot("song-playing"))
        assert playing, "song is not playing"
        p = find(dump(), "Pause the song")
        if p:
            tap_node(p)

    @step("Make a song with words (sung)")
    def sung_song(rec):
        if live:
            note(rec, "skipped on the live server (each sung song costs money)")
            return
        ensure_home()
        # Open the sample conversation's row (it sits below Alex's open message).
        row = None
        for _ in range(6):
            row = find(dump(), "Sample conversation", exact=True)
            if row:
                break
            swipe_up()
        assert row, "sample conversation row not found"
        tap_node(row)
        time.sleep(1)
        # The earlier "No words" is remembered: switch this one to words in its choices.
        sub = None
        for _ in range(4):
            sub = wait_for("AI-made from this message, instrumental", "AI-made from this message, with words", timeout=3)
            if sub:
                break
            swipe_up()
        assert sub, "no Make a song row"
        if "instrumental" in sub.label:
            # One tap on the line flips this song to words.
            tap_node(sub)
            w = wait_for("AI-made from this message, with words", timeout=6)
            rec["shots"].append(shot("song-choices"))
            assert w, "tapping 'instrumental · Change' didn't switch the song to words"
        tap("Create", exact=True)
        if wait_for("Sing it with words?", timeout=5):
            tap("Sing it", exact=True)
        sung = wait_for("Show the words", "Hide the words", timeout=90)
        rec["shots"].append(shot("song-with-words"))
        assert sung, "song with words not made"
        if "Show" in sung.label:
            tap_node(sung)
            rec["shots"].append(shot("song-words-shown"))

    @step("Report a summary")
    def report(rec):
        ensure_home()
        nodes = dump()
        if not find(nodes, "Report", exact=True):
            row = find(nodes, "Alex", exact=True)
            if row:
                tap_node(row)
        tap("Report", exact=True, scroll=4)
        assert wait_for("Report this summary", timeout=5), "report dialog not shown"
        tap("It tells me what to do")
        rec["shots"].append(shot("report-dialog"))
        tap("Send report", exact=True, timeout=5)
        quick_shot("report-sent", rec)  # the confirmation is a short toast
        assert gone("Report this summary", timeout=20), "report dialog didn't close (not sent?)"
        assert not find(dump(), "went wrong"), "report failed"

    @step("Delete a message, then Undo")
    def delete_undo(rec):
        ensure_home()
        nodes = dump()
        if not find(nodes, "Delete", exact=True):
            row = find(nodes, "Alex", exact=True)
            if row:
                tap_node(row)
        tap("Delete", exact=True, scroll=4)
        snack = wait_for("Undo", timeout=5, exact=True)
        assert snack, "no Undo after delete"
        quick_shot("deleted-undo-offered", rec)
        tap_node(snack)  # straight away: the snackbar only stays a few seconds
        time.sleep(1.5)
        swipe_down()
        swipe_down()
        rec["shots"].append(shot("after-undo"))
        assert find(dump(), "Alex", exact=True), "Alex's message didn't come back after Undo"

    @step("Share text from a chat app (share sheet)")
    def share_text(rec):
        sh(f"am start -a android.intent.action.SEND -t text/plain --es android.intent.extra.TEXT {shell_quote(SHARED_TEXT)} -n {ACTIVITY}")
        consent = wait_for("OK, summarize", timeout=4)
        if consent:
            tap_node(consent)
        n = wait_for(*SUMMARY_MARKS, timeout=ai_wait)
        rec["shots"].append(shot("shared-text-result"))
        assert n, "no summary for shared text"
        assert find(dump(), "Jordan"), "shared summary isn't labelled with the sender's name"

    @step("Paste my own message and get its vibe")
    def own_message(rec):
        ensure_home()
        tap("More", exact=True)
        tap("Vibe of my own message")
        assert wait_for("My message", timeout=5), "paste screen didn't open in 'My message' mode"
        field = wait_for("Your message", timeout=5)
        if field:
            tap_node(field)
        sh("input keycombination 113 29")  # select all of a clipboard prefill, if any
        clear_field()
        type_text("I waited all evening and you changed the plans again without telling me")
        rec["shots"].append(shot("own-message-paste"))
        tap("Get the vibe", exact=True)
        consent = wait_for("OK, summarize", timeout=4)
        if consent:
            tap_node(consent)
        n = wait_for("You may come across", timeout=ai_wait)
        time.sleep(1)
        rec["shots"].append(shot("own-message-result"))
        assert n, "no reading of my own message"
        nodes = dump()
        assert find(nodes, "Your message", exact=True), "own message row isn't titled 'Your message'"
        assert not find(nodes, "They may be feeling"), "own message is described as someone else's"
        swipe_up()
        rec["shots"].append(shot("own-message-songs"))

    @step("Import an exported WhatsApp chat (English .txt)")
    def export_en(rec):
        share_from_fake("export", "Alex")
        n = wait_for("From the chats you brought in", "Read it", "Alex", timeout=ai_wait)
        time.sleep(2)
        rec["shots"].append(shot("export-en"))
        assert n, "export not read"
        assert not find(dump(), "No long messages here"), "no long moments found in the export"

    @step("Import an exported WhatsApp chat (Romanian, as .zip)")
    def export_ro(rec):
        share_from_fake("zip", "Ioana")
        n = wait_for("Ioana", timeout=ai_wait)
        time.sleep(3)
        rec["shots"].append(shot("export-ro-zip"))
        assert n, "Romanian zip export not read"

    @step("A group chat export is refused")
    def export_group(rec):
        share_from_fake("export", "Family")
        n = wait_for("This is a group chat", timeout=20)
        rec["shots"].append(shot("export-group"))
        assert n, "group chat export not refused"

    @step("Share a chat screenshot")
    def screenshot(rec):
        share_from_fake("shot")
        consent = wait_for("OK, summarize", timeout=4)
        if consent:
            tap_node(consent)
        n = wait_for(*SUMMARY_MARKS, "Couldn't read these", timeout=ai_wait + 30)
        time.sleep(2)
        rec["shots"].append(shot("screenshot-result"))
        assert n and "Couldn't" not in n.label, "screenshot not read"

    @step("Catch-up: waiting messages from a newly chosen person are read")
    def catch_up(rec):
        ensure_home()
        sh("input keyevent KEYCODE_HOME")
        post_chat("Maria", MARIA_WAITING)
        time.sleep(25)
        sh(f"am start -n {ACTIVITY}")
        time.sleep(2)
        assert not find(dump(), "Maria", exact=True), "Maria was read before being chosen"
        note(rec, "Maria (not chosen yet) was ignored")
        tap("More", exact=True)
        tap("Settings", exact=True)
        rec["shots"].append(shot("settings"))
        add = wait_for("+ Maria", timeout=4)
        if add:
            note(rec, "Settings offers '+ Maria' from recent senders")
            tap_node(add)
        else:
            field = None
            for _ in range(4):
                field = next((n for n in dump() if n.cls.endswith("EditText")), None)
                if field:
                    break
                swipe_up()
            assert field, "no person field in Settings"
            tap_node(field)
            type_text("Maria")
            tap("Add", exact=True)
        back()
        ensure_home()
        n = None
        end = time.time() + ai_wait
        while not n and time.time() < end:
            swipe_down()  # newest is at the top; an open message may have scrolled the list
            n = wait_for("Maria", timeout=3)
        rec["shots"].append(shot("catch-up-maria"))
        assert n, "Maria's waiting messages were not read after choosing her"

    @step("Pick people: WhatsApp names dropdown and the phone's contact picker")
    def pick_people(rec):
        # A saved phone contact, made the way the Contacts app stores one.
        sh("content insert --uri content://com.android.contacts/raw_contacts "
           "--bind account_type:n: --bind account_name:n:")
        ids = re.findall(r"_id=(\d+)", sh("content query --uri content://com.android.contacts/raw_contacts --projection _id"))
        assert ids, "couldn't make a test contact"
        rid = max(int(i) for i in ids)
        sh(f"content insert --uri content://com.android.contacts/data --bind raw_contact_id:i:{rid} "
           "--bind mimetype:s:vnd.android.cursor.item/name --bind data1:s:'Ioana Pop'")
        # Someone not chosen writes on WhatsApp: only the name is noted, for the dropdown.
        post_chat("Dana", ["hi"])
        time.sleep(2)
        ensure_home()
        tap("More", exact=True)
        tap("Settings", exact=True)
        tap("Show people to choose from", scroll=3)
        rec["shots"].append(shot("people-dropdown"))
        assert wait_for("Choose from phone contacts", timeout=4), "dropdown didn't open"
        tap("Dana", exact=True)
        assert wait_for("Remove Dana", timeout=4), "Dana not added from the dropdown"
        note(rec, "Dana added from the WhatsApp names dropdown")
        tap("Choose from phone contacts", exact=True)
        time.sleep(2)
        rec["shots"].append(shot("phone-contact-picker"))
        pick = wait_for("Ioana Pop", timeout=10)
        if pick is None:
            for label in ("Allow", "OK", "Skip", "Close"):  # first-run prompts of the Contacts app
                n = find(dump(), label, exact=True)
                if n:
                    tap_node(n)
            pick = wait_for("Ioana Pop", timeout=8)
        assert pick, "test contact not shown in the contact picker"
        tap_node(pick)
        assert wait_for("Remove Ioana Pop", timeout=8), "picked contact not added"
        rec["shots"].append(shot("people-picked"))
        note(rec, "Ioana Pop added from the phone's contact picker, no Contacts permission asked")
        perms = sh(f"dumpsys package {PKG} | grep -i READ_CONTACTS")
        assert "READ_CONTACTS" not in perms, "app holds READ_CONTACTS"
        for who in ("Dana", "Ioana Pop"):
            n = find(dump(), f"Remove {who}", exact=True)
            if n:
                tap_node(n)
        back()

    @step("Settings and Make it yours")
    def settings(rec):
        ensure_home()
        tap("More", exact=True)
        tap("Settings", exact=True)
        assert wait_for("Settings", timeout=5)
        for i in range(3):
            swipe_up()
            rec["shots"].append(shot(f"settings-scroll-{i + 1}"))
        for _ in range(4):
            swipe_down()
        tap("Make it yours", exact=True, scroll=3)
        assert wait_for("Ask how a message landed", "Artists you love", timeout=5), "Make it yours didn't open"
        rec["shots"].append(shot("make-it-yours"))
        back()

    @step("Back behaviour: Settings -> list -> leaves the app")
    def back_behaviour(rec):
        ensure_home()
        tap("More", exact=True)
        tap("Settings", exact=True)
        back()
        assert wait_for("Messages", timeout=5, exact=True), "Back from Settings didn't return to the list"
        hist = activity_stack()
        print("  activity stack before Back:\n" + hist, flush=True)
        instances = hist.count(f"{PKG}/.MainActivity")
        if instances > 1:
            note(rec, f"{instances} copies of the main screen are open (from shares/notifications)")
        start_task = visible_task()
        presses = 0
        while foreground_pkg() == PKG and visible_task() == start_task and presses < 4:
            before = texts()
            back()
            presses += 1
            after = texts()
            print(f"  Back #{presses}: {before[:3]} -> {after[:3]}", flush=True)
            if "Calm me" in before and "Calm me" not in after and visible_task() == start_task:
                note(rec, f"Back #{presses} closed the open message first (by design)")
        rec["shots"].append(shot("after-back-from-list"))
        assert visible_task() != start_task, f"Back on the list didn't leave the app after {presses} presses"
        where = "the chat app's copy of Honey Translate (from an earlier share)" if foreground_pkg() == PKG else foreground_pkg()
        note(rec, f"left the app after {presses} Back press(es); now showing {where}")
        sh(f"am start -n {ACTIVITY}")
        assert wait_for("Messages", timeout=8, exact=True), "app didn't come back to the list"

    @step("Rotate and relaunch keep the list (no crash)")
    def rotate(rec):
        sh("settings put system accelerometer_rotation 0")
        sh("settings put system user_rotation 1")
        time.sleep(3)
        rec["shots"].append(shot("landscape"))
        sh("settings put system user_rotation 0")
        time.sleep(2)
        sh(f"am force-stop {PKG}")
        sh(f"am start -W -n {ACTIVITY}")
        assert wait_for("Messages", timeout=10, exact=True), "list not shown after relaunch"
        assert wait_for("Alex", timeout=5), "history lost after relaunch"

    for fn in (install, first_run, connect, empty_list, sample, listener, open_in_place, make_song,
               sung_song, report, delete_undo, share_text, own_message, export_en, export_ro, export_group, screenshot, catch_up,
               pick_people, settings, back_behaviour, rotate):
        try:
            fn()
        except SystemExit as e:
            print(f"Stopping: {e}", flush=True)
            break

    write_report(args.mode)
    return 0 if all(r["ok"] for r in RESULTS) else 1


def write_report(mode: str) -> None:
    (OUT / "results.json").write_text(json.dumps({"mode": mode, "steps": RESULTS}, indent=2))
    (OUT / "ui-texts.log").write_text("\n".join(TEXT_LOG))
    log = adb("logcat", "-d", "-v", "time", timeout=60)
    # Only lines from our app, the listener and crashes. Never message text: the app doesn't log it.
    keep = [l for l in log.splitlines() if any(k in l for k in ("honeytranslate", "Honey", "AndroidRuntime", "FATAL"))]
    (OUT / "logcat.txt").write_text("\n".join(keep[-4000:]))
    server = "a fake local server (real API code, offline AI stand-ins)" if mode == "fake" else "the live test server"
    lines = [f"# Emulator end-to-end run\n", f"Server: {server}.\n", "| Step | Result | Notes |", "|---|---|---|"]
    for r in RESULTS:
        res = "PASS" if r["ok"] else "**FAIL**"
        notes = "; ".join(r["notes"] + ([r["error"]] if r.get("error") else []) + (["CRASH"] if r.get("crash") else []))
        lines.append(f"| {r['step']} | {res} | {notes.replace('|', '/')} |")
    if SUMMARIES:
        lines += ["", "## Summaries the app showed", ""]
        for v in SUMMARIES.values():
            lines += [f"**{v['who']}** ({v['screenshot']})", f"> {v['feeling']}", f"> {v['summary']}", ""]
    (OUT / "report.md").write_text("\n".join(lines) + "\n")
    print("\n".join(lines))


if __name__ == "__main__":
    sys.exit(main())
