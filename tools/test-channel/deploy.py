#!/usr/bin/env python3
"""Deploys tools/test-channel/worker.js as its own Worker (never touches any other Worker, e.g. the relay).

  CF_TOKEN=... python3 deploy.py [script-name]

Token needs: Account · Workers Scripts · Edit (+ Account Settings · Read to find the account).
Writes ~/.purrsi_test_channel.json (url + admin key, chmod 600). Re-running keeps the same admin key.
"""
import json, os, secrets, sys, urllib.error, urllib.request, uuid

API = "https://api.cloudflare.com/client/v4"
TOKEN = os.environ["CF_TOKEN"].strip()
HERE = os.path.dirname(os.path.abspath(__file__))
CFG = os.path.expanduser(os.environ.get("PURRSI_TC_CFG", "~/.purrsi_test_channel.json"))


def cf(method, path, body=None, ctype="application/json"):
    h = {"Authorization": "Bearer " + TOKEN, "User-Agent": "purrsi-deploy/1.0"}
    data = None
    if body is not None:
        data = body if isinstance(body, bytes) else json.dumps(body).encode()
        h["Content-Type"] = ctype
    req = urllib.request.Request(API + path, method=method, headers=h, data=data)
    try:
        with urllib.request.urlopen(req, timeout=60) as r:
            return json.loads(r.read())
    except urllib.error.HTTPError as e:
        return json.loads(e.read() or b"{}") | {"_http": e.code}


def upload(acct, name, admin_key, with_migration):
    meta = {
        "main_module": "worker.js",
        "compatibility_date": "2025-04-01",
        "bindings": [
            {"type": "durable_object_namespace", "name": "CHAN", "class_name": "Channel"},
            {"type": "secret_text", "name": "ADMIN_KEY", "text": admin_key},
        ],
        "observability": {"enabled": False},
    }
    if with_migration:
        meta["migrations"] = {"new_tag": "v1", "new_sqlite_classes": ["Channel"]}
    b = "----purrsi" + uuid.uuid4().hex
    js = open(os.path.join(HERE, "worker.js"), "rb").read()
    parts = [
        f'--{b}\r\nContent-Disposition: form-data; name="metadata"\r\nContent-Type: application/json\r\n\r\n'.encode()
        + json.dumps(meta).encode() + b"\r\n",
        f'--{b}\r\nContent-Disposition: form-data; name="worker.js"; filename="worker.js"\r\n'
        f"Content-Type: application/javascript+module\r\n\r\n".encode() + js + b"\r\n",
        f"--{b}--\r\n".encode(),
    ]
    return cf("PUT", f"/accounts/{acct}/workers/scripts/{name}", b"".join(parts), f"multipart/form-data; boundary={b}")


def main():
    cfg = {}
    if os.path.exists(CFG):
        cfg = json.load(open(CFG))
    name = sys.argv[1] if len(sys.argv) > 1 else cfg.get("script") or ("ptc-" + secrets.token_hex(4))
    admin_key = cfg.get("admin_key") or secrets.token_urlsafe(36)

    v = cf("GET", "/user/tokens/verify")
    print("token:", (v.get("result") or {}).get("status", "oauth"), v.get("errors") or "")
    accts = cf("GET", "/accounts").get("result") or []
    if not accts:
        sys.exit("no account visible to this token (needs Account Settings · Read)")
    acct = accts[0]["id"]
    print("account:", accts[0].get("name", "?")[:3] + "…", "scripts:", name)

    r = upload(acct, name, admin_key, with_migration=True)
    if not r.get("success") and any("migration" in (e.get("message", "").lower()) for e in r.get("errors", [])):
        r = upload(acct, name, admin_key, with_migration=False)
    if not r.get("success"):
        sys.exit(f"upload failed: {r.get('errors')} {r.get('_http')}")
    print("uploaded ✓")

    s = cf("POST", f"/accounts/{acct}/workers/scripts/{name}/subdomain", {"enabled": True, "previews_enabled": False})
    print("workers.dev route:", s.get("success"), s.get("errors") or "")
    sub = (cf("GET", f"/accounts/{acct}/workers/subdomain").get("result") or {}).get("subdomain")
    if not sub:
        sys.exit("account has no workers.dev subdomain")
    url = f"https://{name}.{sub}.workers.dev"
    cfg.update({"url": url, "admin_key": admin_key, "script": name, "account": acct})
    cfg.setdefault("last", 0)
    with open(CFG + ".tmp", "w") as f:
        json.dump(cfg, f)
    os.chmod(CFG + ".tmp", 0o600)
    os.replace(CFG + ".tmp", CFG)
    print("config saved:", CFG, "(url not printed)")


if __name__ == "__main__":
    main()
