// Purrsi update server (Cloudflare Worker + one SQLite Durable Object). Free plan friendly.
//
//   GET  /v1/latest?channel=stable&abi=arm64-v8a -> 200 release metadata + matching APK fields
//                                          204 when nothing is published yet
//   POST /v1/publish   (Authorization: Bearer <PUBLISH_KEY>)   body = the same JSON (+ "channel")
//                                       -> called by GitHub Actions right after a v* release is published
//   GET  /v1/health                     -> {"ok":true}
//
// The app never trusts this server alone: it re-checks the APK's SHA-256, package name, versionCode and that it is
// signed with the same key as the installed app before it starts the system installer.
// Only https downloads on GitHub's release hosts are accepted.

const MAX_BODY = 8 * 1024;
const CHANNELS = new Set(["stable", "beta"]);

function json(obj, status = 200, extra = {}) {
  return new Response(JSON.stringify(obj), {
    status,
    headers: { "content-type": "application/json; charset=utf-8", "x-content-type-options": "nosniff", ...extra },
  });
}

function safeEq(a, b) {
  if (typeof a !== "string" || typeof b !== "string" || a.length !== b.length) return false;
  let r = 0;
  for (let i = 0; i < a.length; i++) r |= a.charCodeAt(i) ^ b.charCodeAt(i);
  return r === 0;
}

function trustedUrl(s) {
  try {
    const u = new URL(s);
    if (u.protocol !== "https:") return false;
    const h = u.hostname.toLowerCase();
    return h === "github.com" || h === "objects.githubusercontent.com" || h === "release-assets.githubusercontent.com";
  } catch { return false; }
}

const ABIS = ["legacy", "arm64-v8a", "armeabi-v7a"];

function clean(d) {
  const vc = Number(d.versionCode);
  const out = {
    versionCode: Number.isInteger(vc) && vc > 0 && vc < 2_000_000_000 ? vc : 0,
    versionName: String(d.versionName || "").slice(0, 32),
    notes_fa: String(d.notes_fa || "").slice(0, 1500),
    notes_en: String(d.notes_en || "").slice(0, 1500),
    publishedAt: new Date().toISOString(),
    variants: {},
  };
  if (!out.versionCode) return [null, "bad versionCode"];
  if (!/^[0-9][0-9A-Za-z.\-+]{0,31}$/.test(out.versionName)) return [null, "bad versionName"];
  if (!d.variants || typeof d.variants !== "object" || Array.isArray(d.variants)) return [null, "variants required"];
  for (const abi of ABIS) {
    const v = d.variants[abi];
    if (!v || typeof v !== "object") return [null, "missing ABI variant: " + abi];
    const variant = {
      url: String(v.url || ""),
      sha256: String(v.sha256 || "").toLowerCase(),
      size: Math.max(0, Number(v.size) | 0),
    };
    if (!trustedUrl(variant.url)) return [null, "variant URL must be https on github.com: " + abi];
    if (!/^[0-9a-f]{64}$/.test(variant.sha256)) return [null, "bad variant sha256: " + abi];
    if (variant.size < 1_000_000 || variant.size > 200_000_000) return [null, "bad variant size: " + abi];
    out.variants[abi] = variant;
  }
  return [out, null];
}

export default {
  async fetch(req, env) {
    const u = new URL(req.url);
    if (u.pathname === "/v1/health") return json({ ok: true });
    if (!u.pathname.startsWith("/v1/")) return new Response("not found", { status: 404 });
    if (!env.PUBLISH_KEY || env.PUBLISH_KEY.length < 32) return json({ error: "not configured" }, 503);
    return env.REL.get(env.REL.idFromName("main")).fetch(req);
  },
};

export class Releases {
  constructor(state, env) {
    this.env = env;
    this.sql = state.storage.sql;
    this.sql.exec("CREATE TABLE IF NOT EXISTS rel (channel TEXT PRIMARY KEY, body TEXT, vc INTEGER)");
  }

  async fetch(req) {
    const url = new URL(req.url);
    const channel = (url.searchParams.get("channel") || "stable").toLowerCase();
    if (!CHANNELS.has(channel)) return json({ error: "bad channel" }, 400);

    if (url.pathname === "/v1/latest" && req.method === "GET") {
      const abi = (url.searchParams.get("abi") || "legacy").toLowerCase();
      if (!ABIS.includes(abi)) return json({ error: "unsupported or missing ABI" }, 400);
      const r = this.sql.exec("SELECT body FROM rel WHERE channel = ?", channel).toArray();
      if (!r.length) return new Response(null, { status: 204, headers: { "cache-control": "public, max-age=120" } });
      const release = JSON.parse(r[0].body);
      // Preserve the old single-APK response for existing clients while the first ABI-aware release is rolled out.
      if (!release.variants) {
        if (abi !== "legacy") return json({ error: "ABI variants not published yet", abi }, 404, { "cache-control": "no-store" });
        return json(release, 200, { "cache-control": "public, max-age=120" });
      }
      const variant = release.variants[abi];
      if (!variant) return json({ error: "variant unavailable", abi }, 404, { "cache-control": "no-store" });
      return json({ ...release, ...variant, abi, variants: undefined }, 200, { "cache-control": "public, max-age=120" });
    }

    if (url.pathname === "/v1/publish" && req.method === "POST") {
      const auth = req.headers.get("authorization") || "";
      if (!safeEq(auth, "Bearer " + this.env.PUBLISH_KEY)) return json({ error: "unauthorized" }, 401);
      const body = await req.text();
      if (body.length > MAX_BODY) return json({ error: "too big" }, 413);
      let d;
      try { d = JSON.parse(body); } catch { return json({ error: "bad json" }, 400); }
      const ch = String(d.channel || channel).toLowerCase();
      if (!CHANNELS.has(ch)) return json({ error: "bad channel" }, 400);
      const [rel, err] = clean(d);
      if (err) return json({ error: err }, 400);
      const cur = this.sql.exec("SELECT vc FROM rel WHERE channel = ?", ch).toArray();
      if (cur.length && cur[0].vc > rel.versionCode && !d.force) return json({ error: "older than current", current: cur[0].vc }, 409);
      this.sql.exec(
        "INSERT INTO rel (channel, body, vc) VALUES (?, ?, ?) ON CONFLICT(channel) DO UPDATE SET body = excluded.body, vc = excluded.vc",
        ch, JSON.stringify(rel), rel.versionCode,
      );
      return json({ ok: true, channel: ch, versionCode: rel.versionCode });
    }
    return json({ error: "not found" }, 404);
  }
}
