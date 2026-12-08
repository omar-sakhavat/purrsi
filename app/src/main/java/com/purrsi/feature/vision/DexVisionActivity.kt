package com.purrsi.feature.vision

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.purrsi.data.PurrsiPreferences
import com.purrsi.data.UiLanguage
import com.purrsi.ui.DexCameraTranslateCard
import com.purrsi.ui.DexTheme

/** v14.0 — full-screen «اسکن متن و ترجمه» (opened from voice, the overlay or an action tag). */
class DexVisionActivity : ComponentActivity() {

    companion object {
        const val EXTRA_AUTO_CAMERA = "auto_camera"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val isFa = PurrsiPreferences.getUiLanguage(this) == UiLanguage.FA
        val auto = savedInstanceState == null && intent?.getBooleanExtra(EXTRA_AUTO_CAMERA, false) == true
        setContent {
            DexTheme(isFa = isFa) {
                Column(
                    Modifier
                        .fillMaxSize()
                        .background(Color(0xFF0B0D14))
                        .safeDrawingPadding()
                        .verticalScroll(rememberScrollState())
                        .padding(12.dp)
                ) {
                    DexCameraTranslateCard(isFa = isFa, autoCamera = auto, onClose = { finish() })
                }
            }
        }
    }
}
