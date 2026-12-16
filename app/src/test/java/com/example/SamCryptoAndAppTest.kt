package com.example

import com.example.auth.InviteVerifyOutcome
import com.example.auth.OtpRequestOutcome
import com.example.auth.OtpVerifyOutcome
import com.example.auth.PhoneOtpAuthService
import com.example.auth.PhoneOtpBackend
import com.example.calling.CallSignal
import com.example.calling.StunOnlyIceServerProvider
import com.example.calling.SupabaseRealtimeSignaling
import com.example.crypto.SamCryptoEngine
import com.example.data.ApiResult
import com.example.data.SupabaseAuthSession
import com.example.data.SupabaseConfig
import com.example.model.AppLockConfig
import com.example.model.AuthStep
import com.example.viewmodel.SamUiState
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import javax.crypto.AEADBadTagException

class SamCryptoAndAppTest {

    private class FakePhoneOtpBackend(
        override val isConfigured: Boolean,
        var requestResult: ApiResult<Unit> = ApiResult.Success(Unit),
        var verifyResult: ApiResult<SupabaseAuthSession> = ApiResult.Success(
            SupabaseAuthSession("jwt-access", "jwt-refresh", "user-prod-1", "+8801712345678")
        ),
        var inviteResult: ApiResult<Boolean> = ApiResult.Success(true)
    ) : PhoneOtpBackend {
        var requestOtpCalls = 0
        var verifyOtpCalls = 0
        var verifyInviteCalls = 0

        override suspend fun requestPhoneOtp(phoneE164: String): ApiResult<Unit> {
            requestOtpCalls++
            return requestResult
        }

        override suspend fun verifyPhoneOtp(phoneE164: String, otpCode: String): ApiResult<SupabaseAuthSession> {
            verifyOtpCalls++
            return verifyResult
        }

        override suspend fun verifyInviteOrAllowlist(
            accessToken: String,
            inviteCode: String?,
            phoneE164: String
        ): ApiResult<Boolean> {
            verifyInviteCalls++
            return inviteResult
        }
    }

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
        assertEquals("stun:stun.l.google.com:19302", SupabaseConfig.GOOGLE_STUN_URL)
    }

    @Test
    fun stunOnlyIceProvider_usesGooglePublicStun() {
        val provider = StunOnlyIceServerProvider()
        val servers = provider.getIceServers()
        assertTrue(provider.isStunOnly)
        assertEquals(1, servers.size)
        assertTrue(servers.first().urls.contains("stun:stun.l.google.com:19302"))
    }

    @Test
    fun realtimeSignaling_parsesOfferAnswerAndIceSignals() {
        val signaling = SupabaseRealtimeSignaling()

        val offerJson = """
            {
              "topic": "realtime:sam_calls_u2",
              "event": "broadcast",
              "payload": {
                "type": "broadcast",
                "event": "webrtc_offer",
                "payload": {
                  "callId": "call-123",
                  "callerId": "u1",
                  "callerName": "Arif",
                  "calleeId": "u2",
                  "callType": "VIDEO",
                  "sdp": "v=0..."
                }
              }
            }
        """.trimIndent()
        val offer = signaling.parsePhoenixMessage(offerJson) as CallSignal.Offer
        assertEquals("call-123", offer.callId)
        assertEquals("VIDEO", offer.callType)

        val iceJson = """
            {
              "topic": "realtime:sam_call_call-123",
              "event": "broadcast",
              "payload": {
                "type": "broadcast",
                "event": "webrtc_ice",
                "payload": {
                  "callId": "call-123",
                  "senderId": "u1",
                  "sdpMid": "0",
                  "sdpMLineIndex": 0,
                  "candidate": "candidate:1 1 UDP 2122260223 192.0.2.1 54400 typ host"
                }
              }
            }
        """.trimIndent()
        val ice = signaling.parsePhoenixMessage(iceJson) as CallSignal.IceCandidate
        assertEquals("0", ice.sdpMid)
        assertEquals(0, ice.sdpMLineIndex)
    }

    @Test
    fun startupDefaults_disableScreenPrivacyByDefaultAndStartOnWelcome() {
        val lockConfig = AppLockConfig()
        assertFalse(
            "screenPrivacyEnabled must default to false so FLAG_SECURE does not black out virtual/streaming displays on launch",
            lockConfig.screenPrivacyEnabled
        )

        val initialState = SamUiState()
        assertTrue(initialState.isInitializing)
        assertNull(initialState.startupError)
        assertFalse(initialState.isAuthenticated)
        assertEquals(AuthStep.WELCOME, initialState.authStep)
        assertFalse(initialState.appLockConfig.screenPrivacyEnabled)
    }

    @Test
    fun developmentModePhoneAuth_verifiesDocumentedCodeLocallyWithoutCallingSupabaseSms() = runTest {
        val backend = FakePhoneOtpBackend(isConfigured = false)
        val service = PhoneOtpAuthService(backend = backend, isDevelopmentBuild = true)

        val req = service.requestOtp("+8801712345678", useDevMode = true)
        assertTrue(req is OtpRequestOutcome.DevModeReady)
        assertEquals(PhoneOtpAuthService.DEV_TEST_OTP_CODE, (req as OtpRequestOutcome.DevModeReady).documentedTestCode)
        assertEquals(0, backend.requestOtpCalls)

        val wrongOtp = service.verifyOtp("+8801712345678", "999999", useDevMode = true)
        assertTrue(wrongOtp is OtpVerifyOutcome.Error)
        assertEquals(0, backend.verifyOtpCalls)

        val rightOtp = service.verifyOtp("+8801712345678", PhoneOtpAuthService.DEV_TEST_OTP_CODE, useDevMode = true)
        assertTrue(rightOtp is OtpVerifyOutcome.DevVerified)
        assertEquals(0, backend.verifyOtpCalls)

        val wrongInvite = service.verifyInvitation(
            session = null,
            inviteCode = "BAD-CODE",
            phoneE164 = "+8801712345678",
            useDevMode = true
        )
        assertTrue(wrongInvite is InviteVerifyOutcome.Error)

        val validInvite = service.verifyInvitation(
            session = null,
            inviteCode = PhoneOtpAuthService.DEV_TEST_INVITE_CODE,
            phoneE164 = "+8801712345678",
            useDevMode = true
        )
        assertTrue(validInvite is InviteVerifyOutcome.Approved)
        assertEquals(0, backend.verifyInviteCalls)
    }

    @Test
    fun productionBuild_strictlyBlocksDevModeBypassAndUsesRealSupabaseOtp() = runTest {
        val backend = FakePhoneOtpBackend(isConfigured = true)
        val prodService = PhoneOtpAuthService(backend = backend, isDevelopmentBuild = false)

        // Attempting to enable dev mode in a production build must fail across every step
        val bypassReq = prodService.requestOtp("+8801712345678", useDevMode = true)
        assertTrue(bypassReq is OtpRequestOutcome.ValidationError)
        assertEquals(0, backend.requestOtpCalls)

        val bypassVerify = prodService.verifyOtp("+8801712345678", PhoneOtpAuthService.DEV_TEST_OTP_CODE, useDevMode = true)
        assertTrue(bypassVerify is OtpVerifyOutcome.Error)
        assertEquals(0, backend.verifyOtpCalls)

        val bypassInvite = prodService.verifyInvitation(
            session = null,
            inviteCode = PhoneOtpAuthService.DEV_TEST_INVITE_CODE,
            phoneE164 = "+8801712345678",
            useDevMode = true
        )
        assertTrue(bypassInvite is InviteVerifyOutcome.Error)

        // Real production path with configured Supabase & SMS provider succeeds
        val smsReq = prodService.requestOtp("+8801712345678", useDevMode = false)
        assertTrue(smsReq is OtpRequestOutcome.ProductionSmsSent)
        assertEquals(1, backend.requestOtpCalls)

        val smsVerify = prodService.verifyOtp("+8801712345678", "654321", useDevMode = false)
        assertTrue(smsVerify is OtpVerifyOutcome.ProductionVerified)
        val session = (smsVerify as OtpVerifyOutcome.ProductionVerified).session
        assertEquals(1, backend.verifyOtpCalls)

        val inviteCheck = prodService.verifyInvitation(
            session = session,
            inviteCode = "SAM-PROD-9001",
            phoneE164 = "+8801712345678",
            useDevMode = false
        )
        assertTrue(inviteCheck is InviteVerifyOutcome.Approved)
        assertEquals(1, backend.verifyInviteCalls)
    }

    @Test
    fun productionSmsUnavailable_explainsFailureWithoutPretendingSmsWasSent() = runTest {
        // Case 1: Supabase credentials not configured
        val unconfiguredService = PhoneOtpAuthService(
            backend = FakePhoneOtpBackend(isConfigured = false),
            isDevelopmentBuild = false
        )
        val unconfiguredOutcome = unconfiguredService.requestOtp("+8801712345678", useDevMode = false)
        assertTrue(unconfiguredOutcome is OtpRequestOutcome.SmsUnavailable)
        val unconfiguredMsg = (unconfiguredOutcome as OtpRequestOutcome.SmsUnavailable).explanation
        assertTrue(unconfiguredMsg.contains("No SMS was sent"))
        assertFalse(unconfiguredOutcome.canOfferDevMode)

        // Case 2: Supabase configured, but no paid SMS provider active on Supabase Auth
        val noSmsProviderBackend = FakePhoneOtpBackend(
            isConfigured = true,
            requestResult = ApiResult.Failure("Error sending confirmation otp to provider: sms_send_failed", 422)
        )
        val devBuildService = PhoneOtpAuthService(backend = noSmsProviderBackend, isDevelopmentBuild = true)
        val providerFailureOutcome = devBuildService.requestOtp("+8801712345678", useDevMode = false)
        assertTrue(providerFailureOutcome is OtpRequestOutcome.SmsUnavailable)
        val providerMsg = (providerFailureOutcome as OtpRequestOutcome.SmsUnavailable).explanation
        assertTrue(providerMsg.contains("SMS provider", ignoreCase = true))
        assertTrue(providerMsg.contains("No SMS was sent"))
        assertTrue(providerFailureOutcome.canOfferDevMode)
    }
}
