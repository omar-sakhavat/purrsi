package com.purrsi

import com.purrsi.diag.DexQaAgent
import com.purrsi.feature.vision.DexCameraOcr
import com.purrsi.ui.Purrsi3DAtlasEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** v14.0.3 — readable shirt text when facing left, AI-first camera reading, relay URL masking. */
class V1403FixesTest {

    @Test
    fun everyMirroredAtlasExists() {
        val map = Purrsi3DAtlasEngine.MIRRORED_ATLAS
        assertEquals(22, map.size)
        assertEquals(22, map.values.toSet().size)
        val dir = listOf(File("src/main/res/drawable-nodpi"), File("app/src/main/res/drawable-nodpi")).first { it.isDirectory }
        val missing = dir.listFiles()!!.map { it.name }
            .filter { it.startsWith("atlas_") && it.endsWith(".webp") && !it.endsWith("_m.webp") }
            .map { it.removeSuffix(".webp") }
            .filter { it !in setOf("atlas_walk_left", "atlas_walk_right", "atlas_drag_left", "atlas_drag_right") }
            .filter { !File(dir, "${it}_m.webp").isFile }
        assertTrue("no mirrored copy: $missing", missing.isEmpty())
    }

    @Test
    fun latinGuessKeepsEnglishOnPhoneOnly() {
        assertTrue(DexCameraOcr.looksLikeLatinText("PHARMACY OPEN 24 HOURS\nPlease ring the bell"))
        assertFalse(DexCameraOcr.looksLikeLatinText(null))
        assertFalse(DexCameraOcr.looksLikeLatinText("Il1 jl ,s lj 4 ~ r JJ"))   // ML Kit junk from Persian
        assertFalse(DexCameraOcr.looksLikeLatinText("داروخانه شبانه روزی open"))
        assertFalse(DexCameraOcr.looksLikeLatinText("OK"))
    }

    @Test
    fun relayPathNeverShown() {
        val shown = DexQaAgent.maskUrl("https://purrsi-relay.example.workers.dev/abcdef0123456789secret")
        assertEquals("https://purrsi-relay.example.workers.dev/<22 chars>", shown)
        assertEquals("https://generativelanguage.googleapis.com", DexQaAgent.maskUrl("https://generativelanguage.googleapis.com"))
    }
}
