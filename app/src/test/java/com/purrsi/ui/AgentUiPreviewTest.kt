package com.purrsi.ui

import android.content.pm.ActivityInfo
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import com.purrsi.DexApplication
import com.purrsi.live.LiveState
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Headless visual regression coverage for the Dynamic Island's short-screen expanded layout. */
@RunWith(RobolectricTestRunner::class)
@Config(
    sdk = [34],
    application = DexApplication::class,
    qualifiers = "w360dp-h360dp-xhdpi"
)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AgentUiPreviewTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    @Test
    fun expandedIslandOnShortScreen() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        val activityInfo = ActivityInfo().apply {
            name = ComponentActivity::class.java.name
            packageName = app.packageName
            theme = android.R.style.Theme_Material_NoActionBar
        }
        shadowOf(app.packageManager).addOrUpdateActivity(activityInfo)

        val scenario = ActivityScenario.launch(ComponentActivity::class.java)
        scenario.onActivity { activity ->
            activity.setContent {
                MaterialTheme {
                    androidx.compose.foundation.layout.Box(Modifier.fillMaxSize()) {
                        DynamicIslandNotchBar(
                            catInside = true,
                            isExpanded = true,
                            liveState = LiveState.IDLE,
                            isLoadingChat = false,
                            statusText = null,
                            isFa = true,
                            onToggleExpand = {},
                            onCatDropOut = {},
                            onRecallCatInside = {},
                            onToggleVoice = {},
                            onOpenFullHud = {}
                        )
                    }
                }
            }
        }

        compose.waitForIdle()
        compose.onRoot().captureRoboImage("src/test/snapshots/images/expanded-island-short-screen.png")
        scenario.close()
    }
}
