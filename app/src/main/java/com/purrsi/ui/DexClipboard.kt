package com.purrsi.ui

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.PersistableBundle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext

/**
 * v13.2: Non-deprecated, synchronous clipboard access for Compose call sites.
 *
 * Replaces Compose's deprecated `LocalClipboardManager` without converting every call site to the
 * suspend-only `LocalClipboard` API (which would change control flow in click handlers). Backed directly
 * by the platform [ClipboardManager], so behaviour is identical to the old Compose wrapper.
 */
class DexClipboard(private val context: Context) {

    private val manager: ClipboardManager?
        get() = context.getSystemService(ClipboardManager::class.java)

    /** First clipboard item coerced to text, or null when empty / unavailable. */
    fun getText(): String? = runCatching {
        val clip = manager?.primaryClip ?: return null
        if (clip.itemCount == 0) return null
        clip.getItemAt(0)?.coerceToText(context)?.toString()
    }.getOrNull()

    /**
     * Copies plain text. Pass [sensitive] = true for secrets so Android 13+ hides the content in the
     * clipboard preview overlay.
     */
    fun setText(text: String, sensitive: Boolean = false) {
        runCatching {
            val clip = ClipData.newPlainText("Purrsi", text)
            if (sensitive && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                clip.description.extras = PersistableBundle().apply {
                    putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
                }
            }
            manager?.setPrimaryClip(clip)
        }
    }
}

@Composable
fun rememberDexClipboard(): DexClipboard {
    val context = LocalContext.current
    return remember(context) { DexClipboard(context.applicationContext) }
}
