#!/usr/bin/env python3
"""Owner-side controller for the Purrsi test channel (Cloudflare Worker in tools/test-channel/worker.js).

Config (never committed): ~/.purrsi_test_channel.json  {"url": "https://<worker>.workers.dev", "admin_key": "...", "last": 0}

  ctl.py pair                 open a one-time pairing (15 min) and print the line to paste into Purrsi Tester
  ctl.py cmd "info" [secs]    queue a /dex test command and wait (default 120 s) for the phone's result
  ctl.py status | wipe | unpair
  ctl.py replies [after_id]
"""
import hashlib, hmac, json, os, secrets, sys, time, urllib.error, urllib.request

CFG = os.path.expanduser(os.environ.get("PURRSI_TC_CFG", "~/.purrsi_test_channel.json"))
UA = "purrsi-ctl/1.0"


def load():
    with open(CFG) as f:
        return json.load(f)


def save(c):
    tmp = CFG + ".tmp"
    with open(tmp, "w") as f:
        json.dump(c, f)
    os.chmod(tmp, 0o600)
    os.replace(tmp, CFG)


def sign(key, method, path_q, body, ts=None, nonce=None):
    ts = ts or int(time.time() * 1000)
    nonce = nonce or secrets.token_hex(16)
    msg = f"{ts}\n{nonce}\n{method}\n{path_q}\n{hashlib.sha256(body.encode()).hexdigest()}"
    sig = hmac.new(key.encode(), msg.encode(), hashlib.sha256).hexdigest()
    return {"X-P-Ts": str(ts), "X-P-Nonce": nonce, "X-P-Sig": sig}


def call(base, key, method, path_q, obj=None, timeout=40, headers=None):
    body = "" if obj is None else json.dumps(obj, ensure_ascii=False)
    h = {"User-Agent": UA, "Content-Type": "application/json; charset=utf-8"}
    if key is not None:
        h.update(sign(key, method, path_q, body))
    if headers:
        h.update(headers)
    req = urllib.request.Request(base.rstrip("/") + path_q, method=method, headers=h,
                                 data=body.encode() if method != "GET" else None)
    try:
        with urllib.request.urlopen(req, timeout=timeout) as r:
            return r.status, json.loads(r.read() or b"{}")
    except urllib.error.HTTPError as e:
        try:
            return e.code, json.loads(e.read() or b"{}")
        except Exception:
            return e.code, {}


def admin(c, method, path_q, obj=None, timeout=40):
    return call(c["url"], c["admin_key"], method, path_q, obj, timeout)


def run_cmd(c, text, secs=120):
    st, r = admin(c, "POST", "/v1/admin/cmd", {"cmd": text})
    if st != 200:
        return f"[ctl] queue failed: HTTP {st} {r}"
    cid = r["id"]
    end = time.time() + secs
    after = max(c.get("last", 0), 0)
    while time.time() < end:
        wait = int(min(25, max(1, end - time.time())))
        st, r = admin(c, "GET", f"/v1/admin/replies?after={after}&wait={wait}", timeout=wait + 15)
        if st != 200:
            time.sleep(2)
            continue
        for rep in r.get("replies", []):
            after = max(after, rep["id"])
            c["last"] = after
            save(c)
            if rep["ref"] == cid:
                return rep["text"]
            if rep["ref"] == 0:
                print("[phone] " + rep["text"][:300], file=sys.stderr)
    return f"[ctl] no result for #{cid} within {secs}s (is Purrsi Tester on?)"


def main(a):
    c = load()
    op = a[0] if a else "status"
    if op == "pair":
        st, r = admin(c, "POST", "/v1/admin/pair")
        if st != 200:
            sys.exit(f"pair failed: {st} {r}")
        host = c["url"].replace("https://", "").rstrip("/")
        print(f"{host}#{r['code']}")
    elif op == "cmd":
        print(run_cmd(c, a[1], int(a[2]) if len(a) > 2 else 120))
    elif op == "replies":
        print(json.dumps(admin(c, "GET", f"/v1/admin/replies?after={a[1] if len(a) > 1 else 0}")[1], ensure_ascii=False, indent=1))
    elif op in ("status",):
        st, r = admin(c, "GET", "/v1/admin/status")
        if st == 200 and r.get("seen"):
            r["seen_ago_s"] = int((r["now"] - r["seen"]) / 1000)
        print(st, json.dumps(r))
    elif op in ("wipe", "unpair"):
        print(admin(c, "POST", f"/v1/admin/{op}"))
        if op == "wipe":
            c["last"] = 0
            save(c)
    else:
        sys.exit(__doc__)


if __name__ == "__main__":
    main(sys.argv[1:])
