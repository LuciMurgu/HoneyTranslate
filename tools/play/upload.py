"""Upload an Android App Bundle to a Google Play track (Play Developer API v3).

Standard library only. Needs an OAuth access token with the androidpublisher scope in
PLAY_ACCESS_TOKEN; in CI it comes from google-github-actions/auth (Workload Identity
Federation, so no key file exists anywhere).

    python tools/play/upload.py --aab app-release.aab --track internal \
        --package com.honeytranslate.app --notes "What changed"

Google only lets the API upload once the app exists in Play Console and its first
bundle was uploaded there by hand (docs/play-release.md, part 3).
"""

from __future__ import annotations

import argparse
import json
import os
import sys
import urllib.error
import urllib.request

API = "https://androidpublisher.googleapis.com/androidpublisher/v3/applications"
UPLOAD = "https://androidpublisher.googleapis.com/upload/androidpublisher/v3/applications"


class PlayError(RuntimeError):
    pass


def call(method: str, url: str, token: str, body: bytes | None = None,
         content_type: str = "application/json") -> dict:
    req = urllib.request.Request(url, data=body, method=method)
    req.add_header("Authorization", f"Bearer {token}")
    if body is not None:
        req.add_header("Content-Type", content_type)
    try:
        with urllib.request.urlopen(req, timeout=600) as resp:
            raw = resp.read()
    except urllib.error.HTTPError as e:
        detail = e.read().decode("utf-8", "replace")
        raise PlayError(f"{method} {url.split('/applications/')[-1]} -> {e.code}: {detail}") from None
    return json.loads(raw) if raw else {}


def release_body(track: str, version_code: int, status: str, notes: str | None) -> bytes:
    release: dict = {"versionCodes": [str(version_code)], "status": status}
    if notes:
        release["releaseNotes"] = [{"language": "en-US", "text": notes[:500]}]
    return json.dumps({"track": track, "releases": [release]}).encode()


def upload(package: str, aab: str, track: str, token: str, notes: str | None) -> int:
    base = f"{API}/{package}/edits"
    edit = call("POST", base, token, b"{}")["id"]
    with open(aab, "rb") as f:
        bundle = call("POST", f"{UPLOAD}/{package}/edits/{edit}/bundles?uploadType=media",
                      token, f.read(), "application/octet-stream")
    version_code = int(bundle["versionCode"])
    print(f"Uploaded bundle, versionCode {version_code}")

    track_url = f"{base}/{edit}/tracks/{track}"
    try:
        call("PUT", track_url, token, release_body(track, version_code, "completed", notes))
        status = "completed"
    except PlayError as e:
        # An app that has never been published only accepts draft releases; the draft is
        # then rolled out with one tap in Play Console.
        if "draft" not in str(e).lower():
            raise
        call("PUT", track_url, token, release_body(track, version_code, "draft", notes))
        status = "draft"
    call("POST", f"{base}/{edit}:commit", token, b"{}")
    print(f"Release on the '{track}' track: {status}")
    if status == "draft":
        print("::notice::Play kept this release as a draft (app not published yet). "
              "Roll it out in Play Console > Test and release > Testing.")
    return version_code


def main(argv: list[str] | None = None) -> int:
    ap = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    ap.add_argument("--aab", required=True)
    ap.add_argument("--package", default="com.honeytranslate.app")
    ap.add_argument("--track", default="internal",
                    help="internal, alpha (= closed testing), beta or production")
    ap.add_argument("--notes", default=None, help="release notes (en-US, max 500 chars)")
    args = ap.parse_args(argv)
    token = os.environ.get("PLAY_ACCESS_TOKEN")
    if not token:
        print("PLAY_ACCESS_TOKEN is not set", file=sys.stderr)
        return 2
    try:
        upload(args.package, args.aab, args.track, token, args.notes)
    except PlayError as e:
        print(f"::error::{e}", file=sys.stderr)
        if "404" in str(e) or "not found" in str(e).lower():
            print("The app must exist in Play Console and have one bundle uploaded by hand "
                  "first, and the service account needs access to it.", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
