package com.purrsi.feature.chat

import android.content.Context
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.purrsi.data.PurrsiPreferences
import com.purrsi.ui.DexPurple
import com.purrsi.ui.DexPurpleBright
import com.purrsi.ui.glass.GlassFill
import com.purrsi.ui.glass.GlassHighlight
import com.purrsi.ui.glass.GlassShadowEdge
import com.purrsi.ui.glass.GlassTextMuted

/**
 * Mini Floating Chat Pill — v13.0.0
 *
 * A draggable floating overlay that sits on any screen. A single tap expands it
 * into a compact chat panel; tap again or drag to dismiss. Persistent position
 * is saved in PurrsiPreferences so it always returns to where the user left it.
 */
class FloatingChatPillController(
    private val context: Context
) {
    var isExpanded: Boolean by mutableStateOf(false)
        private set

    var isVisible: Boolean by mutableStateOf(false)
        private set

    private var windowManager: WindowManager? = null
    private var currentView: android.view.View? = null

    private val PREFS = "purrsi_floating_chat"
    private val KEY_X = "pill_x"
    private val KEY_Y = "pill_y"

    fun show() {
        if (isVisible) return
        isVisible = true
        windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        createView()
    }

    fun hide() {
        isVisible = false
        isExpanded = false
        currentView?.let {
            try { windowManager?.removeView(it) } catch (e: Exception) {
                com.purrsi.diag.DexDiagLog.record("PILL", "removeView failed: ${e.javaClass.simpleName}")
            }
            currentView = null
        }
    }

    fun toggle() {
        if (isVisible) {
            isExpanded = !isExpanded
        } else {
            show()
        }
    }

    private fun createView() {
        // minSdk 26 == O, so TYPE_APPLICATION_OVERLAY is always available (deprecated TYPE_PHONE branch was dead code)
        val type = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            android.graphics.PixelFormat.TRANSLUCENT
        )

        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        params.x = prefs.getInt(KEY_X, 0)
        params.y = prefs.getInt(KEY_Y, 200)
        params.gravity = Gravity.TOP or Gravity.START

        val view = android.view.View(context).apply {
            setBackgroundResource(android.R.color.transparent)
            setOnTouchListener(PillTouchListener(params, this))
        }

        currentView = view
        try {
            windowManager?.addView(view, params)
        } catch (_: Exception) {
            // Overlay permission may not be granted
            isVisible = false
        }
    }

    private inner class PillTouchListener(
        private val params: WindowManager.LayoutParams,
        private val view: android.view.View
    ) : android.view.View.OnTouchListener {
        private var startX = 0f
        private var startY = 0f
        private var initialX = 0
        private var initialY = 0
        private var isDragging = false

        override fun onTouch(v: android.view.View, event: android.view.MotionEvent): Boolean {
            when (event.action) {
                android.view.MotionEvent.ACTION_DOWN -> {
                    startX = event.rawX
                    startY = event.rawY
                    initialX = params.x
                    initialY = params.y
                    isDragging = false
                }
                android.view.MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - startX
                    val dy = event.rawY - startY
                    if (!isDragging && (kotlin.math.abs(dx) > 8 || kotlin.math.abs(dy) > 8)) {
                        isDragging = true
                    }
                    if (isDragging) {
                        params.x = initialX + dx.toInt()
                        params.y = initialY + dy.toInt()
                        windowManager?.updateViewLayout(view, params)
                    }
                }
                android.view.MotionEvent.ACTION_UP -> {
                    if (!isDragging) {
                        toggle()
                    }
                    val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    prefs.edit()
                        .putInt(KEY_X, params.x)
                        .putInt(KEY_Y, params.y)
                        .apply()
                }
            }
            return true
        }
    }
}

/**
 * Compose-friendly pill content rendered inside the overlay view.
 * Shows a compact pulsing dot + "Purrsi" label when collapsed.
 */
@Composable
fun FloatingChatPillContent(
    isExpanded: Boolean,
    onToggle: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(56.dp)
            .clip(CircleShape)
            .background(GlassFill)
            .border(
                width = 1.dp,
                brush = Brush.linearGradient(listOf(GlassHighlight, GlassShadowEdge)),
                shape = CircleShape
            )
            .clickable(onClick = onToggle)
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxWidth()) {
            if (isExpanded) {
                Text(
                    text = "✕",
                    style = MaterialTheme.typography.titleMedium,
                    color = DexPurpleBright
                )
            } else {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(DexPurpleBright)
                    )
                    androidx.compose.foundation.layout.Spacer(modifier = Modifier.size(4.dp))
                    Text(
                        text = "پرسی",
                        style = MaterialTheme.typography.labelSmall,
                        color = GlassTextMuted
                    )
                }
            }
        }
    }
}
