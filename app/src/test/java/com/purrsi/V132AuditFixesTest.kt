package com.purrsi

import android.app.AlarmManager
import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.purrsi.data.PurrsiPreferences
import com.purrsi.data.DexSecretBox
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import javax.crypto.spec.SecretKeySpec

/**
 * Regression guards for the v13.2.0 code-audit fixes:
 *  - H1: pending reminders are re-armed after reboot / app update / vault import (overdue ones fire soon).
 *  - M6: secret storage round-trips, migrates legacy plaintext, and degrades safely without a Keystore.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34, 35], application = DexApplication::class)
class V132AuditFixesTest {

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    private val alarmManager: AlarmManager
        get() = context.getSystemService(AlarmManager::class.java)

    @Before
    fun clean() {
        DexSecretBox.keyProviderForTests = { SecretKeySpec(ByteArray(32) { (it + 1).toByte() }, "AES") }
        PurrsiPreferences.getSmartReminders(context).forEach {
            PurrsiPreferences.removeSmartReminder(context, it.id)
        }
    }

    @After
    fun clearSecretKeyProvider() {
        DexSecretBox.keyProviderForTests = null
    }

    // ---------------- H1: reminders survive reboot ----------------

    @Test
    fun reschedule_rearmsFutureAndOverdue_skipsFired() {
        val now = System.currentTimeMillis()
        val future = PurrsiPreferences.addSmartReminder(context, "future", now + 3_600_000L)!!
        val fired = PurrsiPreferences.addSmartReminder(context, "fired", now + 7_200_000L)!!
        PurrsiPreferences.markSmartReminderFired(context, fired.id)
        // Added last: simulates a reminder whose time passed while the phone was off (stored fired=false).
        // (Any later write goes through getSmartReminders(), which persists past items as fired.)
        val overdue = PurrsiPreferences.addSmartReminder(context, "overdue", now - 60_000L)!!

        val count = DexReminderReceiver.rescheduleAllPending(context)

        assertEquals("future + missed are re-armed, user-fired one is not", 2, count)
        val alarms = shadowOf(alarmManager).scheduledAlarms
        assertEquals(2, alarms.size)
        val times = alarms.map { it.triggerAtMs }.sorted()
        // overdue reminder is pushed into the near future (fires shortly after boot), never in the past
        assertTrue("overdue alarm must be in the future", times[0] > now)
        assertTrue("overdue alarm fires within ~1 min", times[0] < now + 60_000L)
        assertEquals(future.triggerAtMs, times[1])
        assertTrue(overdue.id != future.id)
    }

    @Test
    fun bootCompleted_broadcast_rearmsAlarms() {
        PurrsiPreferences.addSmartReminder(context, "after boot", System.currentTimeMillis() + 600_000L)
        assertEquals(0, shadowOf(alarmManager).scheduledAlarms.size)

        DexReminderReceiver().onReceive(context, Intent(Intent.ACTION_BOOT_COMPLETED))

        assertEquals(1, shadowOf(alarmManager).scheduledAlarms.size)
        // a boot broadcast must not be mistaken for a fired reminder
        assertFalse(PurrsiPreferences.getSmartReminders(context).first().fired)
    }

    @Test
    fun rearming_isIdempotent() {
        PurrsiPreferences.addSmartReminder(context, "once", System.currentTimeMillis() + 600_000L)
        DexReminderReceiver.rescheduleAllPending(context)
        DexReminderReceiver.rescheduleAllPending(context)
        DexReminderReceiver.rescheduleAllPending(context)
        assertEquals("same PendingIntent replaces the alarm", 1, shadowOf(alarmManager).scheduledAlarms.size)
    }

    // ---------------- M6: secret storage ----------------

    @Test
    fun secrets_roundTrip() {
        PurrsiPreferences.setApiKey(context, "  AIzaSyRoundTrip_123456789  ")
        assertEquals("AIzaSyRoundTrip_123456789", PurrsiPreferences.getApiKey(context))
    }

    @Test
    fun legacyPlaintextKey_isStillReadable() {
        // Simulates a v13.1 install that stored the key in plaintext.
        PurrsiPreferences.getPrefs(context).edit()
            .putString("gemini_api_key", "AIzaSyLegacyPlain_987") // PurrsiPreferences.KEY_GEMINI_API_KEY (private)
            .commit()
        assertEquals("AIzaSyLegacyPlain_987", PurrsiPreferences.getApiKey(context))
        // second read (after possible in-place re-seal) must still return the same value
        assertEquals("AIzaSyLegacyPlain_987", PurrsiPreferences.getApiKey(context))
    }

    @Test
    fun secretBox_handlesLegacyEmptyAndCorrupt() {
        assertEquals("plain-legacy", DexSecretBox.open("plain-legacy"))
        assertEquals("", DexSecretBox.open(null))
        assertEquals("", DexSecretBox.open(""))
        // corrupted sealed blob must not crash and must not return garbage
        assertEquals("", DexSecretBox.open("purrenc1:not-valid-base64-or-cipher"))
        assertEquals("", DexSecretBox.seal(""))
    }
}
