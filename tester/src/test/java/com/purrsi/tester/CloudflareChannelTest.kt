package com.purrsi.tester

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CloudflareChannelTest {

    // Vectors computed independently with tools/test-channel/ctl.py (Python) and Node crypto (= worker.js).
    @Test fun signatureMatchesWorkerAndController() {
        assertEquals(
            "5e63d3760a02794583901b7e5a00af55c5ea5985cfe96e95f9a923f4b7507bd3",
            CloudflareChannel.sign("k3y-for-tests-0123456789abcdefghijklmnopq", 1765000000000L, "ABCDEFGHIJKLMNOPqrstuvwx",
                "POST", "/v1/dev/reply", "{\"ref\":7,\"text\":\"پرسی ✓\"}")
        )
        assertEquals(
            "8de900c4c8a32e4e3746c6152cd8a1c93372c5034d90e42778bbd02bccebbd2b",
            CloudflareChannel.sign("k3y", 1L, "0123456789abcdef", "GET", "/v1/dev/poll?after=3&wait=20", "")
        )
    }

    @Test fun pairingLineIsParsedStrictly() {
        assertEquals("https://ptc-1a2b.example.workers.dev" to "ABCDE23456", CloudflareChannel.parsePairing("ptc-1a2b.example.workers.dev#ABCDE23456"))
        assertEquals("https://ptc-1a2b.example.workers.dev" to "ABCDE23456", CloudflareChannel.parsePairing(" https://PTC-1a2b.example.workers.dev/#abcde-23456 \n"))
        assertNull(CloudflareChannel.parsePairing("http://ptc.example.workers.dev#ABCDE23456"))      // https only
        assertNull(CloudflareChannel.parsePairing("ptc.example.workers.dev/evil#ABCDE23456"))        // no paths
        assertNull(CloudflareChannel.parsePairing("user@ptc.example.workers.dev#ABCDE23456"))        // no userinfo
        assertNull(CloudflareChannel.parsePairing("ptc.example.workers.dev#ABC"))                    // code length
        assertNull(CloudflareChannel.parsePairing("ptc.example.workers.dev"))                        // no code
        assertNull(CloudflareChannel.parsePairing("localhost#ABCDE23456"))                           // needs a dot
    }

    @Test fun pollIsParsedAndSorted() {
        val p = CloudflareChannel.parsePoll("{\"now\":99,\"cmds\":[{\"id\":5,\"ts\":90,\"cmd\":\"info\"},{\"id\":3,\"ts\":80,\"cmd\":\"pet\"}]}")
        assertEquals(99L, p.now)
        assertEquals(listOf(3L, 5L), p.cmds.map { it.id })
        assertTrue(CloudflareChannel.parsePoll("{\"now\":1}").cmds.isEmpty())
    }

    @Test fun noncesAreUniqueAndValid() {
        val a = CloudflareChannel.nonce(); val b = CloudflareChannel.nonce()
        assertTrue(a != b && Regex("^[A-Za-z0-9]{24}$").matches(a))
    }
}
