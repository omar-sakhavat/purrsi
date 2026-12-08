package com.purrsi.core

import android.os.Handler
import android.os.Looper
import java.util.concurrent.CopyOnWriteArraySet

/**
 * v13.8 — tells the overlay service whether the main Purrsi app is on screen. While it is, the floating pet
 * steps aside (fades out, touches pass through) so it never covers the big Purrsi in the home hero circle.
 */
object DexAppVisibility {
    @Volatile
    var isAppInForeground: Boolean = false
        private set

    private val listeners = CopyOnWriteArraySet<(Boolean) -> Unit>()
    private val main = Handler(Looper.getMainLooper())

    fun addListener(l: (Boolean) -> Unit) { listeners += l }
    fun removeListener(l: (Boolean) -> Unit) { listeners -= l }

    fun set(foreground: Boolean) {
        if (isAppInForeground == foreground) return
        isAppInForeground = foreground
        main.post { listeners.forEach { runCatching { it(foreground) } } }
    }
}
