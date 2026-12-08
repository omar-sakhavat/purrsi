package com.purrsi.tester

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri

/** Talks to the installed Purrsi test build through its signature-protected test channel. */
object PurrsiLink {
    private val URI: Uri = Uri.parse("content://app.purrsi.qa")

    /** "on" / "off" + Purrsi's version, or a readable reason why it can't be reached. */
    fun ping(c: Context): String = call(c, "ping", null) { b -> "${b.getString("out")} — ${b.getString("version").orEmpty()}" }

    fun run(c: Context, cmd: String): String = call(c, "dex", cmd) { b -> b.getString("out").orEmpty() }

    /** Captures a bounded JPEG from Purrsi's accessibility service; null means the reason is in message. */
    fun screenshot(c: Context): Pair<String, Bitmap?> {
        return try {
            val b = c.contentResolver.call(URI, "screenshot", null, null)
                ?: return "Purrsi didn't answer" to null
            val bytes = b.getByteArray("screenshot_jpeg")
            val bitmap = bytes?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
            b.getString("out").orEmpty() to bitmap
        } catch (e: SecurityException) {
            "refused: Tester and Purrsi must be signed with the same key" to null
        } catch (e: IllegalArgumentException) {
            "Purrsi test build not found" to null
        } catch (e: Exception) {
            "screenshot error: ${e.javaClass.simpleName}" to null
        }
    }

    private fun call(c: Context, method: String, arg: String?, read: (android.os.Bundle) -> String): String = try {
        val b = c.contentResolver.call(URI, method, arg, null)
        if (b == null) "Purrsi didn't answer" else read(b)
    } catch (e: SecurityException) {
        "refused: the Tester and Purrsi are not signed with the same key"
    } catch (e: IllegalArgumentException) {
        "Purrsi test build not found (official builds have no test channel)"
    } catch (e: Exception) {
        "error: ${e.javaClass.simpleName}"
    }
}
