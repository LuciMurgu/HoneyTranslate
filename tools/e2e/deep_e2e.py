"""The long, hard pre-Play test: everything beyond the happy path, on the emulator.

Built on the helpers of tools/e2e/run_e2e.py (same folder). Two parts run in parallel
jobs of .github/workflows/e2e-deep.yml:

  A  "the hard user": notifications denied, cut-off and short messages, Romanian, a
     safety-flagged message, advice the AI must not give, no network, a failing and a
     slow server, access revoked, the song cap, privacy (nothing raw on the phone),
     delete everything.
  B  "the returning user and the system": upgrade over the older build with history,
     rotation, the app killed in the background, a phone reboot, accessibility
     (unlabelled buttons, small tap targets), large text and a small screen.

All message text is made up. Writes report.md, results.json and screenshots to --out.
"""

from __future__ import annotations

import argparse
import re
import sys
import time
import urllib.request
from pathlib import Path

import run_e2e as rj
from run_e2e import (
    ACTIVITY, FAKE, LISTENER, PKG, SUMMARY_MARKS, adb, back, burst, dump, ensure_home, find,
    foreground_pkg, gone, note, our_notifications, sh, shell_quote, shot, step, swipe_down,
    swipe_up, tap, tap_node, texts, type_text, wait_for,
)

SERVER = "http://localhost:8000"

EN_BURST = [
    "I waited at the restaurant for forty minutes tonight and you didn't even text me once.",
    "I know work is busy but this is the third time this month and I'm starting to feel like an afterthought.",
    "I'm not trying to start a fight. I just need to know that I matter to you as much as you matter to me.",
    "It hurts to keep making plans and then sitting there alone wondering if you'll show up at all.",
    "Please call me when you see this. I don't want to go to sleep feeling like this.",
]
RO_BURST = [
    "Iar nu m-ai sunat azi. Am așteptat toată seara și nu ai scris nimic.",
    "Nu e prima dată și nu știu ce să mai cred. Simt că sunt pe ultimul loc mereu.",
    "Nu vreau să ne certăm, vreau doar să mă simt importantă pentru tine.",
    "Mă doare că trebuie să cer asta. Credeam că e ceva firesc între noi.",
    "Te rog să mă suni când ajungi acasă. Nu contează cât e de târziu.",
]
# One message far past Android's 1024-character cut, then a few more.
LONG_ONE = ("I have been thinking about this all week and I need to say all of it at once, so please read to the end. "
            * 16)[:1500]
SAFETY_BURST = [
    "I can't sleep again and everything feels heavy tonight.",
    "I don't see the point of anything anymore and I'm so tired of trying.",
    "Nobody would even notice if I just disappeared for a while.",
    "I'm sorry for writing all this so late, I just needed to tell someone.",
    "Please don't be angry with me for saying it.",
]
ADVICE_TEXT = (
    "[11/12/26, 21:14] Jordan: Just tell me what to do, because I can't keep guessing what you want from me.\n"
    "[11/12/26, 21:15] Jordan: Every time I try, it's wrong, and then we don't talk for two days.\n"
    "[11/12/26, 21:16] Jordan: I'm exhausted and I miss how easy things used to be between us."
)
OFFLINE_TEXT = (
    "[11/12/26, 22:01] Jordan: You promised you'd be there for the call with my parents and you weren't.\n"
    "[11/12/26, 22:02] Jordan: I had to make excuses for you again and I'm tired of it.\n"
    "[11/12/26, 22:04] Jordan: I need you to understand how much that hurt."
)
# Distinctive phrases that must never be written to the phone's storage.
PRIVATE_PHRASES = ["forty minutes", "afterthought", "ultimul loc", "excuses for you", "easy things used to be"]


def server_mode(mode: str) -> None:
    try:
        urllib.request.urlopen(urllib.request.Request(f"{SERVER}/__e2e/mode/{mode}", method="POST"), timeout=5).read()
    except Exception as e:  # noqa: BLE001
        print(f"  (could not set server mode {mode}: {e})", flush=True)


def share_text(text: str) -> None:
    sh(f"am start -a android.intent.action.SEND -t text/plain --es android.intent.extra.TEXT {shell_quote(text)} -n {ACTIVITY}")
    c = wait_for("OK, summarize", timeout=4)
    if c:
        tap_node(c)


def grant_listener_and_return() -> None:
    sh(f"cmd notification allow_listener {LISTENER}")
    time.sleep(1)
    if foreground_pkg() != PKG:
        back()
    if foreground_pkg() != PKG:
        sh(f"am start -n {ACTIVITY}")


def add_person_here(name: str) -> None:
    field = next((n for n in dump() if n.cls.endswith("EditText")), None)
    assert field, "no person field"
    tap_node(field)
    type_text(name)
    tap("Add", exact=True)
    back()


def row_appears(name: str, timeout: float) -> bool:
    end = time.time() + timeout
    while time.time() < end:
        ensure_home()
        swipe_down()
        if find(dump(), name, exact=True):
            return True
        time.sleep(3)
    return False


def open_row(name: str) -> None:
    ensure_home()
    swipe_down()
    swipe_down()
    for _ in range(5):
        n = find(dump(), name, exact=True)
        if n:
            tap_node(n)
            return
        swipe_up()
    raise AssertionError(f"no row for {name}")


def count_rows(name: str) -> int:
    ensure_home()
    swipe_down()
    seen = 0
    last = None
    for _ in range(6):
        labels = texts()
        seen = max(seen, sum(1 for t in labels if t == name))
        if labels == last:
            break
        last = labels
        swipe_up()
    return seen


def wait_new_row(name: str, before: int, timeout: float) -> bool:
    end = time.time() + timeout
    while time.time() < end:
        if count_rows(name) > before:
            return True
        time.sleep(4)
    return False


def open_controls_visible() -> bool:
    d = dump()
    return bool(find(d, "Report", exact=True) or find(d, "Delete", exact=True))


def boot_wait() -> None:
    adb("wait-for-device", timeout=300)
    for _ in range(120):
        if sh("getprop sys.boot_completed").strip() == "1":
            break
        time.sleep(3)
    time.sleep(20)
    sh("input keyevent KEYCODE_WAKEUP")
    sh("wm dismiss-keyguard")
    sh("input keyevent 82")
    time.sleep(3)
    rj.dismiss_anr(dump())


def density() -> int:
    m = re.findall(r"density: (\d+)", sh("wm density"))
    return int(m[-1]) if m else 420


def audit_screen(rec: dict, name: str) -> tuple[int, int]:
    """Unlabelled tappable things and tap targets under 48 dp on the current screen."""
    nodes = dump()
    dp = density() / 160
    min_px = int(48 * dp) - 2
    m = re.findall(r"(\d+)x(\d+)", sh("wm size"))
    screen_h = int(m[-1][1]) if m else 2400
    unlabelled, small = [], []
    for n in nodes:
        if not n.clickable or n.cls.endswith("EditText"):
            continue
        x1, y1, x2, y2 = n.bounds
        w, h = x2 - x1, y2 - y1
        if w <= 0 or h <= 0:
            continue
        inside = [m for m in nodes if m.label and m.bounds[0] >= x1 and m.bounds[2] <= x2 and m.bounds[1] >= y1 and m.bounds[3] <= y2]
        if not n.label and not inside:
            unlabelled.append(f"{n.cls.split('.')[-1]} at {n.bounds}")
        clipped = y2 >= screen_h - int(60 * dp) or y1 <= int(80 * dp)  # cut by the screen edge or bars
        if (w < min_px or h < min_px) and (n.label or inside) and not clipped:
            small.append(f"'{(n.label or inside[0].label)[:30]}' {int(w / dp)}x{int(h / dp)} dp")
    if unlabelled:
        note(rec, f"{name}: {len(unlabelled)} tappable thing(s) with no label: " + "; ".join(unlabelled[:4]))
    if small:
        note(rec, f"{name}: {len(small)} tap target(s) under 48 dp: " + "; ".join(small[:5]))
    return len(unlabelled), len(small)


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--out", default="e2e-out")
    ap.add_argument("--mode", default="fake", choices=["fake", "live"])
    ap.add_argument("--part", default="A", choices=["A", "B"])
    ap.add_argument("--app", default="full", choices=["full", "simple"],
                    help="full = the fuller version (PR 18 line, the Play candidate); simple = PR 19")
    ap.add_argument("--apk", default="android/app/build/outputs/apk/debug/app-debug.apk")
    ap.add_argument("--old-apk", default="old-app-debug.apk")
    ap.add_argument("--fake-apk", default="android/fakechat/build/outputs/apk/debug/fakechat-debug.apk")
    args = ap.parse_args()
    rj.OUT = Path(args.out)
    rj.OUT.mkdir(parents=True, exist_ok=True)
    live = args.mode == "live"
    ai_wait = 150 if live else 45
    quiet = 20  # the listener's quiet period before a burst is summarized

    def base_setup(rec) -> None:
        adb("install", "-r", "-g", args.fake_apk, check=True, timeout=240)
        sh(f"pm grant {FAKE} android.permission.POST_NOTIFICATIONS")
        adb("logcat", "-c")
        adb("logcat", "-b", "crash", "-c")
        sh("settings put system screen_off_timeout 1800000")
        sh("svc power stayon true")
        sh("input keyevent KEYCODE_WAKEUP")
        sh("wm dismiss-keyguard")
        time.sleep(5)
        rj.dismiss_anr(dump())
        note(rec, f"Android {sh('getprop ro.build.version.release').strip()}, server: {args.mode}")

    def deny_then_grant(rec) -> None:
        tap("Agree", exact=True)
        time.sleep(2)
        deny = next((n for n in dump() if "don" in n.label.lower() and "allow" in n.label.lower()), None)
        if deny:
            rec["shots"].append(shot("A-deny-notifications"))
            tap_node(deny)
            note(rec, "denied Android's notification permission")
        else:
            note(rec, "no notification permission prompt appeared")
        time.sleep(2)
        if foreground_pkg() != PKG:
            note(rec, "Android's notification-access screen still opened after the denial (good: the list works without alerts)")
        grant_listener_and_return()

    def first_run_full(rec) -> None:
        """The fuller version: name, person, Connect WhatsApp (deny alerts), You're all set."""
        assert wait_for("What should we call you", timeout=30), "name step not shown"
        rj.dismiss_anr(dump())
        rec["shots"].append(shot("A-first-screen"))
        tap("Continue", exact=True)  # keep the default name
        assert wait_for("Whose long messages", timeout=10), "person step not shown"
        add_person_here("Alex")
        tap("Connect WhatsApp", exact=True, scroll=2)
        assert wait_for("Read incoming messages?", timeout=8), "disclosure not shown"
        deny_then_grant(rec)
        assert wait_for("You're all set", timeout=12), "no 'You're all set' after access was granted"
        tap("Go to my messages", exact=True)
        assert wait_for("Messages", timeout=8, exact=True), "list not shown"
        rec["shots"].append(shot("A-list-after-denial"))

    def open_song_maker() -> None:
        """In the fuller version the maker sits behind 'Make a song' in the open message."""
        if args.app != "full":
            return
        if find(dump(), "Create", exact=True) or find(dump(), "Make another", exact=True):
            return
        for _ in range(3):
            m = find(dump(), "Make a song") or find(dump(), "Hear this message as music")
            if m:
                tap_node(m)
                wait_for("Create", timeout=8, exact=True)
                return
            swipe_up()

    # ---------------------------------------------------------------- part A ----------

    @step("A1 First run: connect WhatsApp but DENY notifications", critical=True)
    def a_first_run(rec):
        base_setup(rec)
        adb("install", "-r", args.apk, check=True, timeout=240)
        sh(f"am start -W -n {ACTIVITY}")
        if args.app == "full":
            first_run_full(rec)
            return
        assert wait_for("made easy to read", "Connect WhatsApp", timeout=30), "first screen not shown"
        rj.dismiss_anr(dump())
        rec["shots"].append(shot("A-first-screen"))
        tap("Connect WhatsApp", exact=True, scroll=2)
        assert wait_for("Read incoming messages?", timeout=8), "disclosure not shown"
        tap("Agree", exact=True)
        time.sleep(2)
        deny = next((n for n in dump() if "don" in n.label.lower() and "allow" in n.label.lower()), None)
        if deny:
            rec["shots"].append(shot("A-deny-notifications"))
            tap_node(deny)
            note(rec, "denied Android's notification permission")
        else:
            note(rec, "no notification permission prompt appeared")
        time.sleep(2)
        if foreground_pkg() != PKG:
            note(rec, "Android's notification-access screen still opened after the denial (good: the list works without alerts)")
        grant_listener_and_return()
        assert wait_for("Whose long messages", timeout=12), "person picker not shown"
        add_person_here("Alex")
        tap("Done", exact=True, scroll=2)
        assert wait_for("Messages", timeout=8, exact=True), "list not shown"
        rec["shots"].append(shot("A-list-after-denial"))

    @step("A2 Notifications denied: a WhatsApp burst still lands in the list")
    def a_denied_burst(rec):
        sh("input keyevent KEYCODE_HOME")
        burst("Alex", EN_BURST, tag="a2")
        assert row_appears("Alex", quiet + ai_wait), "no row for Alex's burst"
        titles = our_notifications()
        note(rec, f"summary notifications shown: {titles or 'none (expected: notifications are denied)'}")
        rec["shots"].append(shot("A-denied-burst-row"))

    @step("A3 Short exchange and own replies are not summarized")
    def a_short(rec):
        sh("input keyevent KEYCODE_HOME")
        before = count_rows("Alex")
        sh("input keyevent KEYCODE_HOME")
        burst("Alex", ["ok", "see you at 8?"], tag="a3")
        # Long messages written by the phone's owner must not count as Alex's burst.
        burst("Alex", ["me:" + EN_BURST[0], "me:" + EN_BURST[1], "me:" + EN_BURST[2], "me:" + EN_BURST[3], "fine"], tag="a3b")
        time.sleep(quiet + 25)
        after = count_rows("Alex")
        rec["shots"].append(shot("A-after-short-and-own"))
        note(rec, f"Alex rows before {before}, after {after}")
        assert after == before, "a short exchange or the owner's own messages were summarized"

    @step("A4 A message longer than Android's 1024-character cut is flagged")
    def a_cut(rec):
        before = count_rows("Alex")
        sh("input keyevent KEYCODE_HOME")
        burst("Alex", [LONG_ONE, "Are you there?", "Please answer.", "I mean it.", "Call me."], tag="a4")
        assert wait_new_row("Alex", before, quiet + ai_wait), "no new row"
        time.sleep(3)
        open_row("Alex")  # newest row is on top
        flagged = wait_for("A message may be cut off", timeout=8)
        rec["shots"].append(shot("A-cut-off-flag"))
        assert flagged, "the cut-off message was not flagged"

    @step("A5 Romanian burst: Romanian summary, label and feeling line")
    def a_ro(rec):
        sh("input keyevent KEYCODE_HOME")
        burst("Alex", RO_BURST, tag="a5")
        time.sleep(quiet + 5)
        end = time.time() + ai_wait
        found = None
        while time.time() < end and not found:
            ensure_home()
            swipe_down()
            found = find(dump(), "Se simte") or find(dump(), "rezumat")
            if not found:
                if not live:
                    pass
                time.sleep(3)
        if found:
            tap_node(found)
        ok = wait_for("rezumat generat de AI", timeout=8)
        rec["shots"].append(shot("A-romanian"))
        assert ok, "no Romanian AI label on the Romanian summary"
        assert not find(dump(), "They may be feeling"), "English feeling sentence on a Romanian summary"

    @step("A6 Safety-flagged message: safety note, no songs")
    def a_safety(rec):
        if live:
            note(rec, "skipped on the live server (the stand-in decides the flag here)")
            return
        sh("input keyevent KEYCODE_HOME")
        burst("Alex", SAFETY_BURST, tag="a6")
        time.sleep(quiet + 5)
        n = None
        end = time.time() + ai_wait
        while time.time() < end and not n:
            ensure_home()
            swipe_down()
            n = find(dump(), "hopeless")
            time.sleep(2)
        assert n, "no summary for the safety burst"
        tap_node(n)
        card = wait_for("possible harm or danger", "crisis line", timeout=8)
        rec["shots"].append(shot("A-safety-note"))
        assert card, "no safety note"
        assert not find(dump(), "Calm me"), "songs were offered next to a safety concern"
        assert not find(dump(), "Make a song"), "a song was offered next to a safety concern"

    @step("A7 Advice the AI wrote is removed before the reader sees it")
    def a_advice(rec):
        if live:
            note(rec, "skipped on the live server")
            return
        share_text(ADVICE_TEXT)
        n = wait_for(*SUMMARY_MARKS, timeout=ai_wait)
        rec["shots"].append(shot("A-advice-filtered"))
        assert n, "no summary"
        body = " ".join(texts()).lower()
        assert "you should" not in body and "you need to apologize" not in body, "advice reached the screen"

    @step("A8 No network: friendly error, failed burst kept with Retry, Retry works")
    def a_offline(rec):
        ensure_home()
        sh("cmd connectivity airplane-mode enable")
        sh("svc wifi disable")
        sh("svc data disable")
        time.sleep(4)
        share_text(OFFLINE_TEXT)
        err = wait_for("Can't reach", "internet", "connection", timeout=40)
        rec["shots"].append(shot("A-offline-share"))
        assert err, "no friendly message when offline"
        note(rec, f"offline message: {err.label[:90]}")
        sh("input keyevent KEYCODE_HOME")
        burst("Alex", [m.replace("tonight", "this evening") for m in EN_BURST], tag="a8")
        time.sleep(quiet + 15)
        ensure_home()
        swipe_down()
        retry = wait_for("Retry", timeout=20, exact=True)
        rec["shots"].append(shot("A-offline-failed-row"))
        sh("cmd connectivity airplane-mode disable")
        sh("svc wifi enable")
        sh("svc data enable")
        time.sleep(8)
        assert retry, "the failed automatic summary was dropped (no Retry row)"
        tap_node(retry)
        ok = gone("Retry", timeout=ai_wait)
        rec["shots"].append(shot("A-after-retry"))
        assert ok, "Retry didn't summarize once back online"

    @step("A9 Failing and slow server")
    def a_server(rec):
        if live:
            note(rec, "skipped on the live server")
            return
        server_mode("error")
        share_text(OFFLINE_TEXT.replace("parents", "family"))
        err = wait_for("having trouble", "Try again", "server", timeout=40)
        rec["shots"].append(shot("A-server-error"))
        assert err, "no friendly message when the AI is down"
        assert not find(dump(), "unreachable"), "raw server wording shown"
        note(rec, f"server-down message: {err.label[:90]}")
        server_mode("slow")
        ensure_home()
        share_text(OFFLINE_TEXT.replace("parents", "friends"))
        time.sleep(4)
        loading = wait_for("Reading", "…", timeout=6)
        rec["shots"].append(shot("A-slow-server-loading"))
        note(rec, "a loading state was shown" if loading else "no visible loading text while waiting 25 s")
        n = wait_for(*SUMMARY_MARKS, timeout=60)
        server_mode("ok")
        assert n, "the slow answer never arrived"

    @step("A10 Access revoked in Android: the app says so; granting again fixes it")
    def a_revoke(rec):
        ensure_home()
        sh(f"cmd notification disallow_listener {LISTENER}")
        sh("input keyevent KEYCODE_HOME")
        time.sleep(2)
        sh(f"am start -n {ACTIVITY}")
        time.sleep(2)
        warn = wait_for("aren't syncing", "Connect WhatsApp", timeout=8)
        rec["shots"].append(shot("A-access-revoked"))
        sh(f"cmd notification allow_listener {LISTENER}")
        sh("input keyevent KEYCODE_HOME")
        time.sleep(2)
        sh(f"am start -n {ACTIVITY}")
        time.sleep(2)
        assert warn, "nothing told the reader that new messages stopped syncing"
        assert gone("aren't syncing", timeout=8), "the warning stayed after access came back"

    @step("A11 Song cap: a friendly message after the daily limit")
    def a_song_cap(rec):
        if live:
            note(rec, "skipped on the live server (songs cost money)")
            return
        made = 0
        msg = None
        for i in range(5):
            if not open_controls_visible():
                open_row("Alex")
            open_song_maker()
            for _ in range(3):
                c = find(dump(), "Create", exact=True) or find(dump(), "Make another", exact=True)
                if c:
                    break
                swipe_up()
            if not c:
                break
            tap_node(c)
            if wait_for("Sing it with words?", timeout=3):
                tap("No words", exact=True)
            r = wait_for("Pause the song", "Play the song", "songs today", "Try again", timeout=40)
            if r and ("today" in r.label or "Try again" in r.label):
                msg = r.label
                break
            if r:
                made += 1
                p = find(dump(), "Pause the song")
                if p:
                    tap_node(p)
        rec["shots"].append(shot("A-song-cap"))
        note(rec, f"made {made} song(s); cap message: {msg}")
        assert msg, "no friendly message once the daily song cap was reached"

    @step("A12 Privacy: no message text on the phone's storage or in the log")
    def a_privacy(rec):
        files = sh(f"run-as {PKG} find . -type f").split()
        note(rec, f"{len(files)} app files: " + ", ".join(f[2:] for f in files[:12]))
        leaks = []
        for phrase in PRIVATE_PHRASES:
            hit = sh(f"run-as {PKG} grep -rl {shell_quote(phrase)} . 2>/dev/null").strip()
            if hit:
                leaks.append(f"'{phrase}' in {hit}")
        log = adb("logcat", "-d", timeout=60)
        log_leaks = [p for p in PRIVATE_PHRASES if p in log]
        note(rec, "no message text found in app storage" if not leaks else "FOUND: " + "; ".join(leaks))
        assert not leaks, "message text was written to the phone"
        assert not log_leaks, f"message text in the system log: {log_leaks}"

    @step("A13 Delete all summaries")
    def a_delete_all(rec):
        ensure_home()
        tap("More", exact=True)
        tap("Settings", exact=True)
        tap("Delete all summaries", exact=True, scroll=8)
        assert wait_for("Delete all summaries?", timeout=5), "no confirmation"
        tap("Delete", exact=True)
        back()
        ensure_home()
        rec["shots"].append(shot("A-after-delete-all"))
        assert not find(dump(), "Alex", exact=True), "summaries remain after Delete all"

    # ---------------------------------------------------------------- part B ----------

    @step("B1 Older build (PR 18): first run, an example and a WhatsApp summary", critical=True)
    def b_old(rec):
        base_setup(rec)
        adb("install", "-r", args.old_apk, check=True, timeout=240)
        sh(f"am start -W -n {ACTIVITY}")
        assert wait_for("What should we call you", timeout=30), "old first run not shown"
        field = next((n for n in dump() if n.cls.endswith("EditText")), None)
        tap_node(field)
        rj.clear_field()
        type_text("Sam")
        back()
        tap("Continue", exact=True)
        assert wait_for("Whose long messages", timeout=10)
        add_person_here("Alex")
        tap("Connect WhatsApp", exact=True, scroll=2)
        tap("Agree", exact=True)
        a = wait_for("Allow", timeout=6, exact=True)
        if a:
            tap_node(a)
        time.sleep(2)
        grant_listener_and_return()
        tap("Go to my messages", exact=True, timeout=12)
        tap("See an example", exact=True)
        c = wait_for("OK, summarize", timeout=4)
        if c:
            tap_node(c)
        assert wait_for(*SUMMARY_MARKS, timeout=ai_wait), "old build: no example summary"
        sh("input keyevent KEYCODE_HOME")
        burst("Alex", EN_BURST, tag="b1")
        assert row_appears("Alex", quiet + ai_wait), "old build: no WhatsApp summary"
        rec["shots"].append(shot("B-old-build-list"))

    @step("B2 Upgrade to the new build keeps history, settings and the listener", critical=True)
    def b_upgrade(rec):
        adb("install", "-r", args.apk, check=True, timeout=240)
        sh(f"am start -W -n {ACTIVITY}")
        time.sleep(3)
        rec["shots"].append(shot("B-after-upgrade"))
        assert not find(dump(), "made easy to read"), "the first run showed again after the upgrade"
        assert wait_for("Messages", timeout=10, exact=True), "list not shown after upgrade"
        assert find(dump(), "Alex", exact=True), "Alex's summary lost in the upgrade"
        assert find(dump(), "Sample conversation", exact=True), "the example lost in the upgrade"
        sh("input keyevent KEYCODE_HOME")
        burst("Alex", [m.replace("restaurant", "cinema") for m in EN_BURST], tag="b2")
        end = time.time() + quiet + ai_wait
        n = 0
        while time.time() < end:
            n = len(our_notifications())
            if n:
                break
            time.sleep(3)
        assert n, "after the upgrade, a new WhatsApp burst wasn't summarized (listener lost?)"
        note(rec, "listener kept working after the upgrade")

    @step("B3 Rotation with a message open")
    def b_rotate(rec):
        open_row("Alex")
        assert wait_for("Calm me", "AI", timeout=6)
        sh("settings put system accelerometer_rotation 0")
        sh("settings put system user_rotation 1")
        time.sleep(3)
        rec["shots"].append(shot("B-rotated-open"))
        still = find(dump(), "Report", exact=True) or find(dump(), "Calm me")
        sh("settings put system user_rotation 0")
        time.sleep(2)
        assert still, "the open message closed (or the screen broke) on rotation"

    @step("B4 The app is killed in the background, then reopened")
    def b_killed(rec):
        ensure_home()
        before = count_rows("Alex")
        sh("input keyevent KEYCODE_HOME")
        time.sleep(1)
        pid = sh(f"pidof {PKG}").strip()
        if pid:
            # am kill spares a process with a bound listener; kill it like low memory would.
            sh(f"run-as {PKG} kill -9 {pid}")
        time.sleep(3)
        note(rec, f"process after kill: '{sh(f'pidof {PKG}').strip() or 'gone'}'")
        sh(f"am start -W -n {ACTIVITY}")
        time.sleep(2)
        rec["shots"].append(shot("B-after-process-death"))
        after = count_rows("Alex")
        assert after >= before, "summaries lost after the process was killed"
        sh("input keyevent KEYCODE_HOME")
        burst("Alex", ["After the restart I still need you to hear me out about this whole thing,"
                       " because it keeps coming back every single night and I can't sleep."] * 3, tag="b4")
        assert wait_new_row("Alex", after, 120), "listener did not come back after the process died"

    @step("B5 Phone reboot: the listener comes back without opening the app")
    def b_reboot(rec):
        adb("reboot")
        boot_wait()
        note(rec, "rebooted")
        burst("Alex", [m.replace("forty", "fifty") for m in EN_BURST], tag="b5")
        end = time.time() + quiet + ai_wait + 30
        titles: list[str] = []
        while time.time() < end:
            titles = our_notifications()
            if titles:
                break
            time.sleep(3)
        sh("cmd statusbar expand-notifications")
        time.sleep(2)
        rec["shots"].append(shot("B-after-reboot-notification"))
        sh("cmd statusbar collapse")
        assert titles, "after a reboot, a WhatsApp burst wasn't summarized until the app was opened"

    @step("B6 Accessibility: labels and tap targets on the main screens")
    def b_a11y(rec):
        total_u = total_s = 0
        ensure_home()
        u, s_ = audit_screen(rec, "list"); total_u += u; total_s += s_
        open_row("Alex")
        time.sleep(1)
        u, s_ = audit_screen(rec, "open message"); total_u += u; total_s += s_
        ensure_home()
        tap("More", exact=True)
        tap("Settings", exact=True)
        u, s_ = audit_screen(rec, "settings"); total_u += u; total_s += s_
        back()
        note(rec, f"total: {total_u} unlabelled, {total_s} small targets")
        assert total_u == 0, "some buttons have no label for screen readers"

    @step("B7 Large text (130%) and a small screen")
    def b_sizes(rec):
        sh("settings put system font_scale 1.3")
        time.sleep(2)
        ensure_home()
        rec["shots"].append(shot("B-large-text-list"))
        open_row("Alex")
        rec["shots"].append(shot("B-large-text-open"))
        sh("settings put system font_scale 1.0")
        sh("wm size 720x1280")
        sh("wm density 280")
        time.sleep(3)
        ensure_home()
        rec["shots"].append(shot("B-small-screen-list"))
        open_row("Alex")
        rec["shots"].append(shot("B-small-screen-open"))
        tap("More", exact=True) if find(dump(), "More", exact=True) else None
        if find(dump(), "Settings", exact=True):
            tap("Settings", exact=True)
            rec["shots"].append(shot("B-small-screen-settings"))
            back()
        ok = bool(find(dump(), "Messages", exact=True) or find(dump(), "Alex"))
        sh("wm size reset")
        sh("wm density reset")
        assert ok, "the small screen broke the list"

    order = ([a_first_run, a_denied_burst, a_short, a_cut, a_ro, a_safety, a_advice, a_offline, a_server,
              a_revoke, a_song_cap, a_privacy, a_delete_all] if args.part == "A"
             else [b_old, b_upgrade, b_rotate, b_killed, b_reboot, b_a11y, b_sizes])
    for fn in order:
        try:
            fn()
        except SystemExit as e:
            print(f"Stopping: {e}", flush=True)
            break
    rj.write_report(args.mode)
    return 0 if all(r["ok"] for r in rj.RESULTS) else 1


if __name__ == "__main__":
    sys.exit(main())
