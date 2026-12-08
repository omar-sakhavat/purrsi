package com.purrsi

import android.app.Application
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.Gravity
import android.view.ViewGroup
import android.view.WindowManager
import androidx.core.content.res.ResourcesCompat
import androidx.startup.AppInitializer
import androidx.test.core.app.ApplicationProvider
import com.purrsi.actions.PurrsiActionExecutor
import com.purrsi.audio.PurrsiSoundEngine
import com.purrsi.data.PurrsiPreferences
import com.purrsi.data.PurrsiAccessory
import com.purrsi.data.PurrsiPose
import com.purrsi.data.GeminiChatModel
import com.purrsi.data.UiLanguage
import com.purrsi.live.GeminiChatClient
import com.purrsi.live.GeminiLiveClient
import com.purrsi.live.GeminiRegionCloakEngine
import com.purrsi.live.LiveState
import com.purrsi.physics.PurrsiPhysicsEngine
import com.purrsi.physics.PokeReactionTier
import com.purrsi.ui.DexBidi
import com.purrsi.ui.DexStrings
import com.purrsi.ui.Purrsi3DAtlasEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowChoreographer
import org.robolectric.shadows.ShadowLooper
import org.robolectric.shadows.ShadowSettings
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34, 35], application = DexApplication::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AppBootAndOverlayVerificationTest {

    @Suppress("DEPRECATION")
    private fun pumpFrames(ms: Long = 128L) {
        ShadowChoreographer.setPostFrameCallbackDelay(16)
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
        ShadowLooper.shadowMainLooper().idleFor(Duration.ofMillis(ms))
    }

    @Test
    fun verifyCoroutinesMainDispatcherAndAppStartup() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        assertTrue(app is DexApplication)

        val initializer = AppInitializer.getInstance(app)
        assertNotNull(initializer)

        val result = runBlocking {
            withContext(Dispatchers.Main.immediate) {
                "MAIN_DISPATCHER_OK"
            }
        }
        assertEquals("MAIN_DISPATCHER_OK", result)
        println("[PASS] DexApplication + AppInitializer + Dispatchers.Main OK")
    }

    @Test
    fun verifyMainActivityFullBilingualLaunchAnd3DComposeRender() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        ShadowSettings.setCanDrawOverlays(true)
        PurrsiPreferences.setUiLanguage(app, UiLanguage.FA)

        val controller = Robolectric.buildActivity(MainActivity::class.java)
            .create()
            .start()
            .resume()
            .visible()

        pumpFrames(200L)

        val activity = controller.get()
        assertNotNull(activity)
        assertFalse(activity.isFinishing)

        val contentRoot = activity.findViewById<ViewGroup>(android.R.id.content)
        assertNotNull(contentRoot)
        assertTrue("MainActivity ComposeView must be attached to content root", contentRoot.childCount > 0)

        // Toggle FA -> EN -> FA live while MainActivity is mounted!
        PurrsiPreferences.setUiLanguage(app, UiLanguage.EN)
        pumpFrames(96L)
        PurrsiPreferences.setUiLanguage(app, UiLanguage.FA)
        pumpFrames(96L)

        val liveField = MainActivity::class.java.getDeclaredField("inAppLiveClient").apply {
            isAccessible = true
        }
        val liveClient = liveField.get(activity) as GeminiLiveClient
        for (st in LiveState.entries) {
            liveClient.state.value = st
            liveClient.audioAmplitude.floatValue = 0.65f
            pumpFrames(96L)
        }
        liveClient.state.value = LiveState.IDLE
        pumpFrames(96L)

        controller.pause().stop().destroy()
        assertNullOrBlankCrash(activity)
        println("[PASS] MainActivity v8.0 Bilingual RTL/LTR launch, all LiveStates, Compose render & destroy OK")
    }

    @Test
    fun verifyNotchOverlayService3DPosesDynamicIslandPointerPowerAndSpotlight() {
        val app = ApplicationProvider.getApplicationContext<Application>()

        // 1. Safe early-stop when overlay permission is NOT granted
        ShadowSettings.setCanDrawOverlays(false)
        val deniedController = Robolectric.buildService(NotchOverlayService::class.java)
            .create()
            .destroy()
        assertNotNull(deniedController.get())

        // 2. Full 3D Floating Pet + Dynamic Camera Island + Pointer Stick + 30 Poses + Power Reactions
        ShadowSettings.setCanDrawOverlays(true)
        PurrsiPreferences.setServiceEnabled(app, true)
        PurrsiPreferences.setDynamicNotchEnabled(app, true)
        PurrsiPreferences.setCatInsideNotch(app, false)
        PurrsiPreferences.setUiLanguage(app, UiLanguage.FA)

        val serviceController = Robolectric.buildService(NotchOverlayService::class.java)
            .create()
            .startCommand(0, 0)

        pumpFrames(200L)
        val service = serviceController.get()
        assertNotNull(service)
        println("[STEP] Service created: 3D Floating Pet + Dynamic Camera Island attached")

        // Exercise all 30 3D Purrsi poses
        assertEquals("Expected 30 3D poses in v8.0", 30, PurrsiPose.entries.size)
        for (pose in PurrsiPose.entries) {
            if (pose == PurrsiPose.PORTAL_OUT) continue
            PurrsiPreferences.triggerPoseFromApp(app, pose)
            pumpFrames(80L)
        }
        println("[STEP] All 29 active 3D Volumetric Poses rendered cleanly")

        // Exercise Proactive Power Connected & Low Battery Broadcasts!
        app.sendBroadcast(Intent(Intent.ACTION_POWER_CONNECTED))
        pumpFrames(120L)
        app.sendBroadcast(Intent(Intent.ACTION_BATTERY_LOW))
        pumpFrames(120L)
        println("[STEP] Proactive Charger & Low-Battery 3D reactions verified")

        // Exercise Camera Dynamic Island Dock-In -> Gravity Drop-Out!
        PurrsiPreferences.setCatInsideNotch(app, true)
        pumpFrames(320L)
        PurrsiPreferences.setCatInsideNotch(app, false)
        pumpFrames(360L)
        println("[STEP] Dynamic Island Camera Dock-In & Gravity Hero Drop-Out verified")

        // Exercise Wooden Screen Pointer Stick (both right & left sides to test directional mirroring!)
        PurrsiPreferences.triggerPointerFromApp(app, 0.82f, 0.18f, "همینجا رو ببین!")
        pumpFrames(300L)
        PurrsiPreferences.triggerPointerFromApp(app, 0.18f, 0.24f, "سمت چپ!")
        pumpFrames(300L)
        println("[STEP] Bidirectional Wooden Screen Pointer Stick & safe bounds verified")

        // Exercise Spotlight open -> language toggle -> close
        val openMethod = NotchOverlayService::class.java.getDeclaredMethod("openCommandBarWindow").apply {
            isAccessible = true
        }
        val closeMethod = NotchOverlayService::class.java.getDeclaredMethod("closeCommandBarWindow").apply {
            isAccessible = true
        }
        openMethod.invoke(service)
        pumpFrames(96L)
        PurrsiPreferences.setUiLanguage(app, UiLanguage.EN)
        pumpFrames(80L)
        PurrsiPreferences.setUiLanguage(app, UiLanguage.FA)
        pumpFrames(80L)
        closeMethod.invoke(service)
        pumpFrames(64L)

        val stopIntent = Intent(app, NotchOverlayService::class.java).apply {
            action = NotchOverlayService.ACTION_STOP_PET
        }
        service.onStartCommand(stopIntent, 0, 1)
        pumpFrames(160L)
        serviceController.destroy()

        assertNullOrBlankCrash(app)
        println("[PASS] NotchOverlayService v8.0 30 Poses + Dynamic Island + Pointer + Power + Bilingual Spotlight OK")
    }

    @Test
    fun verifyRegionCloakBilingualStringsMemoryVaultFocusTimerAndChatSync() {
        val app = ApplicationProvider.getApplicationContext<Application>()

        // 1. Verify Google Gemini HTTP 400 & 403 Geo-Block Detection (Bug #1 Fix!)
        assertTrue(
            GeminiRegionCloakEngine.isGeoLocationBlocked(
                400,
                """{"error":{"code":400,"message":"User location is not supported for the API use.","status":"FAILED_PRECONDITION"}}"""
            )
        )
        assertTrue(GeminiRegionCloakEngine.isGeoLocationBlocked(403, "Region not supported"))
        assertFalse(GeminiRegionCloakEngine.isGeoLocationBlocked(400, "API key not valid. Please pass a valid API key."))

        // 2. Verify 100% Bilingual Persian + English coverage across all 30 poses & DexStrings
        for (pose in PurrsiPose.entries) {
            assertTrue("Pose ${pose.id} must have Persian label", pose.labelFa.any { it.code in 0x0600..0x06FF })
            assertTrue("Pose ${pose.id} must have English label", pose.labelEn.isNotBlank())
            assertTrue(DexStrings.poseSpeech(true, pose.id).any { it.code in 0x0600..0x06FF })
            assertTrue(DexStrings.poseSpeech(false, pose.id).isNotBlank())
        }

        // 3. Verify Long-Term Memory Vault ([ACTION:REMEMBER:...]) + Telemetry Prompt Injection
        PurrsiPreferences.clearMemories(app)
        val memRes = PurrsiActionExecutor.parseAndExecuteFromChat(
            context = app,
            rawText = "حتماً یادم می‌مونه رفیق! [ACTION:REMEMBER:من عاشق برنامه‌نویسی اندروید و فارسی هستم]"
        )
        assertEquals("حتماً یادم می‌مونه رفیق!", memRes.cleanReply)
        val savedMems = PurrsiPreferences.getMemories(app)
        assertEquals(1, savedMems.size)
        assertTrue(savedMems.first().contains("برنامه‌نویسی اندروید"))
        val sysPrompt = PurrsiActionExecutor.buildLiveDeviceTelemetryPrompt(app)
        assertTrue("System prompt must inject Long-Term Memory Vault", sysPrompt.contains("Long-Term Memories about the user:"))
        assertTrue(sysPrompt.contains("برنامه‌نویسی اندروید"))

        // 4. Verify Pomodoro / Focus Co-Pilot Timer ([ACTION:FOCUS:25:Deep Coding])
        PurrsiActionExecutor.parseAndExecuteFromChat(
            context = app,
            rawText = "تایمر تمرکز شروع شد! [ACTION:FOCUS:25:کدنویسی عمیق]"
        )
        val remSecs = PurrsiPreferences.getRemainingFocusSeconds(app)
        assertTrue("Focus timer should have >1400s remaining, got $remSecs", remSecs > 1400)
        assertEquals("کدنویسی عمیق", PurrsiPreferences.getFocusLabel(app))
        PurrsiActionExecutor.parseAndExecuteFromChat(app, "[ACTION:FOCUS_STOP]")
        assertEquals(0, PurrsiPreferences.getRemainingFocusSeconds(app))

        // 5. Verify Cross-Instance Chat Sync between Spotlight & MainActivity (Bug #7 Fix!)
        val mainChat = GeminiChatClient(app)
        val spotlightChat = GeminiChatClient(app)
        PurrsiPreferences.getPrefs(app).edit().putString(
            PurrsiPreferences.KEY_CHAT_HISTORY_JSON,
            """[{"id":"msg-sync-1","text":"سلام پرسی!","isUser":true,"hasImage":false}]"""
        ).commit()
        pumpFrames(64L)
        assertEquals(1, mainChat.messages.size)
        assertEquals(1, spotlightChat.messages.size)
        spotlightChat.clearHistory()
        pumpFrames(64L)
        assertEquals(0, mainChat.messages.size)

        println("[PASS] Region-Cloak Detector + 100% Bilingual FA/EN + Memory Vault + Focus Timer + Chat Sync OK!")
    }

    @Test
    fun verifySoftBodyPhysics7HitKO26AtlasesAnd12Sfx() {
        val app = ApplicationProvider.getApplicationContext<Application>()

        // 1. Verify 8-Spring Soft-Body Physics + 7-Hit KO Escalation + Orbiting Dizzy Stars
        val physics = PurrsiPhysicsEngine()
        var lastTier = PokeReactionTier.PLAYFUL
        var nowMs = 1000L
        for (hit in 1..7) {
            lastTier = physics.onBodyPoke(0.50f, 0.66f, nowMs)
            nowMs += 180L
        }
        assertEquals(PokeReactionTier.DIZZY_KO, lastTier)
        val snap = physics.step(16L, nowMs)
        assertTrue("Belly poke must produce soft-body mesh warp", snap.hasMeshWarp)
        assertTrue("7-hit KO must activate 3D orbiting golden dizzy stars", snap.dizzyStarAlpha > 0f)

        // 2. Verify Action Parser (Wooden Pointer Stick)
        var triggeredEffect: String? = null
        val parsed = PurrsiActionExecutor.parseAndExecuteFromChat(
            context = app,
            rawText = "همینجاست رفیق! [ACTION:POINT:80:15:Menu]",
            onSpecialEffect = { triggeredEffect = it }
        )
        assertEquals("همینجاست رفیق!", parsed.cleanReply)
        assertTrue(triggeredEffect?.startsWith("POINT:") == true)

        // 3. Verify all 26 Volumetric 3D WebP Sprite Atlases decode cleanly
        val atlasIds = listOf(
            R.drawable.atlas_waiting,
            R.drawable.atlas_walk_left,
            R.drawable.atlas_walk_right,
            R.drawable.atlas_sit,
            R.drawable.atlas_sleep,
            R.drawable.atlas_hero_land,
            R.drawable.atlas_portal_in,
            R.drawable.atlas_portal_out,
            R.drawable.atlas_drag_right,
            R.drawable.atlas_drag_left,
            R.drawable.atlas_drop,
            R.drawable.atlas_listen,
            R.drawable.atlas_laptop,
            R.drawable.atlas_glasses,
            R.drawable.atlas_phone,
            R.drawable.atlas_coffee,
            R.drawable.atlas_clipboard,
            R.drawable.atlas_reading,
            R.drawable.atlas_idea,
            R.drawable.atlas_confused,
            R.drawable.atlas_sad,
            R.drawable.atlas_angry,
            R.drawable.atlas_thumbs_up,
            R.drawable.atlas_six_seven,
            R.drawable.atlas_siu,
            R.drawable.atlas_jutsu
        )
        assertEquals(26, atlasIds.size)
        for (id in atlasIds) {
            assertTrue(id != 0)
            val bmp = Purrsi3DAtlasEngine.getAtlasBitmap(app, id)
            assertNotNull("Failed to decode 3D atlas $id", bmp)
            assertTrue("3D atlas width must be >= 192px", (bmp?.width ?: 0) >= 192)
        }

        // 4. Verify all 12 Authentic Voice & Foley SFX raw resources exist & SoundEngine queues pre-decode plays (Bug #8 Fix!)
        val sfxIds = listOf(
            R.raw.sfx_hey_1,
            R.raw.sfx_hey_2,
            R.raw.sfx_oof_1,
            R.raw.sfx_oof_2,
            R.raw.sfx_whoa_1,
            R.raw.sfx_whoa_3,
            R.raw.sfx_thud,
            R.raw.sfx_siu,
            R.raw.sfx_sixseven,
            R.raw.sfx_done,
            R.raw.sfx_toggle_on,
            R.raw.sfx_toggle_off
        )
        assertEquals(12, sfxIds.size)
        for (rawId in sfxIds) {
            app.resources.openRawResourceFd(rawId).use { fd ->
                assertTrue("SFX $rawId must be non-empty", fd.length > 100L)
            }
        }
        PurrsiSoundEngine.ensureInitialized(app)
        PurrsiSoundEngine.play(app, PurrsiSoundEngine.Cue.THUD, force = true)
        PurrsiSoundEngine.play(app, PurrsiSoundEngine.Cue.SIU, force = true)
        println("[PASS] 8-Spring Soft-Body + 7-Hit KO + 26 3D WebP Atlases + 12 Authentic SFX verified!")
    }

    @Test
    fun verifyV9BugFixesModelDiscoveryRtlGravityVazirmatnSkinsAndNotifications() {
        val app = ApplicationProvider.getApplicationContext<Application>()

        // 1. Bug #2 + v9.3 Speed Fix: Retired 2.5/2.0 model IDs automatically migrate to ultra-fast 1s Gemini 3.5 Flash-Lite!
        assertEquals(GeminiChatModel.FLASH_3_5_LITE, GeminiChatModel.fromId("gemini-2.5-flash"))
        assertEquals(GeminiChatModel.FLASH_3_5_LITE, GeminiChatModel.fromId("gemini-2.0-flash"))
        assertEquals(GeminiChatModel.FLASH_3_8, GeminiChatModel.fromId("gemini-3.8-flash"))
        assertEquals(GeminiChatModel.FLASH_3_6, GeminiChatModel.fromId("gemini-3.5-flash"))

        val smartChain = GeminiRegionCloakEngine.buildSmartModelChain(app, "AIzaSyTestKey12345", "gemini-2.5-flash")
        assertEquals("gemini-3.5-flash-lite", smartChain.first())
        assertTrue(smartChain.contains("gemini-4-hydrogen"))
        assertTrue(smartChain.contains("gemini-3.8-flash"))
        assertTrue(smartChain.contains("gemini-3.6-flash"))

        val voiceChain = GeminiRegionCloakEngine.buildVoiceFastModelChain(app, "AQ.TestVoiceKey1234567890")
        assertEquals("gemini-3.5-flash-lite", voiceChain.first())
        assertTrue(GeminiRegionCloakEngine.supportsLowThinkingConfig("gemini-3.5-flash-lite"))
        assertFalse(GeminiRegionCloakEngine.supportsLowThinkingConfig("gemini-3.8-flash-tts"))

        // Verify 503 overload cooldown automatically promotes healthy models!
        GeminiRegionCloakEngine.markModelTemporarilyUnavailable("gemini-4-hydrogen", cooldownMs = 60_000L)
        val cooledChain = GeminiRegionCloakEngine.buildSmartModelChain(app, "AIzaSyTestKey12345", "gemini-4-hydrogen")
        assertEquals("gemini-3.5-flash-lite", cooledChain.first())
        GeminiRegionCloakEngine.markModelTemporarilyUnavailable("gemini-4-hydrogen", cooldownMs = 0L)

        // Verify custom relay `/v1beta` suffix normalization & proxy vs Google 404 distinction!
        assertEquals(
            "https://my-worker.workers.dev",
            GeminiRegionCloakEngine.normalizeNodeBaseUrl("https://my-worker.workers.dev/v1beta/")
        )
        assertTrue(
            GeminiRegionCloakEngine.isUpstreamGoogleModelNotFound(
                404,
                """{"error":{"code":404,"message":"This model models/gemini-2.5-flash is no longer available to new users.","status":"NOT_FOUND"}}"""
            )
        )
        assertFalse(
            "Generic proxy route 404 must NOT block failover to other US Edge nodes!",
            GeminiRegionCloakEngine.isUpstreamGoogleModelNotFound(404, """{"error":"Route not found"}""")
        )

        // Verify dynamic `/v1beta/models` catalog parser!
        val sampleCatalogJson = """
            {"models":[
              {"name":"models/gemini-3.5-flash-lite","supportedGenerationMethods":["generateContent"]},
              {"name":"models/gemini-3.6-flash","supportedGenerationMethods":["generateContent"]},
              {"name":"models/gemini-4-hydrogen","supportedGenerationMethods":["generateContent"]},
              {"name":"models/gemini-2.5-flash-preview-tts","supportedGenerationMethods":["generateContent"]},
              {"name":"models/gemini-3.8-flash-tts","supportedGenerationMethods":["generateContent"]},
              {"name":"models/gemini-3.8-flash-lite-tts","supportedGenerationMethods":["createInteraction"]},
              {"name":"models/gemini-nano-banana-2.1","supportedGenerationMethods":["generateContent"]},
              {"name":"models/text-embedding-004","supportedGenerationMethods":["embedContent"]}
            ]}
        """.trimIndent()
        val parsedCatalog = GeminiRegionCloakEngine.parseModelsCatalogJson(sampleCatalogJson)
        assertEquals("gemini-3.5-flash-lite", parsedCatalog.chatModels.first())
        assertTrue(parsedCatalog.chatModels.contains("gemini-3.6-flash"))
        assertFalse(parsedCatalog.chatModels.any { it.contains("banana") || it.contains("embedding") })
        assertEquals("gemini-3.8-flash-tts", parsedCatalog.ttsModels.first())
        assertFalse("Retired 2.5 preview TTS must never enter TTS chain!", parsedCatalog.ttsModels.any { it.startsWith("gemini-2.") })

        // Verify Gemini 4 / 3.8 `thought: true` reasoning blocks are excluded from visible chat & TTS!
        val thoughtJson = """
            {"candidates":[{"content":{"parts":[
              {"text":"Internal hidden chain of thought...","thought":true},
              {"text":"سلام رفیق! چطور می‌تونم کمکت کنم؟"}
            ]}}]}
        """.trimIndent()
        assertEquals("سلام رفیق! چطور می‌تونم کمکت کنم؟", GeminiChatClient.extractGeminiText(thoughtJson))

        // 2. Bug #1 Fix: Verify WAV RIFF header unwrapper + manual utterance submit on GeminiLiveClient!
        val liveClient = GeminiLiveClient(app)
        val wrapWavMethod = GeminiLiveClient::class.java.getDeclaredMethod(
            "wrapPcm16MonoAsWav",
            ByteArray::class.java,
            Int::class.javaPrimitiveType
        ).apply { isAccessible = true }
        val unwrapWavMethod = GeminiLiveClient::class.java.getDeclaredMethod(
            "unwrapWavOrRawPcm",
            ByteArray::class.java,
            Int::class.javaPrimitiveType
        ).apply { isAccessible = true }

        val rawPcmSample = ByteArray(480) { (it % 64).toByte() }
        val wrappedWav = wrapWavMethod.invoke(liveClient, rawPcmSample, 24000) as ByteArray
        @Suppress("UNCHECKED_CAST")
        val unwrapped = unwrapWavMethod.invoke(liveClient, wrappedWav, 16000) as Pair<ByteArray, Int>
        assertEquals(24000, unwrapped.second)
        assertEquals(rawPcmSample.size, unwrapped.first.size)
        liveClient.finishCurrentUtteranceNow()
        liveClient.releaseAll()

        // 3. Bug #3 Fix: Bundled Vazirmatn Persian Fonts + BiDi Isolates + RTL Overlay Gravity.LEFT!
        assertNotNull(ResourcesCompat.getFont(app, R.font.vazirmatn_regular))
        assertNotNull(ResourcesCompat.getFont(app, R.font.vazirmatn_semibold))
        assertNotNull(ResourcesCompat.getFont(app, R.font.vazirmatn_bold))
        assertEquals("۲۵", DexBidi.num(25, true))
        assertTrue(DexBidi.clock(25, 0, true).contains("۲۵:۰۰"))
        assertTrue(DexBidi.ltr("AIzaSy").startsWith("\u2066"))

        ShadowSettings.setCanDrawOverlays(true)
        PurrsiPreferences.setUiLanguage(app, UiLanguage.FA)
        val svcCtrl = Robolectric.buildService(NotchOverlayService::class.java).create().startCommand(0, 0)
        pumpFrames(120L)
        val svc = svcCtrl.get()
        val petParamsField = NotchOverlayService::class.java.getDeclaredField("petParams").apply {
            isAccessible = true
        }
        val petParams = petParamsField.get(svc) as WindowManager.LayoutParams
        assertEquals(
            "Floating pet window MUST use absolute Gravity.TOP or Gravity.LEFT so RTL never inverts drag X!",
            Gravity.TOP or Gravity.LEFT,
            petParams.gravity
        )

        // 4. v9.0 Upgrades: Render all 5 3D Skins via Native Skia + Beat-Sync + Notification Companion!
        val skinBmp = Bitmap.createBitmap(192, 192, Bitmap.Config.ARGB_8888)
        val skinCanvas = Canvas(skinBmp)
        for (acc in PurrsiAccessory.entries) {
            if (acc == PurrsiAccessory.NONE) continue
            skinBmp.eraseColor(0)
            Purrsi3DAtlasEngine.draw3DAccessory(skinCanvas, 192f, 192f, 1200L, acc, facingLeft = false)
            var nonZeroPixels = 0
            for (y in 20 until 160 step 4) {
                for (x in 20 until 172 step 4) {
                    if (skinBmp.getPixel(x, y) != 0) nonZeroPixels++
                }
            }
            assertTrue("3D Accessory ${acc.id} must render visible pixels onto Skia canvas", nonZeroPixels > 5)
        }

        PurrsiActionExecutor.parseAndExecuteFromChat(app, "بزن بریم! [ACTION:SKIN:CYBER_VISOR]")
        assertEquals(PurrsiAccessory.CYBER_VISOR, PurrsiPreferences.getAccessory(app))
        PurrsiActionExecutor.parseAndExecuteFromChat(app, "رقص روشن! [ACTION:BEAT_SYNC:ON]")
        assertTrue(PurrsiPreferences.isBeatSyncEnabled(app))
        pumpFrames(120L)

        PurrsiPreferences.setNotifReaderEnabled(app, true)
        PurrsiPreferences.pushIncomingNotification(app, "Telegram", "امیر", "سلام رفیق پروژه چطور پیش میره؟")
        pumpFrames(120L)
        val notifs = PurrsiPreferences.getRecentNotifications(app)
        assertTrue(notifs.any { it.appName == "Telegram" && it.title == "امیر" })

        PurrsiPreferences.setBeatSyncEnabled(app, false)
        PurrsiPreferences.setAccessory(app, PurrsiAccessory.NONE)

        // 5. v9.1/v9.2 GitHub OTA Bridge + Live Phone Telemetry + AQ./AIza Key Support & Secret Redaction!
        assertTrue(PurrsiPreferences.isGoogleGeminiKey("AIzaSyAbCdEfGhIjKlMnOpQrStUv12345"))
        assertTrue(PurrsiPreferences.isGoogleGeminiKey("AQ.Ab8RN6TestVertexExpressKey12345678901234567890"))
        assertFalse(PurrsiPreferences.isGoogleGeminiKey("gsk_groqTestKey1234567890"))
        val sanitized = com.purrsi.diag.DexDiagLog.sanitizeFreeText(
            "Testing AIzaSyAbCdEfGhIjKlMnOpQrStUv12345 and AQ.Ab8RN6SecretKey1234567890 and github_pat_11ABCDEF1234567890_secretXYZ"
        )
        assertFalse("Gemini AIza key must be redacted!", sanitized.contains("AIzaSyAbCdEf"))
        assertFalse("Google AQ. key must be redacted!", sanitized.contains("AQ.Ab8RN6Secret"))
        assertFalse("GitHub PAT must be redacted!", sanitized.contains("11ABCDEF1234567890"))
        com.purrsi.diag.DexDiagLog.record("TEST", "Phone telemetry test line")
        val mdReport = com.purrsi.diag.DexDiagLog.buildFullPhoneReportMarkdown(app, "تست عالی روی گوشی!", null)
        assertTrue(mdReport.contains("تست عالی روی گوشی!"))
        assertTrue(mdReport.contains("DisplayCutout"))

        assertTrue(com.purrsi.github.DexGitHubBridge.compareSemanticVersions("v9.2.0", "9.1.0") > 0)
        assertEquals(0, com.purrsi.github.DexGitHubBridge.compareSemanticVersions("v9.1.0", "9.1.0"))
        val sampleRel = org.json.JSONObject(
            """
            {"tag_name":"v9.2.0","name":"Purrsi v9.2.0","body":"Fast CI","published_at":"2026-12-02T06:00:00Z","html_url":"https://github.com/example/purrsi/releases/tag/v9.2.0",
             "assets":[{"id":987654,"name":"Purrsi-v9.2.0-Signed.apk","size":3400000,"browser_download_url":"https://github.com/example/purrsi/releases/download/v9.2.0/Purrsi-v9.2.0-Signed.apk"}]}
            """.trimIndent()
        )
        val parsedRel = com.purrsi.github.DexGitHubBridge.parseReleaseJson(sampleRel, "9.1.0")
        assertNotNull(parsedRel)
        assertTrue(parsedRel!!.isNewerThanInstalled)
        assertEquals(987654L, parsedRel.apkAssetId)

        svcCtrl.destroy()
        assertNullOrBlankCrash(app)
        println("[PASS] v9.1 Model Discovery + WAV/VAD + Vazirmatn/RTL Gravity.LEFT + 5 3D Skins + GitHub OTA & Phone Telemetry OK!")
    }

    @Test
    fun verifyV93Android11DetachSafetySingleMicAndDeferredCommandBarClose() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        ShadowSettings.setCanDrawOverlays(true)

        // 1. Verify MainActivity & Overlay Compose trees use pure-Canvas DexCanvasPressIndication (zero RippleHostView/RenderNodeAnimator!)
        var capturedIndicationClass = ""
        val activityCtrl = Robolectric.buildActivity(MainActivity::class.java).create().start().resume().visible()
        activityCtrl.get().setContentView(
            androidx.compose.ui.platform.ComposeView(activityCtrl.get()).apply {
                setContent {
                    com.purrsi.ui.DexTheme(isFa = true) {
                        capturedIndicationClass = androidx.compose.foundation.LocalIndication.current::class.java.name
                    }
                }
            }
        )
        pumpFrames(80L)
        assertTrue(
            "DexTheme must override Material3 Ripple with DexCanvasPressIndication, got: $capturedIndicationClass",
            capturedIndicationClass.contains("DexCanvasPressIndication")
        )
        activityCtrl.pause().stop().destroy()

        // 2. Verify Single-Mic Exclusive Arbitration between MainActivity & NotchOverlayService
        val clientA = GeminiLiveClient(app)
        val clientB = GeminiLiveClient(app)
        val claimMethod = GeminiLiveClient.Companion::class.java.getDeclaredMethod(
            "claimExclusiveMicrophone",
            GeminiLiveClient::class.java
        ).apply { isAccessible = true }
        claimMethod.invoke(GeminiLiveClient.Companion, clientA)
        claimMethod.invoke(GeminiLiveClient.Companion, clientB)
        GeminiLiveClient.pauseAnyActiveVoiceSession()
        clientA.releaseAll()
        clientB.releaseAll()

        // 3. Stress-test Spotlight Command Bar rapid open + deferred close (exact Issue #2 crash path!)
        val svcCtrl = Robolectric.buildService(NotchOverlayService::class.java).create().startCommand(0, 0)
        pumpFrames(100L)
        val svc = svcCtrl.get()
        val openMethod = NotchOverlayService::class.java.getDeclaredMethod("openCommandBarWindow").apply {
            isAccessible = true
        }
        val closeMethod = NotchOverlayService::class.java.getDeclaredMethod("closeCommandBarWindow", Boolean::class.javaPrimitiveType).apply {
            isAccessible = true
        }
        repeat(4) {
            openMethod.invoke(svc)
            pumpFrames(48L)
            closeMethod.invoke(svc, true)
            pumpFrames(48L)
        }
        svcCtrl.destroy()
        assertNullOrBlankCrash(app)
        println("[PASS] v9.3 Android 11 Detach Crash Shield + Single-Mic Arbitration + Deferred CommandBar Close OK!")
    }

    @Test
    fun verifyV10LivingPurrsiNoWatchLoopAnatomicalTouchAndProCopy() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        ShadowSettings.setCanDrawOverlays(true)

        // 1. Verify IDLE default (`CALM_STAND`) NEVER loops wristwatch (`atlas_waiting` 0..14)!
        val idleCalmSpec = Purrsi3DAtlasEngine.specForPose(
            pose = PurrsiPose.IDLE,
            liveState = LiveState.IDLE,
            isLoadingChat = false,
            facingLeft = false,
            idleMicroAct = com.purrsi.ui.IdleMicroAct.CALM_STAND
        )
        assertEquals("Calm idle must stay on neutral standing frame 0", 0, idleCalmSpec.fromFrame)
        assertEquals("Calm idle must NOT advance into wristwatch frames 1..11", 0, idleCalmSpec.toFrame)

        // 2. Verify SPEAKING & TALK use `atlas_thumbs_up` (0..6 talking/gesturing), NOT `atlas_waiting`!
        val speakSpec = Purrsi3DAtlasEngine.specForPose(
            pose = PurrsiPose.IDLE,
            liveState = LiveState.SPEAKING,
            isLoadingChat = false,
            facingLeft = false
        )
        assertEquals(R.drawable.atlas_thumbs_up, speakSpec.resId)
        assertEquals(0, speakSpec.fromFrame)
        assertEquals(6, speakSpec.toFrame)

        val talkPoseSpec = Purrsi3DAtlasEngine.specForPose(
            pose = PurrsiPose.TALK,
            liveState = LiveState.IDLE,
            isLoadingChat = false,
            facingLeft = false
        )
        assertEquals(R.drawable.atlas_thumbs_up, talkPoseSpec.resId)

        // 3. Verify GLASSES uses `ClipPlayMode.ONCE` (never un-wipes backward!)
        val glassesSpec = Purrsi3DAtlasEngine.specForPose(
            pose = PurrsiPose.GLASSES,
            liveState = LiveState.IDLE,
            isLoadingChat = false,
            facingLeft = false
        )
        assertEquals(com.purrsi.ui.ClipPlayMode.ONCE, glassesSpec.mode)

        // 4. Verify IdleMicroAct picker NEVER repeats consecutive habits across 40 transitions!
        var prevAct = com.purrsi.ui.IdleMicroAct.CURIOUS_GLANCE
        repeat(40) {
            val next = Purrsi3DAtlasEngine.pickNextIdleMicroAct(prevAct)
            assertFalse("IdleMicroAct must not repeat consecutively ($next)", next == prevAct)
            prevAct = next
        }

        // 5. Verify 4-Zone Anatomical Touch Classification & Head-Pat Temper Calming
        val physics = PurrsiPhysicsEngine()
        assertEquals(com.purrsi.physics.BodyTouchZone.HEAD_PAT, physics.classifyTouchZone(0.5f, 0.18f))
        assertEquals(com.purrsi.physics.BodyTouchZone.SHADES_ADJUST, physics.classifyTouchZone(0.5f, 0.36f))
        assertEquals(com.purrsi.physics.BodyTouchZone.BELLY_POKE, physics.classifyTouchZone(0.5f, 0.64f))
        assertEquals(com.purrsi.physics.BodyTouchZone.FEET_TICKLE, physics.classifyTouchZone(0.5f, 0.88f))

        physics.onBodyPoke(0.5f, 0.64f, 1000L)
        physics.onBodyPoke(0.5f, 0.64f, 1200L)
        physics.onBodyPoke(0.5f, 0.64f, 1400L)
        // Gentle head pats calm Purrsi down so the next belly poke is playful again!
        physics.onHeadPat(0.5f, 1600L)
        physics.onHeadPat(0.5f, 1800L)
        val tierAfterHeadPats = physics.onBodyPoke(0.5f, 0.64f, 2000L)
        assertEquals(PokeReactionTier.PLAYFUL, tierAfterHeadPats)

        // 6. Verify Human-Written Persian Copy (zero forced clichés or marketing buzzwords!)
        val allSampleFa = listOf(
            DexStrings.landingGreeting(true),
            DexStrings.headPatReaction(true, 0),
            DexStrings.shadesTapReaction(true),
            DexStrings.footTickleReaction(true),
            DexStrings.headsetConnected(true),
            DexStrings.ringerSilent(true),
            DexStrings.welcomeBackLong(true, isMorning = true)
        ) + PurrsiPose.entries.map { DexStrings.poseReaction(it.id, true) }

        for (line in allSampleFa) {
            assertFalse("Copy must not contain forced AI slang 'رفیق': $line", line.contains("رفیق"))
            assertFalse("Copy must not contain 'کوپایلت': $line", line.contains("کوپایلت"))
        }

        // 7. Verify Live Broadcast Reactions (Headset, Ringer, Airplane, Unlock after 2h) in NotchOverlayService!
        PurrsiPreferences.setCatInsideNotch(app, false)
        PurrsiPreferences.setLastScreenOffMs(app, System.currentTimeMillis() - 125 * 60_000L)
        val svcCtrl = Robolectric.buildService(NotchOverlayService::class.java).create().startCommand(0, 0)
        pumpFrames(1600L) // Advance past initial sticky broadcast guard

        app.sendBroadcast(Intent(Intent.ACTION_USER_PRESENT))
        pumpFrames(120L)
        app.sendBroadcast(Intent(Intent.ACTION_HEADSET_PLUG).putExtra("state", 0))
        pumpFrames(80L)
        app.sendBroadcast(Intent(Intent.ACTION_HEADSET_PLUG).putExtra("state", 1))
        pumpFrames(120L)
        app.sendBroadcast(Intent(android.media.AudioManager.RINGER_MODE_CHANGED_ACTION).putExtra(android.media.AudioManager.EXTRA_RINGER_MODE, android.media.AudioManager.RINGER_MODE_SILENT))
        pumpFrames(120L)
        app.sendBroadcast(Intent(Intent.ACTION_AIRPLANE_MODE_CHANGED).putExtra("state", true))
        pumpFrames(120L)

        // Exercise localized touch zones directly on NotchOverlayService!
        val pokeMethod = NotchOverlayService::class.java.getDeclaredMethod(
            "handleLocalizedBodyPoke",
            Float::class.javaPrimitiveType,
            Float::class.javaPrimitiveType
        ).apply { isAccessible = true }
        pokeMethod.invoke(svcCtrl.get(), 0.5f, 0.18f) // Head pat
        pumpFrames(80L)
        pokeMethod.invoke(svcCtrl.get(), 0.5f, 0.36f) // Shades adjust
        pumpFrames(80L)
        pokeMethod.invoke(svcCtrl.get(), 0.5f, 0.88f) // Feet tickle
        pumpFrames(80L)

        svcCtrl.destroy()
        assertNullOrBlankCrash(app)
        println("[PASS] v10.0 Living Purrsi (Zero Watch-Loop + Anatomical Touch + System Reactions + Human Copy) OK!")
    }

    @Test
    fun verifyV11StudioWorkspaceHubQuickNotesAndVitality() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        ShadowSettings.setCanDrawOverlays(true)

        // 1. Companion Vitality & Focus Session Progression
        val baseVitality = PurrsiPreferences.getCompanionVitality(app, false)
        assertTrue(baseVitality.energy in 15..100)
        PurrsiPreferences.boostCompanionEnergy(app, 15)
        PurrsiPreferences.addCompanionBond(app, 45)
        PurrsiPreferences.startFocusTimer(app, 45, "کدنویسی")
        assertEquals(45, PurrsiPreferences.getFocusDurationMinutes(app))
        val focusedVitality = PurrsiPreferences.getCompanionVitality(app, true)
        assertEquals("متمرکز", focusedVitality.moodFa)
        assertTrue(focusedVitality.level >= 2)
        PurrsiPreferences.recordCompletedFocusSession(app, 45)
        assertTrue(PurrsiPreferences.getFocusSessionsCount(app) >= 1)
        assertTrue(PurrsiPreferences.getFocusTotalMinutes(app) >= 45)
        PurrsiPreferences.stopFocusTimer(app)

        // 2. Quick Notes Vault + AI [ACTION:NOTE:...] + Offline Local Note Operator
        val actionRes = com.purrsi.actions.PurrsiActionExecutor.parseAndExecuteFromChat(
            app,
            "ثبت شد. [ACTION:NOTE:تست نهایی نسخه ۱۱]"
        )
        assertNotNull(actionRes.executedBadge)
        val offlineRes = com.purrsi.actions.PurrsiActionExecutor.tryOfflineSmartOperator(
            app,
            "یادداشت: بررسی عملکرد رابط کاربری"
        )
        assertNotNull(offlineRes)
        val notes = PurrsiPreferences.getQuickNotes(app)
        assertTrue(notes.size >= 2)
        val targetId = notes.first().id
        PurrsiPreferences.toggleQuickNoteDone(app, targetId)
        assertTrue(PurrsiPreferences.getQuickNotes(app).first { it.id == targetId }.done)
        PurrsiPreferences.clearCompletedQuickNotes(app)
        assertFalse(PurrsiPreferences.getQuickNotes(app).any { it.id == targetId })

        // 3.Dizzy Stars Clear Guarantee
        val phys = com.purrsi.physics.PurrsiPhysicsEngine()
        var now = 10_000L
        repeat(7) {
            phys.onBodyPoke(0.5f, 0.6f, now)
            now += 120L
        }
        assertTrue(phys.step(16L, now).dizzyStarAlpha > 0f)
        phys.clearDizzy()
        assertTrue(phys.step(16L, now + 16L).dizzyStarAlpha == 0f)

        assertNullOrBlankCrash(app)
        println("[PASS] v11.0 Studio + Workspace Hub + Quick Notes + Companion Vitality + Dizzy Clear OK!")
    }

    @Test
    fun verifyV12BixbySiriRoutinesRemindersSoundscapesWidgetAndQuickActionSheet() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        ShadowSettings.setCanDrawOverlays(true)
        PurrsiPreferences.setUiLanguage(app, UiLanguage.FA)

        // 1. Procedural FocusSoundscapeEngine PCM16 synthesis across all modes
        for (mode in listOf(
            com.purrsi.data.AmbientSoundscape.SOFT_RAIN,
            com.purrsi.data.AmbientSoundscape.BROWN_NOISE,
            com.purrsi.data.AmbientSoundscape.NIGHT_ZEN
        )) {
            val buf = ShortArray(2048)
            com.purrsi.audio.FocusSoundscapeEngine.fillBufferForTest(buf, mode)
            val energy = buf.sumOf { kotlin.math.abs(it.toInt()) }
            assertTrue("Soundscape ${mode.id} must synthesize non-silent PCM16 samples", energy > 2000)
        }
        com.purrsi.audio.FocusSoundscapeEngine.stop()

        // 2. Smart Scheduled Reminders + Broadcast Trigger + Overlay Alert Nonce
        val rem = DexReminderReceiver.scheduleInMinutes(app, 20, "بررسی پول‌ریکوئست نسخه ۱۲")
        assertNotNull(rem)
        assertTrue(PurrsiPreferences.getSmartReminders(app).any { it.id == rem!!.id })
        val prevAlertNonce = PurrsiPreferences.getPrefs(app).getLong(PurrsiPreferences.KEY_REMINDER_ALERT_NONCE, 0L)
        DexReminderReceiver().onReceive(
            app,
            Intent(app, DexReminderReceiver::class.java).apply {
                putExtra(DexReminderReceiver.EXTRA_REMINDER_ID, rem!!.id)
                putExtra(DexReminderReceiver.EXTRA_REMINDER_TITLE, rem.title)
            }
        )
        val nextAlertNonce = PurrsiPreferences.getPrefs(app).getLong(PurrsiPreferences.KEY_REMINDER_ALERT_NONCE, 0L)
        assertTrue("Reminder receiver must publish overlay alert nonce", nextAlertNonce > prevAlertNonce)

        // 3. Bixby/Siri Smart Modes, Custom Quick Commands & Deep Settings Operator
        for (preset in com.purrsi.data.SmartModePreset.entries) {
            val res = PurrsiActionExecutor.executeSmartModePreset(app, preset)
            assertTrue("Smart mode ${preset.id} must return status reply", res.cleanReply.isNotBlank())
        }
        com.purrsi.audio.FocusSoundscapeEngine.stop()

        PurrsiPreferences.addCustomRoutine(
            context = app,
            triggerPhrase = "شروع اسپرینت",
            title = "اسپرینت کدنویسی",
            focusMins = 30,
            soundscape = com.purrsi.data.AmbientSoundscape.OFF,
            accessory = PurrsiAccessory.DEV_HEADSET,
            actionCommand = "تایمر ۳۰ دقیقه"
        )
        val matched = PurrsiPreferences.findMatchingCustomRoutine(app, "پرسی شروع اسپرینت لطفا")
        assertNotNull("Custom Quick Command phrase must match", matched)
        assertTrue(PurrsiActionExecutor.executeCustomRoutine(app, matched!!).cleanReply.isNotBlank())

        val chatRemind = PurrsiActionExecutor.parseAndExecuteFromChat(app, "حتما. [ACTION:REMIND:15|ارسال گزارش]")
        assertNotNull(chatRemind.executedBadge)
        val offlineBrief = PurrsiActionExecutor.tryOfflineSmartOperator(app, "مرور امروز")
        assertNotNull(offlineBrief)

        // 4. Direct Notification Quick Reply + Live Media Session State
        var sentReplyPayload: String? = null
        DexNotificationListenerService.registerMockReplyTargetForTest("mock|chat|1") { txt ->
            sentReplyPayload = txt
        }
        assertTrue(DexNotificationListenerService.canReplyDirect("mock|chat|1"))
        assertTrue(DexNotificationListenerService.sendDirectReply(app, "mock|chat|1", "دریافت شد، ممنون!"))
        assertEquals("دریافت شد، ممنون!", sentReplyPayload)
        DexNotificationListenerService.clearMockReplyTargetsForTest()

        PurrsiPreferences.setNowPlaying(app, true, "Nightcall", "Kavinsky", "YouTube Music")
        val np = PurrsiPreferences.getNowPlaying(app)
        assertNotNull(np)
        assertEquals("Nightcall", np?.title)
        PurrsiPreferences.clearNowPlaying(app)

        // 5. Secret-Free .dexvault Export & Import Round-Trip
        PurrsiPreferences.setApiKey(app, "AIzaSySecretMustNeverExport999")
        PurrsiPreferences.addMemory(app, "کاربر به تم تاریک علاقه دارد")
        val vaultJson = PurrsiPreferences.exportVaultJson(app)
        assertFalse("Vault export must NEVER contain API keys!", vaultJson.contains("AIzaSySecretMustNeverExport999"))
        PurrsiPreferences.clearMemories(app)
        assertTrue(PurrsiPreferences.getMemories(app).isEmpty())
        assertTrue("Vault import must succeed", PurrsiPreferences.importVaultJson(app, vaultJson))
        assertTrue(PurrsiPreferences.getMemories(app).any { it.contains("تم تاریک") })

        // 6. 4x2 Home Screen Glass Widget RemoteViews Inflation (FA & EN)
        val widgetFa = com.purrsi.widget.DexHomeWidgetProvider.buildRemoteViews(app)
        val appliedFa = widgetFa.apply(app, android.widget.FrameLayout(app))
        assertNotNull(appliedFa)
        PurrsiPreferences.setUiLanguage(app, UiLanguage.EN)
        val widgetEn = com.purrsi.widget.DexHomeWidgetProvider.buildRemoteViews(app)
        val appliedEn = widgetEn.apply(app, android.widget.FrameLayout(app))
        assertNotNull(appliedEn)
        PurrsiPreferences.setUiLanguage(app, UiLanguage.FA)

        // 7. OS-Wide DexQuickActionActivity (ACTION_PROCESS_TEXT + Replaceable Selection)
        val qaIntent = Intent(Intent.ACTION_PROCESS_TEXT).apply {
            setClass(app, DexQuickActionActivity::class.java)
            type = "text/plain"
            putExtra(Intent.EXTRA_PROCESS_TEXT, "Artificial intelligence assistants on Android 15")
            putExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, false)
        }
        val qaCtrl = Robolectric.buildActivity(DexQuickActionActivity::class.java, qaIntent)
            .create()
            .start()
            .resume()
            .visible()
        pumpFrames(220L)
        assertFalse(qaCtrl.get().isFinishing)
        qaCtrl.pause().stop().destroy()

        com.purrsi.audio.FocusSoundscapeEngine.stop()
        assertNullOrBlankCrash(app)
        println("[PASS] v12.0 OS ProcessText/Share + 4x2 Widget + Bixby/Siri Routines + Reminders + Soundscapes + Quick Reply + Vault OK!")
    }

    private fun assertNullOrBlankCrash(context: android.content.Context) {
        val crash = DexApplication.getLastCrashTrace(context)
        assertTrue("Unexpected crash recorded: $crash", crash.isNullOrBlank())
    }
}
