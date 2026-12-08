package com.purrsi

import androidx.test.core.app.ApplicationProvider
import com.purrsi.diag.DexQaAgent
import com.purrsi.diag.DexQaWave67
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** v14.0.1 — remote QA commands for waves 6 + 7. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = DexApplication::class)
class V1401QaWave67Test {
    private val ctx get() = ApplicationProvider.getApplicationContext<android.content.Context>()

    @Test
    fun similarity() {
        assertEquals(100, DexQaWave67.similarity("PHARMACY OPEN", "pharmacy  open"))
        assertEquals(100, DexQaWave67.similarity("داروخانه شبانه روزی", "داروخانه شبانه روزي"))
        assertTrue(DexQaWave67.similarity("Please ring the bell", "Plase rinq the bell") in 80..95)
        assertEquals(0, DexQaWave67.similarity("abc", ""))
    }

    @Test
    fun helpListsTheNewCommands() {
        listOf("/dex ocr", "/dex vnote", "/dex see", "/dex game", "/dex pet", "/dex walk", "/dex wave67").forEach {
            assertTrue(it, DexQaAgent.HELP.contains(it))
        }
    }

    @Test
    fun intentsAndPetCommands() = runBlocking {
        val out = DexQaAgent.execute(ctx, "intents")
        assertTrue(out, out.contains("VOICE_NOTE:START") && out.contains("SEE_SCREEN") && out.contains("STAR_GAME"))
        val own = DexQaAgent.execute(ctx, "intents ستاره بگیر")
        assertTrue(own, own.lines().size == 1 && own.contains("STAR_GAME"))
        val pet = DexQaAgent.execute(ctx, "pet")
        assertTrue(pet, pet.contains("mood") && pet.contains("edgeWalk=false"))
        val game = DexQaAgent.execute(ctx, "game")
        assertTrue(game, game.contains("score"))
    }
}
