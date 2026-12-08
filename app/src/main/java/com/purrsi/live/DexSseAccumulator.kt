package com.purrsi.live

import org.json.JSONArray
import org.json.JSONObject

/**
 * v14.3.4 — merges a Gemini `:streamGenerateContent?alt=sse` reply.
 * Each `data: {…}` line is one GenerateContentResponse chunk; the text is the sum of the chunks' text parts
 * (thought parts are skipped). finishReason / grounding / usage only come with the LAST chunk, so [body] returns that
 * last chunk with the full text put back in → the same shape as a normal generateContent reply.
 * A proxy that ignored `alt=sse` and sent the plain JSON array (or one object) is handled too.
 */
class DexSseAccumulator {
    private val text = StringBuilder()
    private var last: JSONObject? = null
    private val raw = StringBuilder()
    var chunks = 0
        private set

    /** Feed one line; true when the text grew. */
    fun feed(line: String): Boolean {
        if (!line.startsWith("data:")) {
            if (last == null && raw.length < 2_000_000) raw.append(line).append('\n')
            return false
        }
        val js = line.removePrefix("data:").trim()
        if (js.isEmpty() || js == "[DONE]") return false
        val o = runCatching { JSONObject(js) }.getOrNull() ?: return false
        return take(o)
    }

    private fun take(o: JSONObject): Boolean {
        chunks++
        last = o
        val parts = o.optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts") ?: return false
        var grew = false
        for (i in 0 until parts.length()) {
            val p = parts.optJSONObject(i) ?: continue
            if (p.optBoolean("thought", false)) continue
            val t = if (p.has("text") && !p.isNull("text")) p.optString("text", "") else ""
            if (t.isNotEmpty()) { text.append(t); grew = true }
        }
        return grew
    }

    fun text(): String = text.toString()

    /** The merged reply in generateContent shape (or the raw body when nothing could be parsed). */
    fun body(): String {
        if (last == null) {
            val r = raw.toString().trim()
            when {
                r.startsWith("[") -> runCatching { JSONArray(r) }.getOrNull()?.let { a ->
                    for (i in 0 until a.length()) a.optJSONObject(i)?.let { take(it) }
                }
                r.startsWith("{") -> runCatching { JSONObject(r) }.getOrNull()?.let { take(it) }
            }
            if (last == null) return r
        }
        val l = JSONObject(last.toString())
        val cands = l.optJSONArray("candidates") ?: JSONArray().also { l.put("candidates", it) }
        val cand = cands.optJSONObject(0) ?: JSONObject().also { cands.put(0, it) }
        val content = cand.optJSONObject("content") ?: JSONObject().also { cand.put("content", it) }
        content.put("parts", JSONArray().put(JSONObject().put("text", text.toString())))
        if (!content.has("role")) content.put("role", "model")
        return l.toString()
    }

    companion object {
        private val fullTag = Regex("\\[ACTION:[^\\]]*\\]")
        private val openTag = Regex("\\[(?:A(?:C(?:T(?:I(?:O(?:N(?::[^\\]]*)?)?)?)?)?)?)?$")

        /** What the chat may show while the reply is still arriving: action tags (complete or half-arrived) hidden. */
        fun preview(raw: String): String = raw.replace(fullTag, "").replace(openTag, "").trimEnd()
    }
}
