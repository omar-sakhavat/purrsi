#!/usr/bin/env python3
"""Fail if app code puts a secret-shaped string into a notification.

Why this exists (found on the user's own phone, 2026-12-11): the Quick Settings tile showed a
notification whose text was `FayHOM8xKEPHvShQddyvwb8e+HrHAGA...` — a 32-character Base64 string.
Purrsi seals secrets as `purrenc1:<base64>`; nothing strips that prefix before display, so one
code path was printing a stored sealed value (or a raw key) into a phone-visible notification.

Rules enforced:
1. No `setContentTitle`/`setContentText` argument may contain a variable named like a secret
   (key, token, secret, cipher, sealed, purrenc).
2. No string that starts with `purrenc1:` or `dexenc1:` may be passed to a notification builder.
3. Long base64-looking literals are rejected in notification text.
"""
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
SRC = ROOT / "app/src/main/java"

SECRET_WORDS = re.compile(r"\b(?:apiKey|token|secret|relayUrl|cipher|sealed|purrenc|dexenc)\w*\b", re.I)
NOTIF_TEXT = re.compile(r"\.set(?:ContentTitle|ContentText|SubText|Ticker)\((.*?)\)\s*(?:\n|$)")
SEALED_LITERAL = re.compile(r"purrenc1:|dexenc1:")
BASE64ISH = re.compile(r"[\"'][A-Za-z0-9+/]{24,}={0,2}[\"']")


def main() -> int:
    problems: list[str] = []
    for path in sorted(SRC.rglob("*.kt")):
        text = path.read_text(encoding="utf-8", errors="replace")
        for idx, line in enumerate(text.splitlines(), 1):
            if "Notification" not in text and "setContentTitle" not in text:
                break
            if SECRET_WORDS.search(line) and re.search(r"set(ContentTitle|ContentText|SubText|Ticker)\(", line):
                problems.append(f"{path.relative_to(ROOT)}:{idx}: secret-shaped value in notification text")
            if SEALED_LITERAL.search(line):
                problems.append(f"{path.relative_to(ROOT)}:{idx}: sealed-secret prefix near notification code")
            if "setContent" in line:
                m = BASE64ISH.search(line)
                if m:
                    problems.append(f"{path.relative_to(ROOT)}:{idx}: base64-looking literal in notification text {m.group(0)}")

    if problems:
        print("[FAIL] notification hygiene:", file=sys.stderr)
        for p in problems:
            print("  " + p, file=sys.stderr)
        return 1
    print("No secret-shaped values in notification text.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
