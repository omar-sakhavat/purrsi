package com.purrsi.feature.control

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.purrsi.NotchOverlayService
import com.purrsi.data.PurrsiPreferences
import com.purrsi.data.UiLanguage
import com.purrsi.diag.DexDiagLog
import com.purrsi.live.GeminiLiveClient
import kotlinx.coroutines.delay

/**
 * v14.1 — Purrsi as the phone's assistant (long-press home / side key → «Purrsi») and the lock-screen
 * « با پرسی حرف بزن» button. Shows over the lock screen WITHOUT unlocking it; while the phone is locked
 * Purrsi keeps personal data (memory, messages, calendar, location…) to itself.
 */
class DexAssistActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        }
        val fa = PurrsiPreferences.getUiLanguage(this) == UiLanguage.FA
        val locked = DexPhoneControl.locked(this)
        DexScreenContext.markInvoked() // v14.3.5: «اینو خلاصه کن / بفرست» = the app under the assistant
        DexDiagLog.record("ASSIST", "open action=${intent?.action?.substringAfterLast('.')} locked=$locked")
        val started = if (savedInstanceState == null) startVoice() else true

        setContent {
            var heardActive by remember { mutableStateOf(false) }
            var active by remember { mutableStateOf(false) }
            LaunchedEffect(Unit) {
                var waited = 0
                while (true) {
                    delay(500)
                    waited += 500
                    val now = GeminiLiveClient.anyVoiceSessionActive()
                    active = now
                    if (now) heardActive = true
                    // the conversation ended (or never started within 12 s) → leave the lock screen as it was
                    if ((heardActive && !now) || (!heardActive && waited > 12_000)) { finish(); break }
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0x66000000))
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { finish() },
                contentAlignment = Alignment.BottomCenter
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(14.dp)
                        .clip(RoundedCornerShape(22.dp))
                        .background(Color(0xFF12121A))
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { }
                        .padding(18.dp)
                ) {
                    com.purrsi.ui.DexIconMic(size = 34.dp, tint = Color.White)
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = when {
                            !started -> if (fa) "اول یک بار پرسی را از داخل برنامه روشن کنید." else "Open Purrsi once and switch it on first."
                            active -> if (fa) "پرسی گوش می‌دهد… حرف بزنید" else "Purrsi is listening… go ahead"
                            else -> if (fa) "پرسی دارد آماده می‌شود…" else "Purrsi is getting ready…"
                        },
                        color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center
                    )
                    if (locked) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = if (fa) "گوشی قفل است؛ پرسی اطلاعات شخصی شما را نمی‌گوید و قفل را باز نمی‌کند."
                            else "The phone is locked — Purrsi keeps your personal info private and never unlocks it.",
                            color = Color(0xFF9CA3AF), fontSize = 12.sp, textAlign = TextAlign.Center
                        )
                    }
                    Spacer(modifier = Modifier.height(14.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        // v14.3.5: show Purrsi something through the camera (Gemini Live style); not over the lock screen
                        if (!locked && started) Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color(0xFF2A2A3A))
                                .clickable { com.purrsi.live.DexLiveCameraActivity.open(this@DexAssistActivity); finish() }
                                .padding(horizontal = 18.dp, vertical = 10.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                com.purrsi.ui.DexIconEye(size = 15.dp, tint = Color.White)
                                Text(text = if (fa) "دوربین" else "Camera", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color(0xFF7C3AED))
                                .clickable { stopVoice(); finish() }
                                .padding(horizontal = 22.dp, vertical = 10.dp)
                        ) { Text(text = if (fa) "پایان" else "End", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        startVoice()
    }

    /** Starts (or keeps) a voice conversation in the overlay service. False when Purrsi can't run yet. */
    private fun startVoice(): Boolean {
        if (GeminiLiveClient.anyVoiceSessionActive()) return true
        if (!Settings.canDrawOverlays(this)) return false
        return runCatching {
            val i = Intent(this, NotchOverlayService::class.java).setAction(NotchOverlayService.ACTION_LIVE_VOICE)
            if (NotchOverlayService.isRunning) startService(i)
            else {
                PurrsiPreferences.setServiceEnabled(this, true)
                if (Build.VERSION.SDK_INT >= 26) startForegroundService(i) else startService(i)
            }
            true
        }.getOrElse {
            DexDiagLog.record("ASSIST", "start failed: ${it.javaClass.simpleName}")
            false
        }
    }

    private fun stopVoice() {
        if (!NotchOverlayService.isRunning) return
        runCatching { startService(Intent(this, NotchOverlayService::class.java).setAction(NotchOverlayService.ACTION_LIVE_VOICE_STOP)) }
    }

    companion object {
        const val ACTION_TALK = "app.purrsi.ASSIST_TALK"
    }
}
