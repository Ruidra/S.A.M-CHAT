package com.example.data

import com.example.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

object SupabaseConfig {
    val supabaseUrl: String = BuildConfig.SUPABASE_URL.trim().trimEnd('/')
    val supabaseAnonKey: String = BuildConfig.SUPABASE_ANON_KEY.trim()
    val turnServerUrl: String = BuildConfig.TURN_SERVER_URL.trim()

    val isSupabaseConfigured: Boolean
        get() = supabaseUrl.startsWith("https://") &&
            !supabaseUrl.contains("your-project") &&
            supabaseAnonKey.isNotBlank() &&
            !supabaseAnonKey.contains("YOUR_SUPABASE_ANON_KEY")

    val isTurnConfigured: Boolean
        get() = turnServerUrl.startsWith("turn:") &&
            !turnServerUrl.contains("your-turn-server")
}

sealed class ApiResult<out T> {
    data class Success<T>(val data: T) : ApiResult<T>()
    data class Failure(val message: String, val code: Int = -1) : ApiResult<Nothing>()
}

data class SupabaseAuthSession(
    val accessToken: String,
    val refreshToken: String,
    val userId: String,
    val phone: String
)

/**
 * Production HTTP integration for Supabase Auth, PostgREST, and Edge Functions.
 * Never embeds service_role credentials; uses user JWT + public anon key under PostgreSQL RLS.
 */
class SupabaseClient(
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()
) {
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    suspend fun requestPhoneOtp(phoneE164: String): ApiResult<Unit> = withContext(Dispatchers.IO) {
        if (!SupabaseConfig.isSupabaseConfigured) {
            return@withContext ApiResult.Failure(
                "Supabase URL and Anon Key are not configured in AI Studio Secrets."
            )
        }
        val payload = JSONObject().apply {
            put("phone", phoneE164)
            put("create_user", true)
        }
        val request = Request.Builder()
            .url("${SupabaseConfig.supabaseUrl}/auth/v1/otp")
            .addHeader("apikey", SupabaseConfig.supabaseAnonKey)
            .addHeader("Content-Type", "application/json")
            .post(payload.toString().toRequestBody(jsonMediaType))
            .build()

        executeUnit(request)
    }

    suspend fun verifyPhoneOtp(phoneE164: String, otpCode: String): ApiResult<SupabaseAuthSession> =
        withContext(Dispatchers.IO) {
            if (!SupabaseConfig.isSupabaseConfigured) {
                return@withContext ApiResult.Failure("Supabase backend not configured.")
            }
            val payload = JSONObject().apply {
                put("phone", phoneE164)
                put("token", otpCode)
                put("type", "sms")
            }
            val request = Request.Builder()
                .url("${SupabaseConfig.supabaseUrl}/auth/v1/verify")
                .addHeader("apikey", SupabaseConfig.supabaseAnonKey)
                .addHeader("Content-Type", "application/json")
                .post(payload.toString().toRequestBody(jsonMediaType))
                .build()

            runCatching {
                httpClient.newCall(request).execute().use { response ->
                    val bodyStr = response.body?.string().orEmpty()
                    if (!response.isSuccessful) {
                        val errMsg = runCatching { JSONObject(bodyStr).optString("msg", bodyStr) }
                            .getOrDefault(bodyStr)
                        return@withContext ApiResult.Failure(
                            errMsg.ifBlank { "OTP verification failed (${response.code})" },
                            response.code
                        )
                    }
                    val json = JSONObject(bodyStr)
                    val user = json.getJSONObject("user")
                    ApiResult.Success(
                        SupabaseAuthSession(
                            accessToken = json.getString("access_token"),
                            refreshToken = json.optString("refresh_token"),
                            userId = user.getString("id"),
                            phone = user.optString("phone", phoneE164)
                        )
                    )
                }
            }.getOrElse { e ->
                ApiResult.Failure(e.localizedMessage ?: "Network error")
            }
        }

    suspend fun verifyInviteOrAllowlist(
        accessToken: String,
        inviteCode: String?,
        phoneE164: String
    ): ApiResult<Boolean> = withContext(Dispatchers.IO) {
        if (!SupabaseConfig.isSupabaseConfigured) {
            return@withContext ApiResult.Failure("Supabase backend not configured.")
        }
        val payload = JSONObject().apply {
            if (!inviteCode.isNullOrBlank()) put("inviteCode", inviteCode.trim())
            put("phoneE164", phoneE164)
        }
        val request = Request.Builder()
            .url("${SupabaseConfig.supabaseUrl}/functions/v1/verify-invite-and-approve")
            .addHeader("apikey", SupabaseConfig.supabaseAnonKey)
            .addHeader("Authorization", "Bearer $accessToken")
            .addHeader("Content-Type", "application/json")
            .post(payload.toString().toRequestBody(jsonMediaType))
            .build()

        runCatching {
            httpClient.newCall(request).execute().use { response ->
                val bodyStr = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    return@withContext ApiResult.Failure("Authorization denied (${response.code})", response.code)
                }
                val approved = JSONObject(bodyStr).optBoolean("approved", false)
                ApiResult.Success(approved)
            }
        }.getOrElse { ApiResult.Failure(it.localizedMessage ?: "Edge function request failed") }
    }

    suspend fun upsertProfileAndIdentityKey(
        accessToken: String,
        userId: String,
        username: String,
        displayName: String,
        phoneE164: String,
        publicKeyB64: String,
        fingerprint: String,
        deviceName: String
    ): ApiResult<Unit> = withContext(Dispatchers.IO) {
        if (!SupabaseConfig.isSupabaseConfigured) {
            return@withContext ApiResult.Failure("Supabase backend not configured.")
        }
        val profileBody = JSONObject().apply {
            put("id", userId)
            put("username", username)
            put("display_name", displayName)
            put("phone_e164", phoneE164)
        }
        val profileReq = Request.Builder()
            .url("${SupabaseConfig.supabaseUrl}/rest/v1/profiles")
            .addHeader("apikey", SupabaseConfig.supabaseAnonKey)
            .addHeader("Authorization", "Bearer $accessToken")
            .addHeader("Prefer", "resolution=merge-duplicates")
            .post(profileBody.toString().toRequestBody(jsonMediaType))
            .build()

        val profileRes = executeUnit(profileReq)
        if (profileRes is ApiResult.Failure) return@withContext profileRes

        val deviceBody = JSONObject().apply {
            put("user_id", userId)
            put("device_name", deviceName)
            put("platform", "android")
            put("keystore_backed", true)
        }
        val deviceReq = Request.Builder()
            .url("${SupabaseConfig.supabaseUrl}/rest/v1/devices")
            .addHeader("apikey", SupabaseConfig.supabaseAnonKey)
            .addHeader("Authorization", "Bearer $accessToken")
            .addHeader("Prefer", "return=representation")
            .post(deviceBody.toString().toRequestBody(jsonMediaType))
            .build()

        runCatching {
            httpClient.newCall(deviceReq).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return@withContext ApiResult.Failure("Device registration failed (${resp.code})")
                }
                val arr = JSONArray(resp.body?.string().orEmpty())
                val deviceId = arr.getJSONObject(0).getString("id")
                val keyBody = JSONObject().apply {
                    put("user_id", userId)
                    put("device_id", deviceId)
                    put("public_key_b64", publicKeyB64)
                    put("key_fingerprint", fingerprint)
                }
                val keyReq = Request.Builder()
                    .url("${SupabaseConfig.supabaseUrl}/rest/v1/identity_keys")
                    .addHeader("apikey", SupabaseConfig.supabaseAnonKey)
                    .addHeader("Authorization", "Bearer $accessToken")
                    .post(keyBody.toString().toRequestBody(jsonMediaType))
                    .build()
                executeUnit(keyReq)
            }
        }.getOrElse { ApiResult.Failure(it.localizedMessage ?: "Failed uploading device key") }
    }

    suspend fun sendEncryptedMessage(
        accessToken: String,
        conversationId: String,
        senderId: String,
        ciphertextB64: String,
        ivB64: String,
        ephemeralPubB64: String,
        messageType: String = "text"
    ): ApiResult<Unit> = withContext(Dispatchers.IO) {
        if (!SupabaseConfig.isSupabaseConfigured) {
            return@withContext ApiResult.Failure("Supabase backend not configured.")
        }
        val body = JSONObject().apply {
            put("conversation_id", conversationId)
            put("sender_id", senderId)
            put("message_type", messageType)
            put("ciphertext_b64", ciphertextB64)
            put("iv_b64", ivB64)
            put("ephemeral_pub_b64", ephemeralPubB64)
        }
        val request = Request.Builder()
            .url("${SupabaseConfig.supabaseUrl}/rest/v1/messages")
            .addHeader("apikey", SupabaseConfig.supabaseAnonKey)
            .addHeader("Authorization", "Bearer $accessToken")
            .post(body.toString().toRequestBody(jsonMediaType))
            .build()
        executeUnit(request)
    }

    private fun executeUnit(request: Request): ApiResult<Unit> {
        return runCatching {
            httpClient.newCall(request).execute().use { response ->
                if (response.isSuccessful) {
                    ApiResult.Success(Unit)
                } else {
                    val body = response.body?.string().orEmpty()
                    ApiResult.Failure(
                        body.ifBlank { "Request failed (${response.code})" },
                        response.code
                    )
                }
            }
        }.getOrElse { e ->
            ApiResult.Failure(e.localizedMessage ?: "Network error")
        }
    }
}
