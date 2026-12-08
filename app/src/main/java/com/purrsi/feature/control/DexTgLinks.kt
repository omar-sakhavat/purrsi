package com.purrsi.feature.control

import android.content.Context
import android.net.Uri
import android.provider.ContactsContract
import com.purrsi.feature.offline.DexLocalBrain

/**
 * v14.2.7 — the fastest way into a Telegram chat: Telegram for Android puts every Telegram contact into the phone's
 * contacts (mimetype ".../vnd.org.telegram.messenger.android.profile", DATA1 = Telegram user id) and registers its
 * own sync account named after the signed-in user's id (account type "org.telegram.messenger").
 * `tg://openmessage?user_id=<id>` then opens that chat straight away — no search, no network lookup by phone — and the
 * owner's own id opens «Saved Messages». Everything is read on the phone (needs READ_CONTACTS) and nothing goes out.
 */
object DexTgLinks {
    const val ACCOUNT_TYPE = "org.telegram.messenger"
    const val PROFILE_MIME = "vnd.android.cursor.item/vnd.org.telegram.messenger.android.profile"

    data class TgContact(val name: String, val userId: Long)

    private val SELF_WORDS = listOf(
        "saved messages", "saved message", "saved", "my saved", "myself", "me", "self",
        "پیام های ذخیره شده", "پیامهای ذخیره شده", "پیام ذخیره شده", "پیام های ذخیره", "ذخیره شده", "ذخیره شده ها",
        "سیو شده", "سیو مسیج", "سیو مسیجز", "خودم", "به خودم", "برای خودم", "خود"
    )

    /** «پیام‌های ذخیره‌شده» / Saved Messages / myself. */
    fun isSelf(who: String): Boolean {
        val n = DexLocalBrain.normalize(who).replace('\u200c', ' ').replace(Regex("\\s+"), " ").trim()
        return n.isNotEmpty() && SELF_WORDS.any { n == it }
    }

    /** True when [goal] talks about Saved Messages (used by the agent's quick start). */
    fun mentionsSaved(goal: String): Boolean {
        val n = DexLocalBrain.normalize(goal).replace('\u200c', ' ').replace(Regex("\\s+"), " ").lowercase()
        return listOf("saved messages", "saved message", "پیام های ذخیره شده", "پیامهای ذخیره شده", "پیام ذخیره شده", "سیو مسیج").any { n.contains(it) }
    }

    /** The signed-in Telegram user's id, from Telegram's own sync account (null if Telegram doesn't sync contacts). */
    fun selfId(c: Context): Long? = runCatching {
        c.contentResolver.query(
            ContactsContract.RawContacts.CONTENT_URI, arrayOf(ContactsContract.RawContacts.ACCOUNT_NAME),
            ContactsContract.RawContacts.ACCOUNT_TYPE + "=?", arrayOf(ACCOUNT_TYPE), null
        )?.use { cur -> if (cur.moveToFirst()) cur.getString(0)?.trim()?.toLongOrNull()?.takeIf { it > 0 } else null }
    }.getOrNull()

    fun contacts(c: Context): List<TgContact> = runCatching {
        val out = ArrayList<TgContact>()
        c.contentResolver.query(
            ContactsContract.Data.CONTENT_URI, arrayOf(ContactsContract.Data.DISPLAY_NAME, ContactsContract.Data.DATA1),
            ContactsContract.Data.MIMETYPE + "=?", arrayOf(PROFILE_MIME), null
        )?.use { cur ->
            while (cur.moveToNext() && out.size < 5_000) {
                val n = cur.getString(0) ?: continue
                val id = cur.getString(1)?.trim()?.toLongOrNull() ?: continue
                if (id > 0) out += TgContact(n, id)
            }
        }
        out.distinctBy { it.userId }
    }.getOrDefault(emptyList())

    /** The Telegram user id for a spoken name ("me" / Saved Messages → the owner). */
    fun userId(c: Context, who: String): Long? {
        if (isSelf(who)) return selfId(c)
        val all = contacts(c)
        val name = DexControlIntents.bestContact(who, all.map { it.name }.distinct()) ?: return null
        return all.firstOrNull { it.name == name }?.userId
    }

    fun openMessageUri(id: Long): Uri = Uri.parse("tg://openmessage?user_id=$id")

    /** A Telegram contact whose name appears inside [goal] (longest match), for the agent's quick start. */
    fun contactInGoal(c: Context, goal: String): TgContact? {
        val g = " " + DexLocalBrain.normalize(goal) + " "
        val skip = setOf("telegram", "تلگرام", "saved messages", "telegram notifications")
        return contacts(c).filter { it.name.length >= 3 && DexLocalBrain.normalize(it.name) !in skip && g.contains(" " + DexLocalBrain.normalize(it.name) + " ") }.maxByOrNull { it.name.length }
    }
}
