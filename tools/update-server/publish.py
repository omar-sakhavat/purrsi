#!/usr/bin/env python3
"""Tells the Purrsi update server about a freshly published GitHub release (run by android-ci.yml on v* tags).

  PURRSI_UPDATE_URL=https://... PURRSI_UPDATE_KEY=... python3 tools/update-server/publish.py <apk> <tag> [channel]

Release notes (optional): tools/update-server/notes/<versionName>.json  {"fa": "...", "en": "..."}
Skips quietly (exit 0) when the two secrets are not configured, so forks still build.
"""
import hashlib, json, os, re, sys, urllib.error, urllib.request

ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..")


def gradle_versions():
    s = open(os.path.join(ROOT, "app", "build.gradle.kts"), encoding="utf-8").read()
    vc = int(re.search(r"versionCode\s*=\s*(\d+)", s).group(1))
    vn = re.search(r'versionName\s*=\s*"([^"]+)"', s).group(1)
    return vc, vn


def main():
    url, key = os.environ.get("PURRSI_UPDATE_URL", "").strip().rstrip("/"), os.environ.get("PURRSI_UPDATE_KEY", "").strip()
    if not url or not key:
        print("update server not configured — skipped")
        return
    apk, tag = sys.argv[1], sys.argv[2]
    channel = sys.argv[3] if len(sys.argv) > 3 else "stable"
    repo = os.environ.get("GITHUB_REPOSITORY", "omar-sakhavat/purrsi")
    vc, vn = gradle_versions()
    h = hashlib.sha256()
    with open(apk, "rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    notes = {}
    np = os.path.join(ROOT, "tools", "update-server", "notes", f"{vn}.json")
    if os.path.exists(np):
        notes = json.load(open(np, encoding="utf-8"))
    body = {
        "channel": channel,
        "versionCode": vc,
        "versionName": vn,
        "url": f"https://github.com/{repo}/releases/download/{tag}/{os.path.basename(apk)}",
        "sha256": h.hexdigest(),
        "size": os.path.getsize(apk),
        "notes_fa": notes.get("fa", ""),
        "notes_en": notes.get("en", ""),
    }
    req = urllib.request.Request(url + "/v1/publish", method="POST", data=json.dumps(body).encode(),
                                 headers={"Authorization": "Bearer " + key, "Content-Type": "application/json",
                                          "User-Agent": "purrsi-ci/1.0"})
    try:
        with urllib.request.urlopen(req, timeout=30) as r:
            print("update server:", r.status, r.read().decode()[:200])
    except urllib.error.HTTPError as e:
        print("::error::update server refused:", e.code, e.read().decode()[:200])
        sys.exit(1)


if __name__ == "__main__":
    main()
