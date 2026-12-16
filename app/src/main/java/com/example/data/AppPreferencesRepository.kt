package com.example.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.crypto.SamCryptoEngine
import com.example.model.AppLockConfig
import com.example.model.AppLockMode
import com.example.model.CryptoIdentity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.security.PrivateKey
import java.util.UUID

private val Context.samDataStore by preferencesDataStore(name = "sam_chat_secure_prefs")

class AppPreferencesRepository(private val context: Context) {

    private object Keys {
        val DARK_THEME = booleanPreferencesKey("dark_theme")
        val LOCK_MODE = stringPreferencesKey("lock_mode")
        val PASSCODE_HASH = stringPreferencesKey("passcode_hash")
        val BIOMETRIC_ENABLED = booleanPreferencesKey("biometric_enabled")
        val AUTO_LOCK_SECONDS = intPreferencesKey("auto_lock_seconds")
        val HIDE_NOTIF_PREVIEW = booleanPreferencesKey("hide_notif_preview")
        val SCREEN_PRIVACY = booleanPreferencesKey("screen_privacy")
        val DEVICE_ID = stringPreferencesKey("device_id")
        val WRAPPED_PRIVATE_KEY = stringPreferencesKey("wrapped_private_key")
        val PUBLIC_KEY_B64 = stringPreferencesKey("public_key_b64")
        val KEY_FINGERPRINT = stringPreferencesKey("key_fingerprint")
        val KEYSTORE_BACKED = booleanPreferencesKey("keystore_backed")
    }

    val isDarkThemeFlow: Flow<Boolean> = context.samDataStore.data.map { prefs ->
        prefs[Keys.DARK_THEME] ?: true
    }

    val appLockConfigFlow: Flow<AppLockConfig> = context.samDataStore.data.map { prefs ->
        val modeStr = prefs[Keys.LOCK_MODE] ?: AppLockMode.NONE.name
        val mode = runCatching { AppLockMode.valueOf(modeStr) }.getOrDefault(AppLockMode.NONE)
        AppLockConfig(
            mode = mode,
            biometricEnabled = prefs[Keys.BIOMETRIC_ENABLED] ?: false,
            autoLockSeconds = prefs[Keys.AUTO_LOCK_SECONDS] ?: 60,
            hideNotificationPreview = prefs[Keys.HIDE_NOTIF_PREVIEW] ?: true,
            screenPrivacyEnabled = prefs[Keys.SCREEN_PRIVACY] ?: false
        )
    }

    suspend fun setDarkTheme(enabled: Boolean) {
        context.samDataStore.edit { it[Keys.DARK_THEME] = enabled }
    }

    suspend fun saveAppLockPasscode(mode: AppLockMode, rawPasscode: String?) {
        context.samDataStore.edit { prefs ->
            prefs[Keys.LOCK_MODE] = mode.name
            if (mode == AppLockMode.NONE || rawPasscode.isNullOrBlank()) {
                prefs.remove(Keys.PASSCODE_HASH)
                prefs[Keys.BIOMETRIC_ENABLED] = false
            } else {
                prefs[Keys.PASSCODE_HASH] = SamCryptoEngine.hashPasscode(rawPasscode)
            }
        }
    }

    suspend fun verifyAppLockPasscode(candidate: String): Boolean {
        val hash = context.samDataStore.data.first()[Keys.PASSCODE_HASH] ?: return false
        return SamCryptoEngine.verifyPasscode(candidate, hash)
    }

    suspend fun updateSecurityToggles(
        biometricEnabled: Boolean? = null,
        autoLockSeconds: Int? = null,
        hideNotificationPreview: Boolean? = null,
        screenPrivacyEnabled: Boolean? = null
    ) {
        context.samDataStore.edit { prefs ->
            biometricEnabled?.let { prefs[Keys.BIOMETRIC_ENABLED] = it }
            autoLockSeconds?.let { prefs[Keys.AUTO_LOCK_SECONDS] = it }
            hideNotificationPreview?.let { prefs[Keys.HIDE_NOTIF_PREVIEW] = it }
            screenPrivacyEnabled?.let { prefs[Keys.SCREEN_PRIVACY] = it }
        }
    }

    suspend fun getOrCreateDeviceCryptoIdentity(): Pair<CryptoIdentity, PrivateKey> {
        val prefs = context.samDataStore.data.first()
        val (wrapKey, keystoreBacked) = SamCryptoEngine.ensureMasterWrapKey()

        val existingWrappedPriv = prefs[Keys.WRAPPED_PRIVATE_KEY]
        val existingPub = prefs[Keys.PUBLIC_KEY_B64]
        val existingDeviceId = prefs[Keys.DEVICE_ID]

        if (existingWrappedPriv != null && existingPub != null && existingDeviceId != null) {
            val restoredPriv = runCatching {
                val privB64 = SamCryptoEngine.unwrapSecretWithKeystore(existingWrappedPriv, wrapKey)
                SamCryptoEngine.decodePrivateKey(privB64)
            }.getOrNull()

            if (restoredPriv != null) {
                val identity = CryptoIdentity(
                    deviceId = existingDeviceId,
                    publicKeyB64 = existingPub,
                    fingerprint = prefs[Keys.KEY_FINGERPRINT]
                        ?: SamCryptoEngine.computeFingerprint(existingPub),
                    keystoreBacked = prefs[Keys.KEYSTORE_BACKED] ?: keystoreBacked
                )
                return identity to restoredPriv
            }
        }

        val keyPair = SamCryptoEngine.generateEcIdentityKeyPair()
        val pubB64 = SamCryptoEngine.encodePublicKey(keyPair.public)
        val privB64 = SamCryptoEngine.encodePrivateKey(keyPair.private)
        val wrappedPriv = SamCryptoEngine.wrapSecretWithKeystore(privB64, wrapKey)
        val fingerprint = SamCryptoEngine.computeFingerprint(pubB64)
        val deviceId = existingDeviceId ?: UUID.randomUUID().toString()

        context.samDataStore.edit { editPrefs ->
            editPrefs[Keys.DEVICE_ID] = deviceId
            editPrefs[Keys.WRAPPED_PRIVATE_KEY] = wrappedPriv
            editPrefs[Keys.PUBLIC_KEY_B64] = pubB64
            editPrefs[Keys.KEY_FINGERPRINT] = fingerprint
            editPrefs[Keys.KEYSTORE_BACKED] = keystoreBacked
        }

        return CryptoIdentity(
            deviceId = deviceId,
            publicKeyB64 = pubB64,
            fingerprint = fingerprint,
            keystoreBacked = keystoreBacked
        ) to keyPair.private
    }

    suspend fun wipeLocalKeysAndSession() {
        context.samDataStore.edit { it.clear() }
    }
}
