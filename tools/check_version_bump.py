#!/usr/bin/env python3
"""Fail if the app version goes backwards.

Rules:
1. versionCode must be greater than the versionCode of every existing release tag.
   (Purrsi 1.3.0 shipped versionCode 5 while 1.2.5 already shipped 9, so Android
   refused to install it as an update.)
2. On a tag push, the tag must be "v" + versionName.
"""
import os
import re
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
GRADLE = "app/build.gradle.kts"


def fail(msg: str) -> None:
    print(f"[FAIL] {msg}", file=sys.stderr)
    sys.exit(1)


def parse_version(text: str) -> tuple[int, str]:
    code = re.search(r"\bversionCode\s*=\s*(\d+)", text)
    name = re.search(r'\bversionName\s*=\s*"([^"]+)"', text)
    if not code or not name:
        fail(f"Could not read versionCode/versionName from {GRADLE}")
    return int(code.group(1)), name.group(1)


def version_at(rev: str) -> "tuple[int, str] | None":
    try:
        text = subprocess.check_output(
            ["git", "show", f"{rev}:{GRADLE}"],
            text=True,
            stderr=subprocess.DEVNULL,
            cwd=ROOT,
        )
    except subprocess.CalledProcessError:
        return None
    return parse_version(text)


def release_tags() -> list[str]:
    out = subprocess.check_output(["git", "tag", "--list", "v*"], text=True, cwd=ROOT)
    return [t.strip() for t in out.splitlines() if t.strip()]


def main() -> None:
    code, name = parse_version((ROOT / GRADLE).read_text())
    print(f"[INFO] Current build: versionName={name} versionCode={code}")

    current_tag = ""
    ref = os.environ.get("GITHUB_REF", "")
    if ref.startswith("refs/tags/"):
        current_tag = ref[len("refs/tags/"):]

    if current_tag and not (current_tag.startswith("v") and current_tag[1:] == name):
        fail(f"Tag {current_tag} does not match versionName {name} (expected v{name})")

    highest_tag, highest_code = "", 0
    for tag in release_tags():
        if tag == current_tag:
            continue
        found = version_at(tag)
        if found is None:
            print(f"[WARN] Tag {tag} has no {GRADLE}; skipped")
            continue
        tag_code, tag_name = found
        if tag_code > highest_code:
            highest_tag, highest_code = f"{tag} ({tag_name})", tag_code

    # A tag push must ship a NEW build. A branch push may carry the build that was
    # already released, so equal is allowed there.
    too_low = code <= highest_code if current_tag else code < highest_code
    if highest_tag and too_low:
        fail(
            f"versionCode {code} is not newer than the released {highest_tag} "
            f"versionCode {highest_code}; Android will not install it as an update"
        )

    if highest_tag:
        print(f"[PASS] versionCode {code} is not older than the latest release: {highest_tag}")
    else:
        print("[PASS] No previous release tag to compare against")
    print(f"[PASS] Version {name} ({code}) is valid")


if __name__ == "__main__":
    main()
