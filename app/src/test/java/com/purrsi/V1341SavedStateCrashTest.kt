package com.purrsi

import android.app.Application
import android.os.Bundle
import android.os.Parcel
import androidx.test.core.app.ApplicationProvider
import com.purrsi.data.PurrsiPreferences
import org.junit.Before
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import org.robolectric.shadows.ShadowSettings

/**
 * v13.4.1 — reproduces the REAL crash reported by the on-device QA agent on the user's Galaxy A80:
 *   RuntimeException: Parcel: unable to marshal value CompanionNotifItem(appName=Telegram, ...)
 *   at IActivityTaskManager.activityStopped  (i.e. every time the app goes to background with notifications captured)
 * Emulators never hit it because they had no captured notifications.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = DexApplication::class)
class V1341SavedStateCrashTest {

    @Before fun installTestKeystore() = TestSecretBox.install()

    @Test
    fun mainActivity_savedStateIsParcelable_withNotificationsAndNotes() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        ShadowSettings.setCanDrawOverlays(true)
        PurrsiPreferences.pushIncomingNotification(app, "Telegram", "کانال", "🚀 پیام آزمایشی\nخط دوم", "0|org.telegram|1|null|1")
        PurrsiPreferences.pushIncomingNotification(app, "WhatsApp", "Ali", "Salam", "0|com.whatsapp|2|null|2")
        PurrsiPreferences.addQuickNote(app, "یادداشت آزمایشی")
        assertTrue(PurrsiPreferences.getRecentNotifications(app).isNotEmpty())

        val controller = Robolectric.buildActivity(MainActivity::class.java).create().start().resume().visible()
        repeat(20) { ShadowLooper.idleMainLooper(16, java.util.concurrent.TimeUnit.MILLISECONDS) }

        val outState = Bundle()
        controller.pause().stop()
        controller.saveInstanceState(outState)

        // This is exactly what ActivityTaskManager.activityStopped does on a real device.
        val parcel = Parcel.obtain()
        try {
            parcel.writeBundle(outState)
            assertTrue(parcel.dataSize() > 0)
        } finally {
            parcel.recycle()
        }
        assertFalse("raw API key must never be in the saved-state bundle", outState.toString().contains("AIza"))
        controller.destroy()
    }
}
