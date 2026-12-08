#!/usr/bin/env python3
"""Live end-to-end + attack test of the deployed test channel. Plays the phone's part itself (no phone needed).
Leaves the channel UNPAIRED and wiped at the end. Usage: python3 e2e_test.py"""
import os, sys, threading, time
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import ctl

c = ctl.load()
U = c["url"]
fails = []


def check(name, ok, extra=""):
    print(("PASS " if ok else "FAIL ") + name + (f" — {extra}" if extra and not ok else ""))
    if not ok:
        fails.append(name)


# 1. strangers get nothing
st, r = ctl.call(U, None, "GET", "/v1/admin/status")
check("unsigned admin request refused", st == 401)
st, r = ctl.call(U, "x" * 48, "GET", "/v1/admin/status")
check("wrong-key admin request refused", st == 401)
st, r = ctl.call(U, None, "GET", "/")
check("root is 404", st == 404)

# 2. pairing: wrong code burns attempts, right code gives a device key once
ctl.admin(c, "POST", "/v1/admin/unpair")
st, r = ctl.admin(c, "POST", "/v1/admin/pair")
code = r.get("code", "")
check("pair opened", st == 200 and len(code) == 10)
st, _ = ctl.call(U, None, "POST", "/v1/pair", {"code": "AAAAAAAAAA"})
check("wrong pairing code refused", st == 403)
st, r = ctl.call(U, None, "POST", "/v1/pair", {"code": code.lower()[:5] + "-" + code[5:]})
dev = r.get("key", "")
check("right code (any case / dash) pairs", st == 200 and len(dev) == 48)
st, _ = ctl.call(U, None, "POST", "/v1/pair", {"code": code})
check("pairing code is single-use", st == 403)

# 3. device cannot act as admin
st, _ = ctl.call(U, dev, "POST", "/v1/admin/cmd", {"cmd": "info"})
check("device key cannot queue commands", st == 401)

# 4. replay + skew
h = ctl.sign(dev, "GET", "/v1/dev/poll?after=0", "")
st1, _ = ctl.call(U, None, "GET", "/v1/dev/poll?after=0", headers=h)
st2, _ = ctl.call(U, None, "GET", "/v1/dev/poll?after=0", headers=h)
check("signed poll works", st1 == 200)
check("replayed request refused", st2 == 401)
old = ctl.sign(dev, "GET", "/v1/dev/poll?after=0", "", ts=int(time.time() * 1000) - 10 * 60_000)
st, r = ctl.call(U, None, "GET", "/v1/dev/poll?after=0", headers=old)
check("stale timestamp refused (+server time returned)", st == 401 and r.get("error") == "skew" and r.get("now"))
st, _ = ctl.call(U, dev, "POST", "/v1/dev/reply", {"ref": 1, "text": "x"}, headers={"X-P-Sig": "0" * 64})
check("tampered signature refused", st == 401)

# 5. round trip with long-poll on both sides (phone played by a thread)
ctl.admin(c, "POST", "/v1/admin/wipe")
c["last"] = 0
got = {}


def phone():
    after = 0
    t0 = time.time()
    while time.time() - t0 < 40 and "done" not in got:
        st, r = ctl.call(U, dev, "GET", f"/v1/dev/poll?after={after}&wait=20", timeout=35)
        for cm in r.get("cmds", []):
            after = cm["id"]
            got["latency"] = time.time() - got.get("sent", time.time())
            ctl.call(U, dev, "POST", "/v1/dev/reply", {"ref": cm["id"], "text": "echo: " + cm["cmd"] + " ✓ پرسی"})
            got["done"] = True


th = threading.Thread(target=phone)
th.start()
time.sleep(3)  # phone is now parked in a long-poll
got["sent"] = time.time()
t0 = time.time()
out = ctl.run_cmd(c, "info", 30)
rt = time.time() - t0
th.join()
check("command → phone → result round trip", out == "echo: info ✓ پرسی", out)
check(f"long-poll delivers fast (cmd {got.get('latency', 99):.2f}s, round trip {rt:.2f}s)", rt < 5)

# 6. clean up: wipe + unpair (the real phone pairs later with a fresh code)
ctl.admin(c, "POST", "/v1/admin/wipe")
ctl.admin(c, "POST", "/v1/admin/unpair")
c["last"] = 0
ctl.save(c)
st, _ = ctl.call(U, dev, "GET", "/v1/dev/poll?after=0")
check("after unpair the old device key is dead", st == 401)
print("\nRESULT:", "ALL PASS" if not fails else f"{len(fails)} FAIL: {fails}")
sys.exit(1 if fails else 0)
