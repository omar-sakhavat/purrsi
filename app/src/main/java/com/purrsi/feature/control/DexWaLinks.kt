package com.purrsi.feature.control

import android.content.Context
import android.provider.ContactsContract

/**
 * v14.2.8 — the exact WhatsApp id of a contact. WhatsApp puts every WhatsApp user from the address book into the
 * phone's contacts (account type "com.whatsapp", mimetype ".../vnd.com.whatsapp.profile", DATA1 = "<number>@s.whatsapp.net"),
 * so the right international number is read from there instead of guessing a country code from "07…" / "09…".
 * Read on the phone only (READ_CONTACTS); nothing goes out.
 */
object DexWaLinks {
    const val PROFILE_MIME = "vnd.android.cursor.item/vnd.com.whatsapp.profile"
    const val PROFILE_MIME_W4B = "vnd.android.cursor.item/vnd.com.whatsapp.w4b.profile"

    data class WaContact(val name: String, val jid: String)

    /** "93700123456@s.whatsapp.net" → "93700123456" (null for groups / odd values). */
    fun numberOfJid(jid: String): String? {
        val j = jid.trim()
        if (!j.endsWith("@s.whatsapp.net")) return null
        return j.substringBefore('@').takeIf { n -> n.length in 7..15 && n.all { it.isDigit() } }
    }

    fun jidOf(number: String) = "$number@s.whatsapp.net"

    fun contacts(c: Context): List<WaContact> = runCatching {
        val out = ArrayList<WaContact>()
        c.contentResolver.query(
            ContactsContract.Data.CONTENT_URI, arrayOf(ContactsContract.Data.DISPLAY_NAME, ContactsContract.Data.DATA1),
            ContactsContract.Data.MIMETYPE + "=? OR " + ContactsContract.Data.MIMETYPE + "=?", arrayOf(PROFILE_MIME, PROFILE_MIME_W4B), null
        )?.use { cur ->
            while (cur.moveToNext() && out.size < 5_000) {
                val n = cur.getString(0) ?: continue
                val j = cur.getString(1)?.trim() ?: continue
                if (numberOfJid(j) != null) out += WaContact(n, j)
            }
        }
        out.distinctBy { it.jid }
    }.getOrDefault(emptyList())

    /** The WhatsApp number (no +) for a spoken name, or null when WhatsApp doesn't list that person. */
    fun number(c: Context, who: String): String? {
        if (who.isBlank()) return null
        val all = contacts(c)
        if (all.isEmpty()) return null
        val name = DexControlIntents.bestContact(who, all.map { it.name }.distinct()) ?: return null
        return all.firstOrNull { it.name == name }?.jid?.let { numberOfJid(it) }
    }

    /** Exact WhatsApp number first, the guessed one from the phone contact otherwise. */
    fun numberOrGuess(c: Context, who: String, phoneNumber: String?): String =
        number(c, who) ?: phoneNumber?.let { DexMessaging.waNumber(it) }.orEmpty()
}
