package com.purrsi.diag

import android.app.Application
import androidx.compose.runtime.Composable
import com.purrsi.feature.settings.DexQaAgentCard

/**
 * Purrsi 1.1 — the ONLY bridge from the app to the test tools. This file exists in test builds (-PdexQa=true,
 * source set src/qa). Official builds compile src/pub/…/DexTestBuild.kt instead, where everything is empty,
 * so the QA agent, the Tester provider and their commands are not even inside the public APK.
 */
object DexTestBuild {
    const val PRESENT = true

    fun install(app: Application) {
        DexQaAgent.install(app)
    }

    @Composable
    fun SettingsCard(isFa: Boolean) {
        DexQaAgentCard(isFa = isFa)
    }
}
