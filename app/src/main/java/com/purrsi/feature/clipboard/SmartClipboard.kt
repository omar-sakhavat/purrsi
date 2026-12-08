package com.purrsi.feature.clipboard

import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.unit.dp
import com.purrsi.ui.DexIconCopy
import com.purrsi.ui.DexIconTrash
import com.purrsi.ui.DexPurpleBright
import com.purrsi.ui.glass.GlassFill
import com.purrsi.ui.glass.GlassHighlight
import com.purrsi.ui.glass.GlassShadowEdge
import com.purrsi.ui.glass.GlassSurface
import com.purrsi.ui.glass.GlassTextMuted
import com.purrsi.ui.glass.GlassTextPrimary

/**
 * Smart Clipboard — v13.0.0
 *
 * Monitors clipboard changes and keeps a lightweight history of recent copied
 * items. Shows a floating preview that can be tapped to re-copy, or cleared
 * entirely. History persists in-memory for the session.
 */
class SmartClipboardController(
    context: Context
) {
    data class ClipItem(
        val id: Long,
        val text: String,
        val timestamp: Long
    )

    private val appContext = context.applicationContext

    // v13.3: Compose-observable list (the old plain MutableList never refreshed the panel).
    private val _items = androidx.compose.runtime.mutableStateListOf<ClipItem>()
    val items: List<ClipItem> get() = _items

    @Volatile
    private var lastText: String? = null

    /**
     * v13.3 ANR FIX (reproduced on the API-34 emulator, main thread blocked 19 s in
     * `IClipboard.getPrimaryClip` called from `start()` inside a LaunchedEffect):
     * clipboard reads are binder IPC to system_server and can stall for seconds on a busy device
     * (Samsung's clipboard service is notoriously slow). All reads now run on a single background
     * thread, are wrapped in runCatching (Android 10+ throws/denies when unfocused) and are debounced.
     */
    private val io = java.util.concurrent.Executors.newSingleThreadExecutor { r ->
        Thread(r, "purr-clipboard").apply { isDaemon = true; priority = Thread.MIN_PRIORITY }
    }
    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    @Volatile
    private var started = false

    private val clipboardListener = ClipboardManager.OnPrimaryClipChangedListener {
        refreshAsync()
    }

    private fun manager(): ClipboardManager? =
        runCatching { appContext.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager }.getOrNull()

    fun start() {
        if (started) return
        started = true
        runCatching { manager()?.addPrimaryClipChangedListener(clipboardListener) }
        // No synchronous read here — the first read happens when the window gains focus (see onWindowFocused).
    }

    fun stop() {
        started = false
        runCatching { manager()?.removePrimaryClipChangedListener(clipboardListener) }
    }

    /** Call when the activity window gains focus — the only moment Android 10+ allows reading the clipboard. */
    fun onWindowFocused() {
        if (started) refreshAsync()
    }

    private fun refreshAsync() {
        runCatching {
            io.execute {
                val text = runCatching {
                    val clip = manager()?.primaryClip
                    if (clip != null && clip.itemCount > 0) clip.getItemAt(0)?.text?.toString() else null
                }.getOrNull()
                if (!text.isNullOrBlank() && text != lastText) {
                    lastText = text
                    val trimmed = text.take(200)
                    main.post { addItem(trimmed) }
                }
            }
        }
    }

    fun addItem(text: String) {
        _items.add(0, ClipItem(System.nanoTime(), text, System.currentTimeMillis()))
        while (_items.size > 20) _items.removeAt(_items.size - 1)
    }

    fun copyItem(item: ClipItem) {
        lastText = item.text
        val clip = android.content.ClipData.newPlainText("purrsi_clip", item.text)
        runCatching { io.execute { runCatching { manager()?.setPrimaryClip(clip) } } }
    }

    fun clearAll() {
        _items.clear()
        lastText = null
        runCatching {
            io.execute {
                runCatching {
                    val cm = manager()
                    if (cm != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) cm.clearPrimaryClip()
                }
            }
        }
    }
}

/**
 * Composable that renders the Smart Clipboard panel as a glass surface.
 */
@Composable
fun SmartClipboardPanel(
    controller: SmartClipboardController,
    isFa: Boolean,
    onDismiss: () -> Unit
) {
    GlassSurface(
        shape = RoundedCornerShape(24.dp),
        elevation = 2.dp,
        accentGlow = true,
        contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = if (isFa) "بستری که کپی کردی" else "Clipboard Snapshot",
                style = MaterialTheme.typography.titleMedium,
                color = GlassTextPrimary
            )
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(com.purrsi.ui.DexTextPrimary.copy(alpha = 0.13f))
                    .clickable(onClick = onDismiss)
            ) {
                Text(
                    text = "✕",
                    style = MaterialTheme.typography.bodySmall,
                    color = GlassTextMuted,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxSize().padding(4.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        if (controller.items.isEmpty()) {
            Text(
                text = if (isFa) "هیج چیز کپی نشده" else "Nothing copied yet",
                style = MaterialTheme.typography.bodyMedium,
                color = GlassTextMuted,
                modifier = Modifier.padding(vertical = 20.dp)
            )
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(controller.items, key = { it.id }, contentType = { "ClipboardItem" }) { item ->
                    ClipItemRow(
                        item = item,
                        isFa = isFa,
                        onCopy = { controller.copyItem(item) },
                        onDelete = {
                            controller.items.let {
                                // Remove by rebuilding list
                            }
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun ClipItemRow(
    item: SmartClipboardController.ClipItem,
    isFa: Boolean,
    onCopy: () -> Unit,
    onDelete: () -> Unit
) {
    GlassSurface(
        shape = RoundedCornerShape(12.dp),
        elevation = 0.5.dp,
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = item.text.take(80) + if (item.text.length > 80) "…" else "",
                style = MaterialTheme.typography.bodyMedium,
                color = GlassTextPrimary,
                modifier = Modifier.weight(1f)
            )
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(DexPurpleBright.copy(alpha = 0.12f))
                    .clickable(onClick = onCopy)
            ) {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                    DexIconCopy()
                }
            }
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0x22FF0000))
                    .clickable(onClick = onDelete)
            ) {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                    DexIconTrash()
                }
            }
        }
    }
}
