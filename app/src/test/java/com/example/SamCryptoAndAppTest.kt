package com.example

import com.example.auth.EmailInviteOutcome
import com.example.auth.EmailOtpAuthService
import com.example.auth.EmailOtpBackend
import com.example.auth.EmailOtpRequestOutcome
import com.example.auth.EmailOtpVerifyOutcome
import com.example.auth.InviteServerDecision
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

    private class FakeEmailOtpBackend(
        override val isConfigured: Boolean = true,
        var requestResult: ApiResult<Unit> = ApiResult.Success(Unit),
        var verifyResult: ApiResult<SupabaseAuthSession> = ApiResult.Success(
            SupabaseAuthSession("jwt-access-1", "jwt-refresh-1", "user-prod-1", "member@samchat.org")
        ),
        var inviteResult: ApiResult<InviteServerDecision> = ApiResult.Success(
            InviteServerDecision(approved = true, method = "invitation")
        )
    ) : EmailOtpBackend {
        var lastRequestedEmail: String? = null
        var lastVerifiedEmail: String? = null
        var lastVerifiedOtp: String? = null
        var lastInviteToken: String? = null
        var lastInviteCode: String? = null
        var requestCalls = 0
        var verifyCalls = 0
        var inviteCalls = 0

        override suspend fun requestEmailOtp(email: String): ApiResult<Unit> {
            requestCalls++
            lastRequestedEmail = email
            return requestResult
        }

        override suspend fun verifyEmailOtp(email: String, otpCode: String): ApiResult<SupabaseAuthSession> {
            verifyCalls++
            lastVerifiedEmail = email
            lastVerifiedOtp = otpCode
            return verifyResult
        }

        override suspend fun verifyInviteOrAllowlist(
            accessToken: String,
            inviteCode: String?
        ): ApiResult<InviteServerDecision> {
            inviteCalls++
            lastInviteToken = accessToken
            lastInviteCode = inviteCode
            return inviteResult
        }
    }

    @Test
    fun ecdhAesGcm_roundTripEncryptAndDecrypt() {
        val alice = SamCryptoEngine.generateEcIdentityKeyPair()
        val bob = SamCryptoEngine.generateEcIdentityKeyPair()
        val bobPubB64 = SamCryptoEngine.encodePublicKey(bob.public)

        val secretMessage = "Private E2EE channel confirmed."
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
    fun emailOtpRequest_validatesEmailRespectsCooldownAndNormalizes() = runTest {
        val backend = FakeEmailOtpBackend(isConfigured = true)
        var now = 1_000_000L
        val service = EmailOtpAuthService(backend = backend, clockMs = { now })

        val badEmail = service.requestOtp("not-an-email", cooldownRemainingSeconds = 0)
        assertTrue(badEmail is EmailOtpRequestOutcome.ValidationError)
        assertEquals(0, backend.requestCalls)

        val cooldownBlocked = service.requestOtp("Member@SamChat.org", cooldownRemainingSeconds = 42)
        assertTrue(cooldownBlocked is EmailOtpRequestOutcome.ValidationError)
        assertEquals(0, backend.requestCalls)

        val sent = service.requestOtp("  Member@SamChat.org ", cooldownRemainingSeconds = 0)
        assertTrue(sent is EmailOtpRequestOutcome.Sent)
        assertEquals("member@samchat.org", (sent as EmailOtpRequestOutcome.Sent).email)
        assertEquals("member@samchat.org", backend.lastRequestedEmail)
        assertEquals(1, backend.requestCalls)

        val unconfigured = EmailOtpAuthService(backend = FakeEmailOtpBackend(isConfigured = false))
            .requestOtp("member@samchat.org")
        assertTrue(unconfigured is EmailOtpRequestOutcome.Unavailable)
    }

    @Test
    fun emailOtpVerify_handlesCorrectIncorrectAndExpiredCodes() = runTest {
        var now = 1_000_000L
        val backend = FakeEmailOtpBackend(isConfigured = true)
        val service = EmailOtpAuthService(
            backend = backend,
            clockMs = { now },
            otpExpiryWindowMs = 600_000L
        )

        // Malformed short code rejected before network call
        val shortCode = service.verifyOtp("member@samchat.org", "123", issuedAtEpochMs = now)
        assertTrue(shortCode is EmailOtpVerifyOutcome.InvalidCode)
        assertEquals(0, backend.verifyCalls)

        // Valid 6-digit OTP returns authenticated session with email
        val verified = service.verifyOtp("Member@SamChat.org", "492817", issuedAtEpochMs = now)
        assertTrue(verified is EmailOtpVerifyOutcome.Verified)
        val session = (verified as EmailOtpVerifyOutcome.Verified).session
        assertEquals("member@samchat.org", session.email)
        assertEquals("492817", backend.lastVerifiedOtp)

        // Server rejects wrong OTP
        backend.verifyResult = ApiResult.Failure("Token has expired or is invalid", 403)
        backend.verifyResult = ApiResult.Failure("Invalid otp token", 400)
        val wrongOtp = service.verifyOtp("member@samchat.org", "111111", issuedAtEpochMs = now)
        assertTrue(wrongOtp is EmailOtpVerifyOutcome.InvalidCode)

        // Server rejects expired OTP
        backend.verifyResult = ApiResult.Failure("otp_expired: Token has expired", 403)
        val serverExpired = service.verifyOtp("member@samchat.org", "492817", issuedAtEpochMs = now)
        assertTrue(serverExpired is EmailOtpVerifyOutcome.Expired)

        // Local expiry window also rejects stale OTP before calling backend
        val callsBeforeLocalExpiry = backend.verifyCalls
        now += 600_001L
        val locallyExpired = service.verifyOtp("member@samchat.org", "492817", issuedAtEpochMs = 1_000_000L)
        assertTrue(locallyExpired is EmailOtpVerifyOutcome.Expired)
        assertEquals(callsBeforeLocalExpiry, backend.verifyCalls)
    }

    @Test
    fun invitationVerification_enforcesServerAuthorizationReuseAndTargetEmail() = runTest {
        val backend = FakeEmailOtpBackend(isConfigured = true)
        val service = EmailOtpAuthService(backend = backend)

        // Unauthenticated caller cannot verify invitation
        val noSession = service.verifyInvitation(session = null, inviteCode = "SAM-1234-5678")
        assertTrue(noSession is EmailInviteOutcome.Error)
        assertEquals(0, backend.inviteCalls)

        val session = SupabaseAuthSession("jwt-user-1", "refresh-1", "uid-1", "member@samchat.org")

        // Approved invitation passes accessToken & inviteCode only (no client email)
        backend.inviteResult = ApiResult.Success(InviteServerDecision(approved = true, method = "invitation"))
        val approved = service.verifyInvitation(session, "SAM-ABCD-EF12")
        assertTrue(approved is EmailInviteOutcome.Approved)
        assertEquals("jwt-user-1", backend.lastInviteToken)
        assertEquals("SAM-ABCD-EF12", backend.lastInviteCode)

        // Invalid invitation denied
        backend.inviteResult = ApiResult.Success(InviteServerDecision(approved = false, reason = "invalid_or_expired_invite"))
        val invalid = service.verifyInvitation(session, "SAM-FAKE-0000")
        assertTrue(invalid is EmailInviteOutcome.Denied)
        assertEquals("invalid_or_expired_invite", (invalid as EmailInviteOutcome.Denied).reasonCode)

        // Reused invitation denied
        backend.inviteResult = ApiResult.Success(InviteServerDecision(approved = false, reason = "invitation_already_used"))
        val reused = service.verifyInvitation(session, "SAM-ABCD-EF12")
        assertTrue(reused is EmailInviteOutcome.Denied)
        assertEquals("invitation_already_used", (reused as EmailInviteOutcome.Denied).reasonCode)

        // Target email mismatch denied
        backend.inviteResult = ApiResult.Success(InviteServerDecision(approved = false, reason = "invitation_email_mismatch"))
        val mismatch = service.verifyInvitation(session, "SAM-OTHR-9999")
        assertTrue(mismatch is EmailInviteOutcome.Denied)
        assertEquals("invitation_email_mismatch", (mismatch as EmailInviteOutcome.Denied).reasonCode)

        // Suspended / unauthorized user denied
        backend.inviteResult = ApiResult.Success(InviteServerDecision(approved = false, reason = "account_not_eligible"))
        val blocked = service.verifyInvitation(session, "")
        assertTrue(blocked is EmailInviteOutcome.Denied)
        assertEquals("account_not_eligible", (blocked as EmailInviteOutcome.Denied).reasonCode)
    }
}
