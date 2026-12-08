package com.purrsi.ui.skin

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * v13.7.1: lets the Robolectric screenshot test drive navigation (tab / sheet) without UI-test deps.
 * Never written by production code; nonce-based so each request is consumed once.
 */
object DexUiTestHooks {
    var tab by mutableIntStateOf(-1)
    var hubSubTab by mutableIntStateOf(-1)
    /** "", "settings", "studio", "themes" */
    var sheet by mutableStateOf("")
    var nonce by mutableIntStateOf(0)

    fun request(tab: Int = -1, sheet: String = "", hubSubTab: Int = -1) {
        this.tab = tab
        this.sheet = sheet
        this.hubSubTab = hubSubTab
        nonce++
    }
}
