#!/usr/bin/env python3
"""Publish the universal bootstrap APK and both ABI-specific APKs to the Purrsi OTA Worker.

  PURRSI_UPDATE_URL=... PURRSI_UPDATE_KEY=... python3 publish.py <universal.apk> <arm64.apk> <armv7.apk> <tag> [channel]
"""
import hashlib, json, os, re, sys, urllib.error, urllib.request

ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..")

def gradle_versions():
    s = open(os.path.join(ROOT, "app", "build.gradle.kts"), encoding="utf-8").read()
    vc = int(re.search(r"versionCode\s*=\s*(\d+)", s).group(1))
    vn = re.search(r'versionName\s*=\s*"([^"]+)"', s).group(1)
    return vc, vn


def file_meta(path, repo, tag):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return {
        "url": f"https://github.com/{repo}/releases/download/{tag}/{os.path.basename(path)}",
        "sha256": h.hexdigest(),
        "size": os.path.getsize(path),
    }


def main():
    url = os.environ.get("PURRSI_UPDATE_URL", "").strip().rstrip("/")
    key = os.environ.get("PURRSI_UPDATE_KEY", "").strip()
    if not url or not key:
        print("update server not configured — skipped")
        return
    if len(sys.argv) not in (5, 6):
        sys.exit("usage: publish.py <universal.apk> <arm64.apk> <armv7.apk> <tag> [channel]")
    universal, arm64, armv7, tag = sys.argv[1:5]
    channel = sys.argv[5] if len(sys.argv) == 6 else "stable"
    if channel not in ("stable", "beta"):
        sys.exit("invalid channel")
    repo = os.environ.get("GITHUB_REPOSITORY", "omar-sakhavat/purrsi")
    vc, vn = gradle_versions()
    notes_path = os.path.join(ROOT, "tools", "update-server", "notes", f"{vn}.json")
    notes = json.load(open(notes_path, encoding="utf-8")) if os.path.exists(notes_path) else {}
    body = {
        "channel": channel, "versionCode": vc, "versionName": vn,
        "notes_fa": notes.get("fa", ""), "notes_en": notes.get("en", ""),
        "variants": {
            "legacy": file_meta(universal, repo, tag),
            "arm64-v8a": file_meta(arm64, repo, tag),
            "armeabi-v7a": file_meta(armv7, repo, tag),
        },
    }
    req = urllib.request.Request(url + "/v1/publish", method="POST", data=json.dumps(body).encode(),
        headers={"Authorization": "Bearer " + key, "Content-Type": "application/json", "User-Agent": "purrsi-ci/1.0"})
    try:
        with urllib.request.urlopen(req, timeout=30) as r:
            print("update server:", r.status, r.read().decode()[:200])
    except urllib.error.HTTPError as e:
        print("::error::update server refused:", e.code, e.read().decode()[:200])
        sys.exit(1)


if __name__ == "__main__":
    main()
