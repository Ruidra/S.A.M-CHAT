package com.example.auth

import com.example.data.ApiResult
import com.example.data.SupabaseAuthSession

data class InviteServerDecision(
    val approved: Boolean,
    val method: String? = null,
    val reason: String? = null
)

/**
 * Production backend contract for Supabase Email OTP authentication and
 * server-side invitation / approved_emails verification.
 */
interface EmailOtpBackend {
    val isConfigured: Boolean
    suspend fun requestEmailOtp(email: String): ApiResult<Unit>
    suspend fun verifyEmailOtp(email: String, otpCode: String): ApiResult<SupabaseAuthSession>
    suspend fun verifyInviteOrAllowlist(
        accessToken: String,
        inviteCode: String?
    ): ApiResult<InviteServerDecision>
}

sealed class EmailOtpRequestOutcome {
    data class Sent(
        val email: String,
        val issuedAtEpochMs: Long
    ) : EmailOtpRequestOutcome()

    data class ValidationError(val message: String) : EmailOtpRequestOutcome()
    data class Unavailable(val explanation: String) : EmailOtpRequestOutcome()
}

sealed class EmailOtpVerifyOutcome {
    data class Verified(val session: SupabaseAuthSession) : EmailOtpVerifyOutcome()
    data class InvalidCode(val message: String) : EmailOtpVerifyOutcome()
    data class Expired(val message: String) : EmailOtpVerifyOutcome()
    data class Error(val message: String) : EmailOtpVerifyOutcome()
}

sealed class EmailInviteOutcome {
    data class Approved(val method: String) : EmailInviteOutcome()
    data class Denied(val message: String, val reasonCode: String? = null) : EmailInviteOutcome()
    data class Error(val message: String) : EmailInviteOutcome()
}

/**
 * Production Email OTP & Invitation Verification Service.
 * - Uses Supabase POST /auth/v1/otp (email + create_user) and POST /auth/v1/verify (type="email").
 * - Enforces email validation, resend cooldowns, OTP expiration checks, and error classification.
 * - Never sends or trusts client-supplied emails for authorization; invite verification derives
 *   the verified email strictly from the authenticated Supabase JWT on the server.
 */
class EmailOtpAuthService(
    private val backend: EmailOtpBackend,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val otpExpiryWindowMs: Long = DEFAULT_OTP_EXPIRY_MS
) {
    companion object {
        const val DEFAULT_RESEND_COOLDOWN_SECONDS = 60
        const val DEFAULT_OTP_EXPIRY_MS = 10 * 60 * 1000L // 10 minutes
        private val EMAIL_REGEX = Regex("^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$")

        fun normalizeEmail(raw: String): String = raw.trim().lowercase()

        fun isValidEmail(raw: String): Boolean {
            val normalized = normalizeEmail(raw)
            return normalized.length <= 254 && EMAIL_REGEX.matches(normalized)
        }
    }

    suspend fun requestOtp(
        rawEmail: String,
        cooldownRemainingSeconds: Int = 0
    ): EmailOtpRequestOutcome {
        val email = normalizeEmail(rawEmail)
        if (!isValidEmail(email)) {
            return EmailOtpRequestOutcome.ValidationError("Enter a valid email address.")
        }
        if (cooldownRemainingSeconds > 0) {
            return EmailOtpRequestOutcome.ValidationError(
                "Please wait ${cooldownRemainingSeconds}s before requesting another verification code."
            )
        }
        if (!backend.isConfigured) {
            return EmailOtpRequestOutcome.Unavailable(
                "Supabase backend is not configured. Add SUPABASE_URL and SUPABASE_ANON_KEY in AI Studio Secrets."
            )
        }

        return when (val res = backend.requestEmailOtp(email)) {
            is ApiResult.Success -> EmailOtpRequestOutcome.Sent(
                email = email,
                issuedAtEpochMs = clockMs()
            )
            is ApiResult.Failure -> EmailOtpRequestOutcome.Unavailable(
                formatRequestFailure(res.message, res.code)
            )
        }
    }

    suspend fun verifyOtp(
        rawEmail: String,
        otpCode: String,
        issuedAtEpochMs: Long? = null
    ): EmailOtpVerifyOutcome {
        val email = normalizeEmail(rawEmail)
        if (!isValidEmail(email)) {
            return EmailOtpVerifyOutcome.Error("Enter a valid email address.")
        }
        val cleanCode = otpCode.trim()
        if (cleanCode.length != 6 || !cleanCode.all { it.isDigit() }) {
            return EmailOtpVerifyOutcome.InvalidCode("Enter the 6-digit verification code sent to your email.")
        }
        if (issuedAtEpochMs != null && (clockMs() - issuedAtEpochMs) > otpExpiryWindowMs) {
            return EmailOtpVerifyOutcome.Expired(
                "Your verification code has expired. Please request a new code."
            )
        }
        if (!backend.isConfigured) {
            return EmailOtpVerifyOutcome.Error("Supabase backend is not configured.")
        }

        return when (val res = backend.verifyEmailOtp(email, cleanCode)) {
            is ApiResult.Success -> {
                if (res.data.email.isBlank()) {
                    EmailOtpVerifyOutcome.Error("Authenticated session did not return a verified email.")
                } else {
                    EmailOtpVerifyOutcome.Verified(res.data)
                }
            }
            is ApiResult.Failure -> classifyVerifyFailure(res.message, res.code)
        }
    }

    suspend fun verifyInvitation(
        session: SupabaseAuthSession?,
        inviteCode: String
    ): EmailInviteOutcome {
        if (session == null || session.accessToken.isBlank()) {
            return EmailInviteOutcome.Error("Authenticated email session required. Verify OTP first.")
        }
        if (!backend.isConfigured) {
            return EmailInviteOutcome.Error("Supabase backend is not configured.")
        }
        val cleanInvite = inviteCode.trim().takeIf { it.isNotEmpty() }
        if (cleanInvite != null && cleanInvite.length < 6) {
            return EmailInviteOutcome.Denied(
                "Enter a valid invitation code (or leave blank if your email is pre-approved).",
                "invalid_format"
            )
        }

        return when (val res = backend.verifyInviteOrAllowlist(session.accessToken, cleanInvite)) {
            is ApiResult.Success -> {
                val decision = res.data
                if (decision.approved) {
                    EmailInviteOutcome.Approved(decision.method ?: "server_verified")
                } else {
                    EmailInviteOutcome.Denied(
                        mapInviteRejectionReason(decision.reason),
                        decision.reason
                    )
                }
            }
            is ApiResult.Failure -> EmailInviteOutcome.Error(res.message)
        }
    }

    private fun formatRequestFailure(rawMessage: String, httpCode: Int): String {
        val lower = rawMessage.lowercase()
        return when {
            httpCode == 429 || lower.contains("rate limit") || lower.contains("too many") ->
                "Too many OTP requests. Please wait a minute before trying again."
            lower.contains("smtp") || lower.contains("email") && lower.contains("provider") ->
                "Email delivery is unavailable on Supabase Auth ($rawMessage)."
            else ->
                "Could not send verification email ($rawMessage)."
        }
    }

    private fun classifyVerifyFailure(rawMessage: String, httpCode: Int): EmailOtpVerifyOutcome {
        val lower = rawMessage.lowercase()
        return when {
            lower.contains("expired") || lower.contains("otp_expired") ->
                EmailOtpVerifyOutcome.Expired("This verification code has expired. Request a new code.")
            httpCode == 400 || httpCode == 401 || httpCode == 403 || httpCode == 422 ||
                lower.contains("invalid") || lower.contains("token") ->
                EmailOtpVerifyOutcome.InvalidCode("Invalid verification code. Check your email and try again.")
            else ->
                EmailOtpVerifyOutcome.Error(rawMessage.ifBlank { "Verification failed ($httpCode)" })
        }
    }

    private fun mapInviteRejectionReason(reason: String?): String = when (reason) {
        "invitation_already_used" -> "This invitation code has already been claimed and cannot be reused."
        "invitation_email_mismatch" -> "This invitation code is restricted to a different email address."
        "invalid_or_expired_invite" -> "Invitation code is invalid, revoked, or expired."
        "invitation_required" -> "An invitation code or pre-approved email allowlist entry is required."
        "account_not_eligible" -> "This account is suspended or rejected and cannot be approved."
        "verified_email_required" -> "Your email address must be verified before invitation authorization."
        else -> "Invitation not approved or expired."
    }
}
