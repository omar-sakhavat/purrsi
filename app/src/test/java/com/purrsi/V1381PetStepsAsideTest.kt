package com.purrsi

import androidx.test.core.app.ActivityScenario
import com.purrsi.core.DexAppVisibility
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

/** v13.8.1 — the floating pet hides while the main app (hero Purrsi) is on screen. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = DexApplication::class)
class V1381PetStepsAsideTest {

    @Test
    fun listenersFireOnlyOnChange() {
        val seen = mutableListOf<Boolean>()
        val l: (Boolean) -> Unit = { seen += it }
        DexAppVisibility.set(false)
        ShadowLooper.idleMainLooper()
        DexAppVisibility.addListener(l)
        DexAppVisibility.set(true)
        DexAppVisibility.set(true)
        DexAppVisibility.set(false)
        ShadowLooper.idleMainLooper()
        DexAppVisibility.removeListener(l)
        DexAppVisibility.set(true)
        ShadowLooper.idleMainLooper()
        assertEquals(listOf(true, false), seen)
        DexAppVisibility.set(false)
    }

    @Test
    fun mainActivityReportsForegroundState() {
        DexAppVisibility.set(false)
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        assertTrue(DexAppVisibility.isAppInForeground)
        scenario.moveToState(androidx.lifecycle.Lifecycle.State.CREATED) // onStop
        assertFalse(DexAppVisibility.isAppInForeground)
        scenario.close()
    }
}
