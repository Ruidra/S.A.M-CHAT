package com.example

import com.example.crypto.SamCryptoEngine
import com.example.data.SupabaseConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import javax.crypto.AEADBadTagException

class SamCryptoAndAppTest {

    @Test
    fun ecdhAesGcm_roundTripEncryptAndDecrypt() {
        val alice = SamCryptoEngine.generateEcIdentityKeyPair()
        val bob = SamCryptoEngine.generateEcIdentityKeyPair()
        val bobPubB64 = SamCryptoEngine.encodePublicKey(bob.public)

        val secretMessage = "Dhaka +880 meeting confirmed at 19:30."
        val envelope = SamCryptoEngine.encryptMessage(secretMessage, bobPubB64)

        assertNotEquals(secretMessage, envelope.ciphertextB64)
        val decryptedByBob = SamCryptoEngine.decryptMessage(envelope, bob.private)
        assertEquals(secretMessage, decryptedByBob)

        var failed = false
        try {
            SamCryptoEngine.decryptMessage(envelope, alice.private)
        } catch (_: AEADBadTagException) {
            failed = true
        }
        assertTrue("Expected AEADBadTagException for unauthorized key", failed)
    }

    @Test
    fun secretWrapping_roundTripEncryptAndDecrypt() {
        val (wrapKey, _) = SamCryptoEngine.ensureMasterWrapKey()
        val rawSecret = "private-identity-material-v1"
        val wrapped = SamCryptoEngine.wrapSecretWithKeystore(rawSecret, wrapKey)
        assertNotEquals(rawSecret, wrapped)
        assertEquals(rawSecret, SamCryptoEngine.unwrapSecretWithKeystore(wrapped, wrapKey))
    }

    @Test
    fun pbkdf2PasscodeHashing_verifiesAndRejectsIncorrect() {
        val storedHash = SamCryptoEngine.hashPasscode("8492")
        assertFalse(storedHash.contains("8492"))
        assertTrue(SamCryptoEngine.verifyPasscode("8492", storedHash))
        assertFalse(SamCryptoEngine.verifyPasscode("0000", storedHash))
    }

    @Test
    fun placeholderConfig_isNotReportedAsLiveBackend() {
        assertFalse(SupabaseConfig.isSupabaseConfigured)
        assertFalse(SupabaseConfig.isTurnConfigured)
    }
}
