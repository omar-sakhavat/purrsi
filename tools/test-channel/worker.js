// Purrsi test channel — a tiny Cloudflare Worker + one Durable Object (SQLite, Workers Free plan).
// The owner's controller sends /dex test commands; the Purrsi Tester app on the phone long-polls them,
// runs them on the Purrsi TEST build and posts the results back. Nothing here is used by Purrsi itself.
//
// Security
//  - every request is signed: HMAC-SHA256(key, ts \n nonce \n METHOD \n path?query \n sha256hex(body))
//    in headers X-P-Ts (unix ms), X-P-Nonce (16..64 [A-Za-z0-9]), X-P-Sig (hex). Skew ≤ 5 min, nonces single-use.
//  - two keys: ADMIN_KEY (Worker secret, controller only) and a per-pairing DEVICE key (random, made here,
//    handed to the phone once through a one-time pairing code: 10 chars, 15 min, 5 attempts, then dead).
//  - the device can only read commands and post replies; only the admin can queue commands / pair / wipe.
//  - messages auto-expire after 24 h; /v1/admin/wipe deletes everything at once.

const SKEW_MS = 5 * 60_000;
const MSG_TTL_MS = 24 * 3600_000;
const PAIR_TTL_MS = 15 * 60_000;
const PAIR_MAX_TRIES = 5;
const MAX_BODY = 200_000;
const ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789";

const enc = new TextEncoder();
const hex = (buf) => [...new Uint8Array(buf)].map((b) => b.toString(16).padStart(2, "0")).join("");
const json = (o, status = 200) =>
  new Response(JSON.stringify(o), { status, headers: { "content-type": "application/json; charset=utf-8", "cache-control": "no-store" } });

async function sha256hex(s) { return hex(await crypto.subtle.digest("SHA-256", enc.encode(s))); }
async function hmacHex(key, msg) {
  const k = await crypto.subtle.importKey("raw", enc.encode(key), { name: "HMAC", hash: "SHA-256" }, false, ["sign"]);
  return hex(await crypto.subtle.sign("HMAC", k, enc.encode(msg)));
}
function safeEq(a, b) {
  if (typeof a !== "string" || typeof b !== "string" || a.length !== b.length) return false;
  let d = 0;
  for (let i = 0; i < a.length; i++) d |= a.charCodeAt(i) ^ b.charCodeAt(i);
  return d === 0;
}
function randomText(n, alphabet) {
  const out = [];
  const bytes = new Uint8Array(n * 2);
  crypto.getRandomValues(bytes);
  for (const b of bytes) { if (b < 248) out.push(alphabet[b % alphabet.length]); if (out.length === n) break; }
  while (out.length < n) out.push(alphabet[crypto.getRandomValues(new Uint8Array(1))[0] % alphabet.length]);
  return out.join("");
}

export default {
  async fetch(req, env) {
    const u = new URL(req.url);
    if (!u.pathname.startsWith("/v1/")) return new Response("not found", { status: 404 });
    if (!env.ADMIN_KEY || env.ADMIN_KEY.length < 32) return json({ error: "not configured" }, 503);
    return env.CHAN.get(env.CHAN.idFromName("main")).fetch(req);
  },
};

export class Channel {
  constructor(state, env) {
    this.state = state;
    this.env = env;
    this.sql = state.storage.sql;
    this.sql.exec("CREATE TABLE IF NOT EXISTS kv (k TEXT PRIMARY KEY, v TEXT)");
    this.sql.exec("CREATE TABLE IF NOT EXISTS msgs (id INTEGER PRIMARY KEY AUTOINCREMENT, kind TEXT, ref INTEGER, ts INTEGER, body TEXT)");
    this.sql.exec("CREATE TABLE IF NOT EXISTS nonces (n TEXT PRIMARY KEY, ts INTEGER)");
    this.waiters = { cmd: new Set(), rep: new Set() };
  }

  get(k) { const r = this.sql.exec("SELECT v FROM kv WHERE k = ?", k).toArray(); return r.length ? r[0].v : null; }
  put(k, v) { this.sql.exec("INSERT INTO kv (k, v) VALUES (?, ?) ON CONFLICT(k) DO UPDATE SET v = excluded.v", k, String(v)); }
  del(k) { this.sql.exec("DELETE FROM kv WHERE k = ?", k); }

  wake(kind) { for (const w of this.waiters[kind]) w(); this.waiters[kind].clear(); }
  waitFor(kind, ms) {
    return new Promise((resolve) => {
      const done = () => { clearTimeout(t); this.waiters[kind].delete(done); resolve(); };
      const t = setTimeout(done, ms);
      this.waiters[kind].add(done);
    });
  }

  /** null when the request is correctly signed with `key`, otherwise a Response to return. */
  async verify(req, url, body, key) {
    if (!key) return json({ error: "not paired" }, 401);
    const ts = Number(req.headers.get("x-p-ts") || "0");
    const nonce = req.headers.get("x-p-nonce") || "";
    const sig = (req.headers.get("x-p-sig") || "").toLowerCase();
    const now = Date.now();
    if (!/^[A-Za-z0-9]{16,64}$/.test(nonce) || !/^[0-9a-f]{64}$/.test(sig)) return json({ error: "bad auth" }, 401);
    if (!Number.isFinite(ts) || Math.abs(now - ts) > SKEW_MS) return json({ error: "skew", now }, 401);
    const msg = `${ts}\n${nonce}\n${req.method}\n${url.pathname}${url.search}\n${await sha256hex(body)}`;
    if (!safeEq(await hmacHex(key, msg), sig)) return json({ error: "bad signature" }, 401);
    this.sql.exec("DELETE FROM nonces WHERE ts < ?", now - 2 * SKEW_MS);
    if (this.sql.exec("SELECT n FROM nonces WHERE n = ?", nonce).toArray().length) return json({ error: "replay" }, 401);
    this.sql.exec("INSERT INTO nonces (n, ts) VALUES (?, ?)", nonce, now);
    return null;
  }

  rows(kind, after, limit = 20) {
    return this.sql.exec("SELECT id, ref, ts, body FROM msgs WHERE kind = ? AND id > ? ORDER BY id LIMIT ?", kind, after, limit).toArray();
  }

  async fetch(req) {
    const url = new URL(req.url);
    const p = url.pathname;
    const body = req.method === "GET" ? "" : await req.text();
    if (body.length > MAX_BODY) return json({ error: "too big" }, 413);
    const data = () => { try { return JSON.parse(body || "{}"); } catch { return {}; } };
    const wait = Math.max(0, Math.min(25, Number(url.searchParams.get("wait") || "0"))) * 1000;
    const after = Math.max(0, Number(url.searchParams.get("after") || "0") | 0);

    // ---- pairing (no signature: the one-time code is the secret) ----
    if (p === "/v1/pair" && req.method === "POST") {
      const code = String(data().code || "").toUpperCase().replace(/[^A-Z0-9]/g, "");
      const pend = this.get("pair_code"), exp = Number(this.get("pair_exp") || 0);
      if (!pend || Date.now() > exp) { this.del("pair_code"); return json({ error: "no pairing open" }, 403); }
      const tries = Number(this.get("pair_tries") || 0) + 1;
      this.put("pair_tries", tries);
      if (!safeEq(code, pend)) {
        if (tries >= PAIR_MAX_TRIES) { this.del("pair_code"); }
        return json({ error: "wrong code" }, 403);
      }
      const key = randomText(48, "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789");
      this.put("dev_key", key);
      this.del("pair_code");
      this.put("paired_at", Date.now());
      return json({ key });
    }

    // ---- device (phone Tester) ----
    if (p.startsWith("/v1/dev/")) {
      const bad = await this.verify(req, url, body, this.get("dev_key"));
      if (bad) return bad;
      this.put("seen", Date.now());
      if (p === "/v1/dev/poll" && req.method === "GET") {
        let r = this.rows("cmd", after);
        if (!r.length && wait) { await this.waitFor("cmd", wait); r = this.rows("cmd", after); }
        return json({ now: Date.now(), cmds: r.map((x) => ({ id: x.id, ts: x.ts, cmd: x.body })) });
      }
      if (p === "/v1/dev/reply" && req.method === "POST") {
        const d = data();
        const r = this.sql.exec("INSERT INTO msgs (kind, ref, ts, body) VALUES ('rep', ?, ?, ?) RETURNING id",
          Number(d.ref || 0) | 0, Date.now(), String(d.text || "").slice(0, 60_000)).toArray();
        this.wake("rep");
        return json({ id: r[0].id });
      }
      return json({ error: "not found" }, 404);
    }

    // ---- admin (owner's controller) ----
    if (p.startsWith("/v1/admin/")) {
      const bad = await this.verify(req, url, body, this.env.ADMIN_KEY);
      if (bad) return bad;
      if (p === "/v1/admin/pair" && req.method === "POST") {
        const code = randomText(10, ALPHABET);
        this.put("pair_code", code); this.put("pair_exp", Date.now() + PAIR_TTL_MS); this.put("pair_tries", 0);
        return json({ code, expires_in_s: PAIR_TTL_MS / 1000 });
      }
      if (p === "/v1/admin/cmd" && req.method === "POST") {
        this.sql.exec("DELETE FROM msgs WHERE ts < ?", Date.now() - MSG_TTL_MS);
        const cmd = String(data().cmd || "").trim().slice(0, 4000);
        if (!cmd) return json({ error: "empty" }, 400);
        const r = this.sql.exec("INSERT INTO msgs (kind, ref, ts, body) VALUES ('cmd', 0, ?, ?) RETURNING id", Date.now(), cmd).toArray();
        this.wake("cmd");
        return json({ id: r[0].id });
      }
      if (p === "/v1/admin/replies" && req.method === "GET") {
        let r = this.rows("rep", after, 50);
        if (!r.length && wait) { await this.waitFor("rep", wait); r = this.rows("rep", after, 50); }
        return json({ now: Date.now(), replies: r.map((x) => ({ id: x.id, ref: x.ref, ts: x.ts, text: x.body })) });
      }
      if (p === "/v1/admin/status" && req.method === "GET") {
        const last = this.sql.exec("SELECT COALESCE(MAX(id), 0) AS m FROM msgs").toArray()[0].m;
        return json({ now: Date.now(), paired: !!this.get("dev_key"), seen: Number(this.get("seen") || 0), last_id: last,
          pairing_open: !!this.get("pair_code") && Date.now() < Number(this.get("pair_exp") || 0) });
      }
      if (p === "/v1/admin/wipe" && req.method === "POST") {
        this.sql.exec("DELETE FROM msgs"); this.sql.exec("DELETE FROM nonces");
        return json({ ok: true });
      }
      if (p === "/v1/admin/unpair" && req.method === "POST") {
        this.del("dev_key"); this.del("pair_code"); this.del("seen");
        return json({ ok: true });
      }
      return json({ error: "not found" }, 404);
    }
    return json({ error: "not found" }, 404);
  }
}
