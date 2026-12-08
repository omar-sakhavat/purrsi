package com.purrsi.tester

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * The Cloudflare side of the Tester (owner's own Worker, tools/test-channel/worker.js).
 *  - pairing: the owner pastes "<host>#<ONE-TIME-CODE>" once; the Worker swaps the code for a random device key
 *    (sealed in AndroidKeyStore by TesterStore). The code dies after use / 15 min / 5 wrong tries.
 *  - every request is HMAC-SHA256 signed (timestamp + single-use nonce + method + path + body hash);
 *    the device key can only read commands and post results — only the owner's admin key can queue commands.
 *  - long-poll: a command reaches the phone in ~1 s instead of the 6–15 s GitHub polling.
 */
class CloudflareChannel(val base: String, private val key: String) {

    data class Cmd(val id: Long, val ts: Long, val cmd: String)
    data class Poll(val now: Long, val cmds: List<Cmd>)

    @Volatile private var skewMs = 0L

    private fun req(method: String, pathQ: String, body: String, readTimeoutMs: Int): Pair<Int, String> {
        val ts = System.currentTimeMillis() + skewMs
        val nonce = nonce()
        val conn = URL(base + pathQ).openConnection() as HttpURLConnection
        conn.requestMethod = method
        conn.connectTimeout = 15_000
        conn.readTimeout = readTimeoutMs
        conn.setRequestProperty("User-Agent", "Purrsi-Tester")
        conn.setRequestProperty("X-P-Ts", ts.toString())
        conn.setRequestProperty("X-P-Nonce", nonce)
        conn.setRequestProperty("X-P-Sig", sign(key, ts, nonce, method, pathQ, body))
        if (method != "GET") {
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        }
        val code = conn.responseCode
        val text = runCatching { (if (code in 200..299) conn.inputStream else conn.errorStream)?.bufferedReader()?.use { it.readText() } }.getOrNull().orEmpty()
        conn.disconnect()
        return code to text
    }

    /** Signed call; on a clock-skew refusal it adopts the Worker's clock once and retries. */
    private fun signed(method: String, pathQ: String, body: String = "", readTimeoutMs: Int = 20_000): Pair<Int, String> {
        val r = req(method, pathQ, body, readTimeoutMs)
        if (r.first == 401) {
            val o = runCatching { JSONObject(r.second) }.getOrNull()
            if (o != null && o.optString("error") == "skew" && o.optLong("now") > 0) {
                skewMs = o.optLong("now") - System.currentTimeMillis()
                return req(method, pathQ, body, readTimeoutMs)
            }
        }
        return r
    }

    /** Waits up to [waitS] s on the Worker for commands newer than [after]. */
    fun poll(after: Long, waitS: Int = 20): Poll {
        val (code, txt) = signed("GET", "/v1/dev/poll?after=$after&wait=$waitS", readTimeoutMs = (waitS + 15) * 1000)
        if (code == 401) throw SecurityException("unpaired or bad key — pair again")
        if (code != 200) error("HTTP $code")
        return parsePoll(txt)
    }

    fun reply(ref: Long, text: String) {
        val body = JSONObject().put("ref", ref).put("text", text.take(60_000)).toString()
        signed("POST", "/v1/dev/reply", body)
    }

    companion object {
        private val rnd = SecureRandom()
        private const val NONCE_CHARS = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789"

        fun nonce(): String = buildString { repeat(24) { append(NONCE_CHARS[rnd.nextInt(NONCE_CHARS.length)]) } }

        fun hexOf(b: ByteArray) = b.joinToString("") { "%02x".format(it) }

        /** Pure: must match worker.js `verify` and tools/test-channel/ctl.py `sign`. */
        fun sign(key: String, ts: Long, nonce: String, method: String, pathQ: String, body: String): String {
            val bodyHash = hexOf(MessageDigest.getInstance("SHA-256").digest(body.toByteArray(Charsets.UTF_8)))
            val msg = "$ts\n$nonce\n$method\n$pathQ\n$bodyHash"
            val mac = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(key.toByteArray(Charsets.UTF_8), "HmacSHA256")) }
            return hexOf(mac.doFinal(msg.toByteArray(Charsets.UTF_8)))
        }

        /** Pure: "<host>#<code>" (with or without https://) → (https base URL, code), or null if malformed. */
        fun parsePairing(raw: String): Pair<String, String>? {
            val s = raw.trim().replace(Regex("\\s+"), "")
            val hash = s.lastIndexOf('#')
            if (hash <= 0) return null
            var host = s.substring(0, hash).removePrefix("https://").trimEnd('/')
            if (host.startsWith("http://") || host.contains('/') || host.contains('@')) return null
            if (!Regex("^[A-Za-z0-9.-]{4,253}$").matches(host) || !host.contains('.')) return null
            host = host.lowercase()
            val code = s.substring(hash + 1).uppercase().filter { it.isLetterOrDigit() }
            if (code.length != 10) return null
            return "https://$host" to code
        }

        /** Swaps the one-time code for the device key (no signature: the code is the secret). */
        fun pair(base: String, code: String): String {
            val conn = URL("$base/v1/pair").openConnection() as HttpURLConnection
            conn.requestMethod = "POST"
            conn.connectTimeout = 15_000
            conn.readTimeout = 20_000
            conn.doOutput = true
            conn.setRequestProperty("User-Agent", "Purrsi-Tester")
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            conn.outputStream.use { it.write(JSONObject().put("code", code).toString().toByteArray(Charsets.UTF_8)) }
            val c = conn.responseCode
            val txt = runCatching { (if (c in 200..299) conn.inputStream else conn.errorStream)?.bufferedReader()?.use { it.readText() } }.getOrNull().orEmpty()
            conn.disconnect()
            if (c != 200) error(runCatching { JSONObject(txt).optString("error") }.getOrNull()?.ifBlank { null } ?: "HTTP $c")
            return JSONObject(txt).getString("key").also { require(it.length >= 32) { "short key" } }
        }

        fun parsePoll(txt: String): Poll {
            val o = JSONObject(txt)
            val arr = o.optJSONArray("cmds")
            val cmds = if (arr == null) emptyList() else (0 until arr.length()).map { arr.getJSONObject(it) }
                .map { Cmd(it.getLong("id"), it.optLong("ts"), it.optString("cmd")) }.sortedBy { it.id }
            return Poll(o.optLong("now", System.currentTimeMillis()), cmds)
        }
    }
}
