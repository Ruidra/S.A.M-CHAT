package com.example.data

import com.example.BuildConfig
import com.example.auth.EmailOtpBackend
import com.example.auth.InviteServerDecision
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
    const val GOOGLE_STUN_URL: String = "stun:stun.l.google.com:19302"

    /**
     * Compile-time build-type check. Only true in debug builds; forced to false in release APKs.
     */
    val isDevelopmentBuild: Boolean
        get() = BuildConfig.DEBUG && BuildConfig.ALLOW_DEV_OTP_BYPASS

    val isSupabaseConfigured: Boolean
        get() = supabaseUrl.startsWith("https://") &&
            !supabaseUrl.contains("your-project") &&
            supabaseAnonKey.isNotBlank() &&
            !supabaseAnonKey.contains("YOUR_SUPABASE_ANON_KEY")

    val realtimeWebSocketUrl: String
        get() {
            val wsBase = supabaseUrl
                .replaceFirst("https://", "wss://")
                .replaceFirst("http://", "ws://")
            return "$wsBase/realtime/v1/websocket?apikey=$supabaseAnonKey&vsn=1.0.0"
        }
}

sealed class ApiResult<out T> {
    data class Success<T>(val data: T) : ApiResult<T>()
    data class Failure(val message: String, val code: Int = -1) : ApiResult<Nothing>()
}

data class SupabaseAuthSession(
    val accessToken: String,
    val refreshToken: String,
    val userId: String,
    val email: String
)

data class ServerProfileSummary(
    val role: String,
    val approvalStatus: String
)

/**
 * Production HTTP integration for Supabase Auth (Email OTP), PostgREST, and Edge Functions.
 * Never embeds service_role credentials; uses user JWT + public anon key under PostgreSQL RLS.
 */
class SupabaseClient(
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()
) : EmailOtpBackend {
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    override val isConfigured: Boolean
        get() = SupabaseConfig.isSupabaseConfigured

    override suspend fun requestEmailOtp(email: String): ApiResult<Unit> = withContext(Dispatchers.IO) {
        if (!SupabaseConfig.isSupabaseConfigured) {
            return@withContext ApiResult.Failure(
                "Supabase URL and Anon Key are not configured in AI Studio Secrets."
            )
        }
        val payload = JSONObject().apply {
            put("email", email.trim().lowercase())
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

    override suspend fun verifyEmailOtp(email: String, otpCode: String): ApiResult<SupabaseAuthSession> =
        withContext(Dispatchers.IO) {
            if (!SupabaseConfig.isSupabaseConfigured) {
                return@withContext ApiResult.Failure("Supabase backend not configured.")
            }
            val normalizedEmail = email.trim().lowercase()
            val payload = JSONObject().apply {
                put("email", normalizedEmail)
                put("token", otpCode.trim())
                put("type", "email")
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
                        val errMsg = extractSupabaseErrorMessage(bodyStr, response.code)
                        return@withContext ApiResult.Failure(errMsg, response.code)
                    }
                    val json = JSONObject(bodyStr)
                    val user = json.getJSONObject("user")
                    val verifiedEmail = user.optString("email", "").trim().lowercase()
                    if (verifiedEmail.isBlank()) {
                        return@withContext ApiResult.Failure("Supabase session missing verified email.")
                    }
                    ApiResult.Success(
                        SupabaseAuthSession(
                            accessToken = json.getString("access_token"),
                            refreshToken = json.optString("refresh_token"),
                            userId = user.getString("id"),
                            email = verifiedEmail
                        )
                    )
                }
            }.getOrElse { e ->
                ApiResult.Failure(e.localizedMessage ?: "Network error")
            }
        }

    /**
     * Never sends a client-supplied email address; the Edge Function extracts the verified
     * email strictly from the authenticated Supabase JWT/user.
     */
    override suspend fun verifyInviteOrAllowlist(
        accessToken: String,
        inviteCode: String?
    ): ApiResult<InviteServerDecision> = withContext(Dispatchers.IO) {
        if (!SupabaseConfig.isSupabaseConfigured) {
            return@withContext ApiResult.Failure("Supabase backend not configured.")
        }
        val payload = JSONObject().apply {
            if (!inviteCode.isNullOrBlank()) put("inviteCode", inviteCode.trim())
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
                if (response.code == 403) {
                    val json = runCatching { JSONObject(bodyStr) }.getOrNull()
                    return@withContext ApiResult.Success(
                        InviteServerDecision(
                            approved = false,
                            method = null,
                            reason = json?.optString("reason")?.takeIf { it.isNotBlank() }
                                ?: "invitation_denied"
                        )
                    )
                }
                if (!response.isSuccessful) {
                    return@withContext ApiResult.Failure(
                        extractSupabaseErrorMessage(bodyStr, response.code),
                        response.code
                    )
                }
                val json = JSONObject(bodyStr)
                ApiResult.Success(
                    InviteServerDecision(
                        approved = json.optBoolean("approved", false),
                        method = json.optString("method").takeIf { it.isNotBlank() },
                        reason = json.optString("reason").takeIf { it.isNotBlank() }
                    )
                )
            }
        }.getOrElse { ApiResult.Failure(it.localizedMessage ?: "Edge function request failed") }
    }

    suspend fun upsertProfileAndIdentityKey(
        accessToken: String,
        userId: String,
        username: String,
        displayName: String,
        email: String,
        publicKeyB64: String,
        fingerprint: String,
        deviceName: String
    ): ApiResult<ServerProfileSummary> = withContext(Dispatchers.IO) {
        if (!SupabaseConfig.isSupabaseConfigured) {
            return@withContext ApiResult.Failure("Supabase backend not configured.")
        }
        val profilePatchBody = JSONObject().apply {
            put("username", username)
            put("display_name", displayName)
            put("email", email.trim().lowercase())
        }
        val profileReq = Request.Builder()
            .url("${SupabaseConfig.supabaseUrl}/rest/v1/profiles?id=eq.$userId")
            .addHeader("apikey", SupabaseConfig.supabaseAnonKey)
            .addHeader("Authorization", "Bearer $accessToken")
            .addHeader("Prefer", "return=representation")
            .patch(profilePatchBody.toString().toRequestBody(jsonMediaType))
            .build()

        val profileSummary = runCatching {
            httpClient.newCall(profileReq).execute().use { resp ->
                val bodyStr = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return@withContext ApiResult.Failure(
                        extractSupabaseErrorMessage(bodyStr, resp.code),
                        resp.code
                    )
                }
                val arr = JSONArray(bodyStr)
                if (arr.length() == 0) {
                    return@withContext ApiResult.Failure("Profile not initialized by server authorization.", 403)
                }
                val row = arr.getJSONObject(0)
                val approval = row.optString("approval_status", "pending")
                if (approval != "approved") {
                    return@withContext ApiResult.Failure("Account approval is required before device registration.", 403)
                }
                ServerProfileSummary(
                    role = row.optString("role", "member"),
                    approvalStatus = approval
                )
            }
        }.getOrElse { return@withContext ApiResult.Failure(it.localizedMessage ?: "Profile update failed") }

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
                    return@withContext ApiResult.Failure("Device registration failed (${resp.code})", resp.code)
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
                when (val keyRes = executeUnit(keyReq)) {
                    is ApiResult.Success -> ApiResult.Success(profileSummary)
                    is ApiResult.Failure -> keyRes
                }
            }
        }.getOrElse { ApiResult.Failure(it.localizedMessage ?: "Failed uploading device key") }
    }

    suspend fun callAdminInvitesEndpoint(
        accessToken: String,
        payload: JSONObject
    ): ApiResult<JSONObject> = withContext(Dispatchers.IO) {
        if (!SupabaseConfig.isSupabaseConfigured) {
            return@withContext ApiResult.Failure("Supabase backend not configured.")
        }
        val request = Request.Builder()
            .url("${SupabaseConfig.supabaseUrl}/functions/v1/admin-invites")
            .addHeader("apikey", SupabaseConfig.supabaseAnonKey)
            .addHeader("Authorization", "Bearer $accessToken")
            .addHeader("Content-Type", "application/json")
            .post(payload.toString().toRequestBody(jsonMediaType))
            .build()

        runCatching {
            httpClient.newCall(request).execute().use { response ->
                val bodyStr = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    return@withContext ApiResult.Failure(
                        extractSupabaseErrorMessage(bodyStr, response.code),
                        response.code
                    )
                }
                ApiResult.Success(JSONObject(bodyStr))
            }
        }.getOrElse { ApiResult.Failure(it.localizedMessage ?: "Admin request failed") }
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

    suspend fun createCallRecord(
        accessToken: String,
        callId: String,
        callerId: String,
        calleeId: String,
        callType: String,
        sdpOffer: String
    ): ApiResult<Unit> = withContext(Dispatchers.IO) {
        if (!SupabaseConfig.isSupabaseConfigured) {
            return@withContext ApiResult.Failure("Supabase backend not configured.")
        }
        val body = JSONObject().apply {
            put("id", callId)
            put("caller_id", callerId)
            put("callee_id", calleeId)
            put("call_type", callType)
            put("status", "ringing")
            put("sdp_offer", sdpOffer)
        }
        val request = Request.Builder()
            .url("${SupabaseConfig.supabaseUrl}/rest/v1/calls")
            .addHeader("apikey", SupabaseConfig.supabaseAnonKey)
            .addHeader("Authorization", "Bearer $accessToken")
            .post(body.toString().toRequestBody(jsonMediaType))
            .build()
        executeUnit(request)
    }

    suspend fun updateCallRecord(
        accessToken: String,
        callId: String,
        status: String,
        sdpAnswer: String? = null,
        durationSeconds: Int? = null
    ): ApiResult<Unit> = withContext(Dispatchers.IO) {
        if (!SupabaseConfig.isSupabaseConfigured) {
            return@withContext ApiResult.Failure("Supabase backend not configured.")
        }
        val body = JSONObject().apply {
            put("status", status)
            if (sdpAnswer != null) put("sdp_answer", sdpAnswer)
            if (durationSeconds != null) put("duration_seconds", durationSeconds)
            if (status in listOf("ended", "missed", "rejected")) {
                put("ended_at", java.time.Instant.now().toString())
            }
        }
        val request = Request.Builder()
            .url("${SupabaseConfig.supabaseUrl}/rest/v1/calls?id=eq.$callId")
            .addHeader("apikey", SupabaseConfig.supabaseAnonKey)
            .addHeader("Authorization", "Bearer $accessToken")
            .patch(body.toString().toRequestBody(jsonMediaType))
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
                        extractSupabaseErrorMessage(body, response.code),
                        response.code
                    )
                }
            }
        }.getOrElse { e ->
            ApiResult.Failure(e.localizedMessage ?: "Network error")
        }
    }

    private fun extractSupabaseErrorMessage(rawBody: String, httpCode: Int): String {
        val parsed = runCatching {
            val json = JSONObject(rawBody)
            listOf("msg", "error_description", "message", "error")
                .firstNotNullOfOrNull { key -> json.optString(key).takeIf { it.isNotBlank() } }
        }.getOrNull()
        return parsed ?: rawBody.ifBlank { "Request failed ($httpCode)" }
    }
}
