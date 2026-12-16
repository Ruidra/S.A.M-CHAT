package com.example.auth

import com.example.data.ApiResult
import com.example.data.SupabaseAuthSession
import com.example.data.SupabaseConfig

/**
 * Abstraction over the production Supabase Auth / Edge Function backend so both
 * development and production authentication paths can be exercised in unit tests.
 */
interface PhoneOtpBackend {
    val isConfigured: Boolean
    suspend fun requestPhoneOtp(phoneE164: String): ApiResult<Unit>
    suspend fun verifyPhoneOtp(phoneE164: String, otpCode: String): ApiResult<SupabaseAuthSession>
    suspend fun verifyInviteOrAllowlist(
        accessToken: String,
        inviteCode: String?,
        phoneE164: String
    ): ApiResult<Boolean>
}

sealed class OtpRequestOutcome {
    /** Real SMS OTP was accepted by Supabase Auth for delivery. */
    data class ProductionSmsSent(val phoneE164: String) : OtpRequestOutcome()

    /**
     * Development-build-only local test path.
     * No SMS was sent and Supabase Auth SMS was not called.
     */
    data class DevModeReady(
        val phoneE164: String,
        val documentedTestCode: String
    ) : OtpRequestOutcome()

    /** Real SMS authentication is unavailable (missing credentials, no SMS provider, or API failure). */
    data class SmsUnavailable(
        val explanation: String,
        val canOfferDevMode: Boolean
    ) : OtpRequestOutcome()

    data class ValidationError(val message: String) : OtpRequestOutcome()
}

sealed class OtpVerifyOutcome {
    data class ProductionVerified(val session: SupabaseAuthSession) : OtpVerifyOutcome()
    data class DevVerified(val phoneE164: String) : OtpVerifyOutcome()
    data class Error(val message: String) : OtpVerifyOutcome()
}

sealed class InviteVerifyOutcome {
    data object Approved : InviteVerifyOutcome()
    data class Error(val message: String) : InviteVerifyOutcome()
}

/**
 * Coordinates S.A.M CHAT's dual-mode phone verification flow:
 * - Production path: Real Supabase Phone OTP (/auth/v1/otp & /auth/v1/verify) + Edge Function invite check.
 * - Development path: Strictly restricted to debug builds (isDevelopmentBuild == true). Allows local
 *   testing using the documented fixed code [DEV_TEST_OTP_CODE] without calling or pretending to send SMS.
 */
class PhoneOtpAuthService(
    private val backend: PhoneOtpBackend,
    val isDevelopmentBuild: Boolean = SupabaseConfig.isDevelopmentBuild
) {
    companion object {
        /**
         * Documented fixed development test OTP code.
         * Only honored when [isDevelopmentBuild] is true (compiled out of release builds).
         */
        const val DEV_TEST_OTP_CODE = "123456"

        /**
         * Documented fixed development invitation code for local registration evaluation
         * when Supabase Edge Functions are not connected.
         */
        const val DEV_TEST_INVITE_CODE = "SAM-DEV-2026"
    }

    suspend fun requestOtp(phoneE164: String, useDevMode: Boolean): OtpRequestOutcome {
        val cleanPhone = phoneE164.trim()
        if (!Regex("^\\+[1-9]\\d{6,14}$").matches(cleanPhone)) {
            return OtpRequestOutcome.ValidationError("Enter a valid phone number in international format.")
        }

        if (useDevMode) {
            if (!isDevelopmentBuild) {
                return OtpRequestOutcome.ValidationError(
                    "Development OTP mode is disabled in production builds."
                )
            }
            return OtpRequestOutcome.DevModeReady(
                phoneE164 = cleanPhone,
                documentedTestCode = DEV_TEST_OTP_CODE
            )
        }

        if (!backend.isConfigured) {
            return OtpRequestOutcome.SmsUnavailable(
                explanation = "Real SMS authentication is unavailable because Supabase credentials " +
                    "(SUPABASE_URL and SUPABASE_ANON_KEY) are not configured in AI Studio Secrets. " +
                    "No SMS was sent.",
                canOfferDevMode = isDevelopmentBuild
            )
        }

        return when (val res = backend.requestPhoneOtp(cleanPhone)) {
            is ApiResult.Success -> OtpRequestOutcome.ProductionSmsSent(cleanPhone)
            is ApiResult.Failure -> OtpRequestOutcome.SmsUnavailable(
                explanation = formatSmsUnavailableExplanation(res.message, res.code),
                canOfferDevMode = isDevelopmentBuild
            )
        }
    }

    suspend fun verifyOtp(
        phoneE164: String,
        otpCode: String,
        useDevMode: Boolean
    ): OtpVerifyOutcome {
        val cleanCode = otpCode.trim()
        if (cleanCode.length != 6 || !cleanCode.all { it.isDigit() }) {
            return OtpVerifyOutcome.Error("Enter the 6-digit verification code.")
        }

        if (useDevMode) {
            if (!isDevelopmentBuild) {
                return OtpVerifyOutcome.Error(
                    "Development OTP bypass is strictly disabled in production builds."
                )
            }
            return if (cleanCode == DEV_TEST_OTP_CODE) {
                OtpVerifyOutcome.DevVerified(phoneE164)
            } else {
                OtpVerifyOutcome.Error(
                    "Invalid development test code. Enter the documented dev code: $DEV_TEST_OTP_CODE."
                )
            }
        }

        if (!backend.isConfigured) {
            return OtpVerifyOutcome.Error(
                "Supabase backend is not configured. Cannot verify production SMS OTP."
            )
        }

        return when (val res = backend.verifyPhoneOtp(phoneE164, cleanCode)) {
            is ApiResult.Success -> OtpVerifyOutcome.ProductionVerified(res.data)
            is ApiResult.Failure -> OtpVerifyOutcome.Error(res.message)
        }
    }

    suspend fun verifyInvitation(
        session: SupabaseAuthSession?,
        inviteCode: String,
        phoneE164: String,
        useDevMode: Boolean,
        localApprovedPhones: Set<String> = emptySet(),
        localActiveInvites: Set<String> = emptySet()
    ): InviteVerifyOutcome {
        val cleanInvite = inviteCode.trim()

        if (useDevMode) {
            if (!isDevelopmentBuild) {
                return InviteVerifyOutcome.Error(
                    "Development invitation bypass is strictly disabled in production builds."
                )
            }
            val phonePreApproved = localApprovedPhones.contains(phoneE164)
            val validDevInvite = cleanInvite.equals(DEV_TEST_INVITE_CODE, ignoreCase = true) ||
                localActiveInvites.any { it.equals(cleanInvite, ignoreCase = true) }

            return if (phonePreApproved || validDevInvite) {
                InviteVerifyOutcome.Approved
            } else if (cleanInvite.isBlank()) {
                InviteVerifyOutcome.Error(
                    "Enter the documented dev invitation code ($DEV_TEST_INVITE_CODE) to continue."
                )
            } else {
                InviteVerifyOutcome.Error(
                    "Unrecognized dev invitation code. Use $DEV_TEST_INVITE_CODE in Development Mode."
                )
            }
        }

        if (session == null) {
            return InviteVerifyOutcome.Error("Session missing. Complete phone OTP verification first.")
        }
        if (cleanInvite.length < 6) {
            return InviteVerifyOutcome.Error("Enter your administrator-issued invitation code.")
        }
        return when (val res = backend.verifyInviteOrAllowlist(session.accessToken, cleanInvite, session.phone)) {
            is ApiResult.Success -> {
                if (res.data) InviteVerifyOutcome.Approved
                else InviteVerifyOutcome.Error("Invitation not approved, expired, or phone number not allowlisted.")
            }
            is ApiResult.Failure -> InviteVerifyOutcome.Error(res.message)
        }
    }

    private fun formatSmsUnavailableExplanation(rawMessage: String, httpCode: Int): String {
        val lower = rawMessage.lowercase()
        return when {
            lower.contains("sms") || lower.contains("provider") || lower.contains("twilio") ||
                lower.contains("phone") || lower.contains("unsupported") || lower.contains("disabled") ->
                "Real SMS authentication is unavailable: Supabase has no active paid SMS provider " +
                    "or rejected SMS dispatch ($rawMessage). No SMS was sent."
            httpCode == 401 || httpCode == 403 ->
                "Real SMS authentication could not be authorized by Supabase ($rawMessage). No SMS was sent."
            httpCode >= 500 ->
                "Supabase Auth SMS service returned a server error ($rawMessage). No SMS was sent."
            else ->
                "Real SMS authentication is currently unavailable ($rawMessage). No SMS was sent."
        }
    }
}
