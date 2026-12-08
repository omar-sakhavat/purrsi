/**
 * Purrsi — Free Cloudflare Worker No-VPN Relay for Google Gemini (REST + Live Voice WebSocket)
 *
 * Deploy in 60 seconds (free tier: 100,000 requests/day):
 * 1. https://dash.cloudflare.com -> Workers & Pages -> Create Worker
 * 2. Paste this file, click "Deploy", copy the Worker URL (e.g. https://purrsi-relay.yourname.workers.dev)
 * 3. RECOMMENDED: Worker -> Settings -> Variables and Secrets -> add secret RELAY_SECRET (any long random
 *    string). Then use https://purrsi-relay.yourname.workers.dev/<RELAY_SECRET> as the relay URL.
 * 4. Purrsi app -> Settings -> Advanced network settings (Proxy / Relay) -> paste the URL and Save.
 *
 * The API key is sent only in the x-goog-api-key header (never in the URL), and this Worker forwards it
 * untouched to Google; it does not log or store anything.
 */
export default {
  async fetch(request, env) {
    const u = new URL(request.url);
    // v13.2: optional shared secret. In Cloudflare -> Worker -> Settings -> Variables, add RELAY_SECRET.
    // Then set the app's relay URL to https://YOUR-WORKER.workers.dev/YOUR_SECRET
    // Without it this Worker is an open relay that anyone who finds the URL can use.
    const secret = (env && env.RELAY_SECRET) ? String(env.RELAY_SECRET) : "";
    let path = u.pathname;
    if (secret) {
      const prefix = "/" + secret;
      if (path !== prefix && !path.startsWith(prefix + "/")) {
        return new Response("Not found", { status: 404 });
      }
      path = path.slice(prefix.length) || "/";
    }
    if (path === "/" || path === "/health") {
      return new Response(JSON.stringify({ ok: true, relay: "Purrsi-Relay-v13.2", ws: true, locked: !!secret }), {
        headers: { "Content-Type": "application/json" }
      });
    }
    const target = new URL(path + u.search, "https://generativelanguage.googleapis.com");
    if ((request.headers.get("Upgrade") || "").toLowerCase() === "websocket") {
      return fetch(target.toString(), request);
    }
    const h = new Headers(request.headers);
    h.set("Host", "generativelanguage.googleapis.com");
    h.set("Accept-Language", "en-US,en;q=0.9");
    h.delete("cf-connecting-ip");
    h.delete("cf-ipcountry");
    h.delete("x-forwarded-for");
    h.delete("x-real-ip");
    return fetch(new Request(target.toString(), {
      method: request.method,
      headers: h,
      body: request.method !== "GET" && request.method !== "HEAD" ? request.body : null,
      redirect: "follow"
    }));
  }
};
