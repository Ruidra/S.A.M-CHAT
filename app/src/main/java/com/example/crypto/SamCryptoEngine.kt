package com.example.crypto

import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.example.model.EncryptedEnvelope
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.PublicKey
import java.security.SecureRandom
import java.security.spec.ECGenParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Cryptographic engine for S.A.M CHAT using standard Java/Android JCA primitives:
 * - AndroidKeyStore AES-256-GCM wrapping key for local private key and secret protection
 * - ECDH (secp256r1 / P-256) + HKDF-SHA256 + AES-256-GCM for end-to-end message encryption
 * - PBKDF2WithHmacSHA256 salted passcode hashing for App Lock credentials
 */
object SamCryptoEngine {

    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val MASTER_WRAP_ALIAS = "sam_chat_master_wrap_v1"
    private const val AES_GCM_TRANSFORMATION = "AES/GCM/NoPadding"
    private const val GCM_TAG_BITS = 128
    private const val GCM_IV_BYTES = 12
    private const val PBKDF2_ITERATIONS = 100_000
    private const val PBKDF2_KEY_BITS = 256

    private val secureRandom = SecureRandom()

    fun isAndroidKeystoreAvailable(): Boolean {
        return runCatching {
            KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            true
        }.getOrDefault(false)
    }

    fun ensureMasterWrapKey(): Pair<SecretKey, Boolean> {
        val keystoreResult = runCatching {
            val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            val existing = keyStore.getKey(MASTER_WRAP_ALIAS, null) as? SecretKey
            if (existing != null) {
                return@runCatching existing to true
            }
            val keyGen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
            val builder = KeyGenParameterSpec.Builder(
                MASTER_WRAP_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                builder.setUnlockedDeviceRequired(false)
            }
            keyGen.init(builder.build())
            keyGen.generateKey() to true
        }
        return keystoreResult.getOrElse {
            // JVM unit-test fallback only (when AndroidKeyStore provider does not exist)
            val fallbackBytes = ByteArray(32).apply { secureRandom.nextBytes(this) }
            SecretKeySpec(fallbackBytes, "AES") to false
        }
    }

    fun generateEcIdentityKeyPair(): KeyPair {
        val generator = KeyPairGenerator.getInstance("EC")
        generator.initialize(ECGenParameterSpec("secp256r1"), secureRandom)
        return generator.generateKeyPair()
    }

    fun encodePublicKey(publicKey: PublicKey): String = b64Encode(publicKey.encoded)

    fun decodePublicKey(publicKeyB64: String): PublicKey {
        val bytes = b64Decode(publicKeyB64)
        return KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(bytes))
    }

    fun encodePrivateKey(privateKey: PrivateKey): String = b64Encode(privateKey.encoded)

    fun decodePrivateKey(privateKeyB64: String): PrivateKey {
        val bytes = b64Decode(privateKeyB64)
        return KeyFactory.getInstance("EC").generatePrivate(PKCS8EncodedKeySpec(bytes))
    }

    fun computeFingerprint(publicKeyB64: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(b64Decode(publicKeyB64))
        return digest.take(12).joinToString("") { "%02X".format(it) }
            .chunked(4)
            .joinToString(" ")
    }

    fun encryptMessage(
        plaintext: String,
        recipientPublicKeyB64: String
    ): EncryptedEnvelope {
        val recipientPub = decodePublicKey(recipientPublicKeyB64)
        val ephemeralPair = generateEcIdentityKeyPair()
        val sharedSecret = deriveEcdhSharedSecret(ephemeralPair.private, recipientPub)
        val aesKey = hkdfSha256(
            ikm = sharedSecret,
            salt = "SAM-CHAT-E2EE-v1".toByteArray(Charsets.UTF_8),
            info = "msg-payload".toByteArray(Charsets.UTF_8),
            lengthBytes = 32
        )

        val iv = ByteArray(GCM_IV_BYTES).also { secureRandom.nextBytes(it) }
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(aesKey, "AES"), GCMParameterSpec(GCM_TAG_BITS, iv))
        val ciphertext = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))

        return EncryptedEnvelope(
            ciphertextB64 = b64Encode(ciphertext),
            ivB64 = b64Encode(iv),
            ephemeralPublicKeyB64 = encodePublicKey(ephemeralPair.public)
        )
    }

    fun decryptMessage(
        envelope: EncryptedEnvelope,
        recipientPrivateKey: PrivateKey
    ): String {
        val ephemeralPub = decodePublicKey(envelope.ephemeralPublicKeyB64)
        val sharedSecret = deriveEcdhSharedSecret(recipientPrivateKey, ephemeralPub)
        val aesKey = hkdfSha256(
            ikm = sharedSecret,
            salt = "SAM-CHAT-E2EE-v1".toByteArray(Charsets.UTF_8),
            info = "msg-payload".toByteArray(Charsets.UTF_8),
            lengthBytes = 32
        )

        val iv = b64Decode(envelope.ivB64)
        val ciphertext = b64Decode(envelope.ciphertextB64)
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(aesKey, "AES"), GCMParameterSpec(GCM_TAG_BITS, iv))
        val plaintextBytes = cipher.doFinal(ciphertext)
        return String(plaintextBytes, Charsets.UTF_8)
    }

    fun wrapSecretWithKeystore(plainSecret: String, wrapKey: SecretKey): String {
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, wrapKey)
        val iv = cipher.iv
        val encrypted = cipher.doFinal(plainSecret.toByteArray(Charsets.UTF_8))
        return b64Encode(iv) + ":" + b64Encode(encrypted)
    }

    fun unwrapSecretWithKeystore(wrappedPayload: String, wrapKey: SecretKey): String {
        val parts = wrappedPayload.split(":")
        require(parts.size == 2) { "Malformed wrapped secret payload" }
        val iv = b64Decode(parts[0])
        val ciphertext = b64Decode(parts[1])
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, wrapKey, GCMParameterSpec(GCM_TAG_BITS, iv))
        return String(cipher.doFinal(ciphertext), Charsets.UTF_8)
    }

    fun hashPasscode(passcode: String): String {
        val salt = ByteArray(16).also { secureRandom.nextBytes(it) }
        val derived = pbkdf2(passcode, salt)
        return b64Encode(salt) + ":" + b64Encode(derived)
    }

    fun verifyPasscode(candidate: String, storedSaltAndHash: String): Boolean {
        val parts = storedSaltAndHash.split(":")
        if (parts.size != 2) return false
        val salt = b64Decode(parts[0])
        val expected = b64Decode(parts[1])
        val actual = pbkdf2(candidate, salt)
        return MessageDigest.isEqual(expected, actual)
    }

    private fun b64Encode(bytes: ByteArray): String =
        runCatching { android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP) }
            .getOrElse { java.util.Base64.getEncoder().encodeToString(bytes) }

    private fun b64Decode(value: String): ByteArray =
        runCatching { android.util.Base64.decode(value, android.util.Base64.NO_WRAP) }
            .getOrElse { java.util.Base64.getDecoder().decode(value) }

    fun sha256Hex(input: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }

    private fun deriveEcdhSharedSecret(privateKey: PrivateKey, publicKey: PublicKey): ByteArray {
        val agreement = KeyAgreement.getInstance("ECDH")
        agreement.init(privateKey)
        agreement.doPhase(publicKey, true)
        return agreement.generateSecret()
    }

    private fun hkdfSha256(
        ikm: ByteArray,
        salt: ByteArray,
        info: ByteArray,
        lengthBytes: Int
    ): ByteArray {
        val prkMac = Mac.getInstance("HmacSHA256")
        prkMac.init(SecretKeySpec(salt, "HmacSHA256"))
        val prk = prkMac.doFinal(ikm)

        val expandMac = Mac.getInstance("HmacSHA256")
        expandMac.init(SecretKeySpec(prk, "HmacSHA256"))
        val okm = ByteArray(lengthBytes)
        var t = ByteArray(0)
        var offset = 0
        var counter = 1
        while (offset < lengthBytes) {
            expandMac.reset()
            expandMac.update(t)
            expandMac.update(info)
            expandMac.update(counter.toByte())
            t = expandMac.doFinal()
            val copyLen = minOf(t.size, lengthBytes - offset)
            System.arraycopy(t, 0, okm, offset, copyLen)
            offset += copyLen
            counter++
        }
        return okm
    }

    private fun pbkdf2(passcode: String, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(passcode.toCharArray(), salt, PBKDF2_ITERATIONS, PBKDF2_KEY_BITS)
        return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
    }
}
