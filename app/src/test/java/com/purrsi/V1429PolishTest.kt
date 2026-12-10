package com.purrsi

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.purrsi.data.PurrsiPose
import com.purrsi.feature.control.DexAgent
import com.purrsi.data.PurrsiPreferences
import com.purrsi.data.DexSecretBox
import com.purrsi.live.GeminiRegionCloakEngine
import com.purrsi.ui.DexIdleSaver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import javax.crypto.spec.SecretKeySpec

/** v14.2.9 — VerifyLoop, settings quick link, idle saver, parked dead proxy nodes. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = DexApplication::class)
class V1429PolishTest {

    private val ctx: Context get() = ApplicationProvider.getApplicationContext()

    @Before
    fun installDeterministicSecretKey() {
        DexSecretBox.keyProviderForTests = { SecretKeySpec(ByteArray(32) { (it + 1).toByte() }, "AES") }
    }

    @After
    fun clearSecretKeyProvider() {
        DexSecretBox.keyProviderForTests = null
    }

    @Test
    fun agentConfirmsUnknownTargetsAndHonorsModelSafetyFlag() {
        assertTrue(DexAgent.isSensitive("", false))
        assertTrue(DexAgent.isSensitive("(no label)", false))
        assertTrue(DexAgent.isSensitive("Search", true))
        assertFalse(DexAgent.isSensitive("Search", false))
        assertFalse(DexAgent.isSensitive("Back", false))
        assertTrue(DexAgent.isSensitive("Send", false))
        assertTrue(DexAgent.isSensitive("Delete", false))
    }

    @Test
    fun verifyDoneUsesPhoneEvidence() {
        val tg = setOf("org.telegram.messenger", "org.telegram.messenger.web")
        assertEquals("ok", DexAgent.verifyDone(2, true, tg, "org.telegram.messenger.web"))
        assertEquals("wrongapp", DexAgent.verifyDone(2, true, tg, "com.android.chrome"))
        assertEquals("noeffect", DexAgent.verifyDone(2, false, emptySet(), "com.sec.android.app.clockpackage"))
        // nothing done and nothing named: the screen may already be right
        assertEquals("ok", DexAgent.verifyDone(0, false, emptySet(), "com.android.settings"))
        assertEquals("ok", DexAgent.verifyDone(1, true, emptySet(), ""))
    }

    @Test
    fun appsNamedInGoal() {
        val p = DexAgent.appPackagesInGoal("In Telegram Saved Messages type hi")
        assertTrue(p.contains("org.telegram.messenger.web"))
        assertTrue(DexAgent.appPackagesInGoal("در واتساپ به علی بنویس سلام").contains("com.whatsapp"))
        assertTrue(DexAgent.appPackagesInGoal("Open the Clock app and show the Alarm tab").isEmpty())
    }

    @Test
    fun settingsPagesAreFoundInGoals() {
        assertEquals("wifi", DexAgent.settingsPageInGoal("Open the Wi-Fi settings page"))
        assertEquals("wifi", DexAgent.settingsPageInGoal("تنظیمات وای‌فای رو باز کن"))
        assertEquals("bluetooth", DexAgent.settingsPageInGoal("تنظیمات بلوتوث"))
        assertEquals("accessibility", DexAgent.settingsPageInGoal("برو به تنظیمات دسترس‌پذیری"))
        assertEquals("language", DexAgent.settingsPageInGoal("open language settings"))
        // no "settings" word → the AI decides
        assertNull(DexAgent.settingsPageInGoal("turn on wifi"))
        assertNull(DexAgent.settingsPageInGoal("زنگ ساعت ۷ رو تنظیم کن"))
        assertNull(DexAgent.settingsPageInGoal("In Telegram settings change the theme"))
        assertNull(DexAgent.settingsPageInGoal("open Telegram language settings"))
    }

    @Test
    fun idleSaverSlowsOnlyCalmRestingPurrsi() {
        assertTrue(DexIdleSaver.isResting(PurrsiPose.LAPTOP))
        assertFalse(DexIdleSaver.isResting(PurrsiPose.WALK))
        assertEquals(80L, DexIdleSaver.frameDelayMs(80L, true, 60_000L))
        assertEquals(200L, DexIdleSaver.frameDelayMs(80L, true, 120_000L))
        assertEquals(80L, DexIdleSaver.frameDelayMs(80L, false, 600_000L))
        assertEquals(333L, DexIdleSaver.frameDelayMs(333L, true, 600_000L))
    }

    @Test
    fun publicProxyNodesAreNeverIncludedInRequestRoutes() {
        GeminiRegionCloakEngine.resetParked()
        GeminiRegionCloakEngine.resetNodeStats()
        val id = GeminiRegionCloakEngine.builtInUsNodes.first().id
        val now = 1_000_000L
        assertFalse(GeminiRegionCloakEngine.recordNodeGone(null, id, now))
        assertFalse(GeminiRegionCloakEngine.isNodeParked(id, now + 1))
        assertTrue(GeminiRegionCloakEngine.recordNodeGone(null, id, now))
        assertTrue(GeminiRegionCloakEngine.isNodeParked(id, now + 1))
        assertFalse(GeminiRegionCloakEngine.isNodeParked(id, now + GeminiRegionCloakEngine.DEAD_NODE_MS + 1))
        // The user's relay and Google's endpoint are not treated as public proxy nodes.
        assertFalse(GeminiRegionCloakEngine.recordNodeGone(null, "custom_relay", now))
        assertFalse(GeminiRegionCloakEngine.isNodeParked("custom_relay", now + 1))

        PurrsiPreferences.setRelayBaseUrl(ctx, "")
        PurrsiPreferences.setRegionCloakEnabled(ctx, true)
        var routes = GeminiRegionCloakEngine.buildOrderedCandidateNodes(ctx)
        assertEquals(listOf("direct_google"), routes.map { it.id })
        assertFalse(routes.any { route -> GeminiRegionCloakEngine.builtInUsNodes.any { it.id == route.id } })

        PurrsiPreferences.setRelayBaseUrl(ctx, "https://my-relay.example/secret")
        routes = GeminiRegionCloakEngine.buildOrderedCandidateNodes(ctx)
        assertEquals(listOf("custom_relay", "direct_google"), routes.map { it.id })
        assertFalse(routes.any { route -> GeminiRegionCloakEngine.builtInUsNodes.any { it.id == route.id } })

        PurrsiPreferences.setRelayBaseUrl(ctx, "")
        PurrsiPreferences.setRegionCloakEnabled(ctx, true)
        GeminiRegionCloakEngine.resetParked()
    }

    @Test
    fun publicNodesAreNotLabelledAsUsDataCentres() {
        GeminiRegionCloakEngine.builtInUsNodes.forEach {
            assertFalse(it.regionBadgeFa.contains("آمریکا"))
            assertFalse(it.regionBadgeEn.contains("Oregon") || it.regionBadgeEn.contains("Virginia"))
        }
    }
}
