package com.purrsi.diag

import android.app.Application
import androidx.compose.runtime.Composable

/** Official build: no test tools at all (the real ones live in src/qa and are compiled only into test builds). */
object DexTestBuild {
    const val PRESENT = false

    @Suppress("UNUSED_PARAMETER")
    fun install(app: Application) = Unit

    @Suppress("UNUSED_PARAMETER")
    @Composable
    fun SettingsCard(isFa: Boolean) = Unit
}
