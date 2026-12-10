package com.purrsi

import com.purrsi.data.DexSecretBox
import javax.crypto.spec.SecretKeySpec

/**
 * Robolectric does not provide AndroidKeyStore. Use a stable in-memory AES key so
 * persistence and migration tests exercise real AES-GCM rather than failing closed
 * because the host JVM has no Android Keystore provider.
 */
internal object TestSecretBox {
    fun install() {
        DexSecretBox.keyProviderForTests = {
            SecretKeySpec(ByteArray(32) { (it + 1).toByte() }, "AES")
        }
    }
}
