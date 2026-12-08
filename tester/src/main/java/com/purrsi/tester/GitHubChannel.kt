package com.purrsi.tester

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * The GitHub side of the Tester. Security rules (all enforced here, pure checks are unit-testable):
 *  - the repo must be PRIVATE (a public repo would let strangers comment);
 *  - only comments written by the repo OWNER (login match AND author_association == OWNER) are run;
 *  - acting commands that waited more than 2 minutes are skipped.
 */
class GitHubChannel(private val token: String, val repo: String) {

    data class Comment(val id: Long, val author: String, val association: String, val createdAt: Long, val body: String)

    var owner: String = ""
        private set

    private fun req(method: String, path: String, body: JSONObject? = null): Pair<Int, String> {
        require(path.startsWith("/")) { "bad path" }
        val conn = URL("https://api.github.com$path").openConnection() as HttpURLConnection
        conn.requestMethod = method
        conn.connectTimeout = 15_000
        conn.readTimeout = 20_000
        conn.setRequestProperty("Authorization", "Bearer " + token.filter { it.code in 0x21..0x7e })
        conn.setRequestProperty("Accept", "application/vnd.github+json")
        conn.setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
        conn.setRequestProperty("User-Agent", "Purrsi-Tester")
        if (body != null) {
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
        }
        val code = conn.responseCode
        val text = runCatching { (if (code in 200..299) conn.inputStream else conn.errorStream)?.bufferedReader()?.use { it.readText() } }.getOrNull().orEmpty()
        conn.disconnect()
        return code to text
    }

    /** Reads the repo: refuses public repos, remembers the owner login. */
    fun checkRepo(): String? {
        if (!validRepo(repo)) return "repo must look like owner/name"
        val (code, txt) = req("GET", "/repos/$repo")
        if (code != 200) return "GitHub HTTP $code for the repo (token needs Issues read/write)"
        val o = JSONObject(txt)
        if (!o.optBoolean("private", false)) return "refused: the repo is PUBLIC — use your private repo"
        owner = o.optJSONObject("owner")?.optString("login").orEmpty()
        return if (owner.isBlank()) "no owner" else null
    }

    fun findOrCreateIssue(cached: Int): Int {
        if (cached > 0) {
            val (code, txt) = req("GET", "/repos/$repo/issues/$cached")
            if (code == 200 && JSONObject(txt).optString("state") == "open") return cached
        }
        val (code, txt) = req("GET", "/repos/$repo/issues?state=open&per_page=100")
        if (code != 200) error("HTTP $code listing issues")
        val arr = JSONArray(txt)
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            if (o.optString("title") == ISSUE_TITLE && !o.has("pull_request")) return o.getInt("number")
        }
        val (c2, t2) = req("POST", "/repos/$repo/issues", JSONObject().put("title", ISSUE_TITLE).put("body", "Remote test channel for Purrsi Tester (owner-only)."))
        if (c2 !in 200..299) error("HTTP $c2 creating issue")
        return JSONObject(t2).getInt("number")
    }

    fun comments(issue: Int, sinceMs: Long): List<Comment> {
        val (code, txt) = req("GET", "/repos/$repo/issues/$issue/comments?per_page=100&since=${iso(sinceMs)}")
        if (code != 200) return emptyList()
        val arr = JSONArray(txt)
        return (0 until arr.length()).map { arr.getJSONObject(it) }.map { o ->
            Comment(
                o.getLong("id"),
                o.optJSONObject("user")?.optString("login").orEmpty(),
                o.optString("author_association"),
                parseIso(o.optString("created_at")),
                o.optString("body")
            )
        }.sortedBy { it.id }
    }

    fun post(issue: Int, text: String) {
        req("POST", "/repos/$repo/issues/$issue/comments", JSONObject().put("body", text.take(60_000)))
    }

    companion object {
        const val ISSUE_TITLE = "Dex QA Agent channel"

        fun validRepo(r: String) = Regex("^[A-Za-z0-9-]{1,39}/[A-Za-z0-9._-]{1,100}$").matches(r) &&
            r.substringAfter('/').trim('.').isNotEmpty()

        /** Pure: is this comment allowed to drive the phone? */
        fun isOwnerCommand(c: Comment, owner: String): Boolean =
            owner.isNotBlank() && c.author.equals(owner, ignoreCase = true) && c.association == "OWNER" &&
                c.body.trim().startsWith("/dex")

        /** Pure: commands that act on the phone are skipped when they waited too long (e.g. the Tester was off). */
        fun isStaleActing(cmd: String, ageMs: Long): Boolean {
            val c = cmd.trim().lowercase(Locale.US)
            val acting = c.startsWith("agent") || c.startsWith("phonerun") || c.startsWith("phonedo")
            return acting && ageMs > 2 * 60_000L
        }

        fun fence(s: String) = "```\n" + s.replace("```", "'''") + "\n```"

        private fun fmt() = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
        fun iso(ms: Long): String = fmt().format(Date(ms))
        fun parseIso(s: String): Long = runCatching { fmt().parse(s)?.time ?: 0L }.getOrDefault(0L)
    }
}
