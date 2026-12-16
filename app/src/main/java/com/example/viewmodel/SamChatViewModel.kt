package com.example.viewmodel

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.auth.EmailInviteOutcome
import com.example.auth.EmailOtpAuthService
import com.example.auth.EmailOtpRequestOutcome
import com.example.auth.EmailOtpVerifyOutcome
import com.example.calling.CallSignal
import com.example.calling.CallSignalingTransport
import com.example.calling.StunOnlyIceServerProvider
import com.example.calling.SupabaseRealtimeSignaling
import com.example.calling.WebRtcCallEngine
import com.example.calling.WebRtcConnectionEvent
import com.example.crypto.SamCryptoEngine
import com.example.data.ApiResult
import com.example.data.AppPreferencesRepository
import com.example.data.SupabaseAuthSession
import com.example.data.SupabaseClient
import com.example.data.SupabaseConfig
import com.example.model.ActiveCallState
import com.example.model.AppLockConfig
import com.example.model.AppLockMode
import com.example.model.ApprovalStatus
import com.example.model.ApprovedEmailRecord
import com.example.model.AttachmentMeta
import com.example.model.AuthStep
import com.example.model.CallRecord
import com.example.model.CallStatus
import com.example.model.CallType
import com.example.model.IncomingCallOffer
import com.example.model.ChatMessage
import com.example.model.ConversationSummary
import com.example.model.ConversationType
import com.example.model.CryptoIdentity
import com.example.model.DeviceSession
import com.example.model.FriendContact
import com.example.model.FriendRequestItem
import com.example.model.InfrastructureStatus
import com.example.model.InvitationRecord
import com.example.model.ManagedAccountRecord
import com.example.model.MessageType
import com.example.model.ReceiptStatus
import com.example.model.SecurityEventRecord
import com.example.model.UserProfile
import com.example.model.UserRole
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.security.PrivateKey
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

enum class ChatFilter { ALL, UNREAD, ARCHIVED }

data class SamUiState(
    val isInitializing: Boolean = true,
    val startupError: String? = null,
    val isAuthenticated: Boolean = false,
    val isAppLocked: Boolean = false,
    val authStep: AuthStep = AuthStep.WELCOME,
    val emailInput: String = "",
    val otpInput: String = "",
    val otpCooldownSeconds: Int = 0,
    val otpIssuedAtEpochMs: Long? = null,
    val inviteCodeInput: String = "",
    val usernameInput: String = "",
    val displayNameInput: String = "",
    val avatarUriInput: String? = null,
    val emailAuthUnavailableReason: String? = null,
    val authLoading: Boolean = false,
    val authError: String? = null,
    val lockError: String? = null,
    val isDarkTheme: Boolean = true,
    val appLockConfig: AppLockConfig = AppLockConfig(),
    val currentUser: UserProfile? = null,
    val cryptoIdentity: CryptoIdentity? = null,
    val infrastructure: InfrastructureStatus = InfrastructureStatus(
        supabaseConfigured = SupabaseConfig.isSupabaseConfigured,
        stunServerUrl = SupabaseConfig.GOOGLE_STUN_URL,
        keystoreBacked = SamCryptoEngine.isAndroidKeystoreAvailable(),
        isDevTestMode = false,
        isDevelopmentBuild = SupabaseConfig.isDevelopmentBuild
    ),
    val chatSearchQuery: String = "",
    val chatFilter: ChatFilter = ChatFilter.ALL,
    val conversations: List<ConversationSummary> = emptyList(),
    val messagesByConversation: Map<String, List<ChatMessage>> = emptyMap(),
    val contacts: List<FriendContact> = emptyList(),
    val friendRequests: List<FriendRequestItem> = emptyList(),
    val contactSearchQuery: String = "",
    val searchedUserResult: FriendContact? = null,
    val callHistory: List<CallRecord> = emptyList(),
    val activeCall: ActiveCallState? = null,
    val incomingCall: IncomingCallOffer? = null,
    val devices: List<DeviceSession> = emptyList(),
    val invitations: List<InvitationRecord> = emptyList(),
    val approvedEmails: List<ApprovedEmailRecord> = emptyList(),
    val managedAccounts: List<ManagedAccountRecord> = emptyList(),
    val securityEvents: List<SecurityEventRecord> = emptyList(),
    val toastMessage: String? = null
)

class SamChatViewModel(application: Application) : AndroidViewModel(application) {

    private val prefsRepo = AppPreferencesRepository(application.applicationContext)
    private val supabaseClient = SupabaseClient()
    private val emailOtpAuthService = EmailOtpAuthService(supabaseClient)
    private val iceServerProvider = StunOnlyIceServerProvider()
    private val signaling: CallSignalingTransport = SupabaseRealtimeSignaling()
    val webRtcEngine = WebRtcCallEngine(application.applicationContext, iceServerProvider)

    private val _uiState = MutableStateFlow(SamUiState())
    val uiState: StateFlow<SamUiState> = _uiState.asStateFlow()

    private var privateIdentityKey: PrivateKey? = null
    private var activeSession: SupabaseAuthSession? = null
    private var otpTimerJob: Job? = null
    private var callTimerJob: Job? = null
    private var callTimeoutJob: Job? = null

    init {
        initializeApp()
        observeWebRtcAndSignaling()
    }

    fun initializeApp() {
        _uiState.update { it.copy(isInitializing = true, startupError = null) }
        viewModelScope.launch {
            runCatching {
                prefsRepo.isDarkThemeFlow.collect { dark ->
                    _uiState.update { it.copy(isDarkTheme = dark, isInitializing = false) }
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isInitializing = false,
                        startupError = err.localizedMessage ?: "Failed loading application preferences."
                    )
                }
            }
        }
        viewModelScope.launch {
            runCatching {
                prefsRepo.appLockConfigFlow.collect { lockCfg ->
                    _uiState.update { state ->
                        val shouldLock = state.isAuthenticated &&
                            lockCfg.mode != AppLockMode.NONE &&
                            state.appLockConfig.mode == AppLockMode.NONE
                        state.copy(
                            appLockConfig = lockCfg,
                            isInitializing = false,
                            isAppLocked = if (lockCfg.mode == AppLockMode.NONE) false else state.isAppLocked || shouldLock
                        )
                    }
                }
            }.onFailure {
                // Non-fatal fallback: keep default lock config and let Welcome screen render
                _uiState.update { it.copy(isInitializing = false) }
            }
        }
        viewModelScope.launch {
            delay(600)
            _uiState.update { it.copy(isInitializing = false) }
        }
    }

    fun resetLocalStorageAndRetry() {
        viewModelScope.launch {
            runCatching { prefsRepo.wipeLocalKeysAndSession() }
            initializeApp()
        }
    }

    private fun observeWebRtcAndSignaling() {
        viewModelScope.launch {
            webRtcEngine.connectionEvent.collect { event ->
                val cur = _uiState.value.activeCall ?: return@collect
                when (event) {
                    WebRtcConnectionEvent.CreatingOffer -> {
                        _uiState.update {
                            it.copy(activeCall = cur.copy(status = CallStatus.RINGING, statusDetail = "Creating SDP offer..."))
                        }
                    }
                    WebRtcConnectionEvent.WaitingForPeer -> {
                        _uiState.update {
                            it.copy(activeCall = cur.copy(status = CallStatus.RINGING, statusDetail = "Ringing peer via Supabase Realtime..."))
                        }
                    }
                    WebRtcConnectionEvent.ConnectingIce -> {
                        _uiState.update {
                            it.copy(activeCall = cur.copy(status = CallStatus.CONNECTING, statusDetail = "Negotiating direct P2P ICE via ${iceServerProvider.primaryLabel}..."))
                        }
                    }
                    WebRtcConnectionEvent.Connected -> {
                        callTimeoutJob?.cancel()
                        _uiState.update {
                            it.copy(
                                activeCall = cur.copy(
                                    status = CallStatus.ACTIVE,
                                    statusDetail = "Direct P2P Connected (STUN)",
                                    failureReason = null
                                )
                            )
                        }
                        startActiveCallDurationTimer(cur.callId)
                        activeSession?.let { sess ->
                            viewModelScope.launch {
                                supabaseClient.updateCallRecord(sess.accessToken, cur.callId, "active")
                            }
                        }
                    }
                    is WebRtcConnectionEvent.Failed -> {
                        callTimeoutJob?.cancel()
                        callTimerJob?.cancel()
                        _uiState.update {
                            it.copy(
                                activeCall = cur.copy(
                                    status = CallStatus.FAILED,
                                    statusDetail = "Direct P2P connection failed",
                                    failureReason = event.reason
                                )
                            )
                        }
                    }
                    WebRtcConnectionEvent.Idle -> Unit
                }
            }
        }

        viewModelScope.launch {
            signaling.incomingSignals.collect { signal ->
                when (signal) {
                    is CallSignal.Offer -> {
                        if (_uiState.value.activeCall == null) {
                            _uiState.update {
                                it.copy(
                                    incomingCall = IncomingCallOffer(
                                        callId = signal.callId,
                                        callerId = signal.callerId,
                                        callerName = signal.callerName,
                                        callType = if (signal.callType.equals("VIDEO", true)) CallType.VIDEO else CallType.VOICE,
                                        sdpOffer = signal.sdp
                                    )
                                )
                            }
                        }
                    }
                    is CallSignal.Answer -> {
                        val cur = _uiState.value.activeCall
                        if (cur != null && cur.callId == signal.callId) {
                            webRtcEngine.applyRemoteAnswer(signal.sdp) { err ->
                                markActiveCallFailed(err)
                            }
                        }
                    }
                    is CallSignal.IceCandidate -> {
                        val cur = _uiState.value.activeCall
                        if (cur != null && cur.callId == signal.callId) {
                            webRtcEngine.addRemoteIceCandidate(signal.sdpMid, signal.sdpMLineIndex, signal.candidate)
                        }
                    }
                    is CallSignal.Hangup -> {
                        val cur = _uiState.value.activeCall
                        if (cur != null && cur.callId == signal.callId) {
                            callTimeoutJob?.cancel()
                            callTimerJob?.cancel()
                            webRtcEngine.close()
                            _uiState.update {
                                it.copy(
                                    activeCall = null,
                                    toastMessage = signal.reason
                                )
                            }
                        }
                        if (_uiState.value.incomingCall?.callId == signal.callId) {
                            _uiState.update { it.copy(incomingCall = null) }
                        }
                    }
                    is CallSignal.Reject -> {
                        val cur = _uiState.value.activeCall
                        if (cur != null && cur.callId == signal.callId) {
                            callTimeoutJob?.cancel()
                            callTimerJob?.cancel()
                            webRtcEngine.close()
                            _uiState.update {
                                it.copy(
                                    activeCall = cur.copy(
                                        status = CallStatus.REJECTED,
                                        statusDetail = "Call declined by peer",
                                        failureReason = "${cur.peerName} declined the call."
                                    )
                                )
                            }
                        }
                    }
                }
            }
        }

        viewModelScope.launch {
            signaling.signalingErrors.collect { err ->
                val cur = _uiState.value.activeCall
                if (cur != null && cur.status != CallStatus.ACTIVE) {
                    markActiveCallFailed(err)
                }
            }
        }
    }

    fun clearToast() {
        _uiState.update { it.copy(toastMessage = null) }
    }

    fun clearAuthError() {
        _uiState.update { it.copy(authError = null) }
    }

    fun setAuthStep(step: AuthStep) {
        _uiState.update { it.copy(authStep = step, authError = null, emailAuthUnavailableReason = null) }
    }

    fun updateEmailInput(value: String) {
        _uiState.update {
            it.copy(
                emailInput = value.trim().take(254),
                authError = null,
                emailAuthUnavailableReason = null
            )
        }
    }

    fun updateOtpInput(value: String) {
        _uiState.update { it.copy(otpInput = value.filter { ch -> ch.isDigit() }.take(6), authError = null) }
    }

    fun updateInviteCodeInput(value: String) {
        _uiState.update { it.copy(inviteCodeInput = value.uppercase().take(24), authError = null) }
    }

    fun updateUsernameInput(value: String) {
        val sanitized = value.lowercase().filter { it.isLetterOrDigit() || it == '_' }.take(32)
        _uiState.update { it.copy(usernameInput = sanitized, authError = null) }
    }

    fun updateDisplayNameInput(value: String) {
        _uiState.update { it.copy(displayNameInput = value.take(64), authError = null) }
    }

    fun updateAvatarUri(uri: String?) {
        _uiState.update { it.copy(avatarUriInput = uri) }
    }

    fun requestOtp() {
        val state = _uiState.value
        viewModelScope.launch {
            _uiState.update { it.copy(authLoading = true, authError = null, emailAuthUnavailableReason = null) }
            when (
                val outcome = emailOtpAuthService.requestOtp(
                    rawEmail = state.emailInput,
                    cooldownRemainingSeconds = state.otpCooldownSeconds
                )
            ) {
                is EmailOtpRequestOutcome.Sent -> {
                    startOtpCooldown()
                    _uiState.update {
                        it.copy(
                            authLoading = false,
                            emailInput = outcome.email,
                            otpIssuedAtEpochMs = outcome.issuedAtEpochMs,
                            otpInput = "",
                            authStep = AuthStep.OTP_VERIFY,
                            emailAuthUnavailableReason = null,
                            toastMessage = "Verification code sent to ${outcome.email}."
                        )
                    }
                }
                is EmailOtpRequestOutcome.Unavailable -> {
                    _uiState.update {
                        it.copy(
                            authLoading = false,
                            emailAuthUnavailableReason = outcome.explanation,
                            authError = null
                        )
                    }
                }
                is EmailOtpRequestOutcome.ValidationError -> {
                    _uiState.update {
                        it.copy(authLoading = false, authError = outcome.message)
                    }
                }
            }
        }
    }

    fun verifyOtp() {
        val state = _uiState.value
        viewModelScope.launch {
            _uiState.update { it.copy(authLoading = true, authError = null) }
            when (
                val outcome = emailOtpAuthService.verifyOtp(
                    rawEmail = state.emailInput,
                    otpCode = state.otpInput,
                    issuedAtEpochMs = state.otpIssuedAtEpochMs
                )
            ) {
                is EmailOtpVerifyOutcome.Verified -> {
                    activeSession = outcome.session
                    _uiState.update {
                        it.copy(
                            authLoading = false,
                            emailInput = outcome.session.email,
                            authStep = AuthStep.INVITE_OR_APPROVAL
                        )
                    }
                }
                is EmailOtpVerifyOutcome.InvalidCode -> {
                    _uiState.update { it.copy(authLoading = false, authError = outcome.message) }
                }
                is EmailOtpVerifyOutcome.Expired -> {
                    _uiState.update { it.copy(authLoading = false, authError = outcome.message) }
                }
                is EmailOtpVerifyOutcome.Error -> {
                    _uiState.update { it.copy(authLoading = false, authError = outcome.message) }
                }
            }
        }
    }

    fun verifyInvitation() {
        val state = _uiState.value
        viewModelScope.launch {
            _uiState.update { it.copy(authLoading = true, authError = null) }
            when (val outcome = emailOtpAuthService.verifyInvitation(activeSession, state.inviteCodeInput)) {
                is EmailInviteOutcome.Approved -> {
                    _uiState.update {
                        it.copy(
                            authLoading = false,
                            authStep = AuthStep.PROFILE_SETUP,
                            toastMessage = "Membership verified (${outcome.method})."
                        )
                    }
                }
                is EmailInviteOutcome.Denied -> {
                    _uiState.update { it.copy(authLoading = false, authError = outcome.message) }
                }
                is EmailInviteOutcome.Error -> {
                    _uiState.update { it.copy(authLoading = false, authError = outcome.message) }
                }
            }
        }
    }

    fun completeProfileAndGenerateKeys() {
        val state = _uiState.value
        val username = state.usernameInput.trim()
        val displayName = state.displayNameInput.trim()
        if (!Regex("^[a-z0-9_]{3,32}$").matches(username)) {
            _uiState.update {
                it.copy(authError = "Username must be 3–32 lowercase letters, numbers, or underscores.")
            }
            return
        }
        if (displayName.isBlank()) {
            _uiState.update { it.copy(authError = "Display name is required.") }
            return
        }
        val session = activeSession
        if (session == null || !SupabaseConfig.isSupabaseConfigured) {
            _uiState.update {
                it.copy(authError = "Authenticated Supabase session is required to complete registration.")
            }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(authLoading = true, authStep = AuthStep.KEY_GENERATION, authError = null) }
            val (identity, privKey) = prefsRepo.getOrCreateDeviceCryptoIdentity()
            privateIdentityKey = privKey

            val uploadRes = supabaseClient.upsertProfileAndIdentityKey(
                accessToken = session.accessToken,
                userId = session.userId,
                username = username,
                displayName = displayName,
                email = session.email,
                publicKeyB64 = identity.publicKeyB64,
                fingerprint = identity.fingerprint,
                deviceName = "${Build.MANUFACTURER} ${Build.MODEL}"
            )
            if (uploadRes is ApiResult.Failure) {
                _uiState.update {
                    it.copy(
                        authLoading = false,
                        authStep = AuthStep.PROFILE_SETUP,
                        authError = uploadRes.message
                    )
                }
                return@launch
            }
            val serverProfile = (uploadRes as ApiResult.Success).data
            val profile = UserProfile(
                id = session.userId,
                username = username,
                displayName = displayName,
                email = session.email,
                avatarUri = state.avatarUriInput,
                approvalStatus = ApprovalStatus.APPROVED,
                role = if (serverProfile.role == "admin") UserRole.ADMIN else UserRole.MEMBER
            )
            seedInitialSandboxOrEmptyWorkspace(profile, identity, isDevMode = false)
        }
    }

    /**
     * Development-build-only local sandbox for evaluating UI, Android Keystore E2EE,
     * App Lock, and Admin tools offline. Strictly compiled out / disabled in release builds.
     */
    fun enterDevTestMode(asAdmin: Boolean = true) {
        if (!SupabaseConfig.isDevelopmentBuild) {
            _uiState.update {
                it.copy(authError = "Development sandbox mode is disabled in production builds.")
            }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(authLoading = true, authError = null) }
            val (identity, privKey) = prefsRepo.getOrCreateDeviceCryptoIdentity()
            privateIdentityKey = privKey
            val profile = UserProfile(
                id = "dev-local-self",
                username = if (asAdmin) "sam_founder" else "trusted_member",
                displayName = if (asAdmin) "S.A.M Admin (Dev)" else "Trusted Member (Dev)",
                email = if (asAdmin) "admin@samchat.local" else "member@samchat.local",
                bio = "Dev Test Mode • Local ECDH-P256 Keystore",
                approvalStatus = ApprovalStatus.APPROVED,
                role = if (asAdmin) UserRole.ADMIN else UserRole.MEMBER
            )
            seedInitialSandboxOrEmptyWorkspace(profile, identity, isDevMode = true)
        }
    }

    private suspend fun seedInitialSandboxOrEmptyWorkspace(
        profile: UserProfile,
        identity: CryptoIdentity,
        isDevMode: Boolean
    ) {
        val lockCfg = _uiState.value.appLockConfig
        if (!isDevMode) {
            activeSession?.let { sess ->
                signaling.connectInbox(profile.id, sess.accessToken)
            }
            _uiState.update {
                it.copy(
                    isAuthenticated = true,
                    isAppLocked = lockCfg.mode != AppLockMode.NONE,
                    authLoading = false,
                    currentUser = profile,
                    cryptoIdentity = identity,
                    infrastructure = it.infrastructure.copy(
                        keystoreBacked = identity.keystoreBacked,
                        isDevTestMode = false
                    ),
                    devices = listOf(
                        DeviceSession(
                            id = identity.deviceId,
                            deviceName = "${Build.MANUFACTURER} ${Build.MODEL}",
                            platform = "Android ${Build.VERSION.RELEASE}",
                            keystoreBacked = identity.keystoreBacked,
                            lastActiveLabel = "Active now",
                            isCurrent = true
                        )
                    )
                )
            }
            return
        }

        // Dev Test Mode: generate real peer EC P-256 keys so E2EE encryption/decryption runs live on real crypto!
        val peer1Pair = SamCryptoEngine.generateEcIdentityKeyPair()
        val peer1Pub = SamCryptoEngine.encodePublicKey(peer1Pair.public)
        val peer2Pair = SamCryptoEngine.generateEcIdentityKeyPair()
        val peer2Pub = SamCryptoEngine.encodePublicKey(peer2Pair.public)

        val selfPub = identity.publicKeyB64
        val selfPriv = privateIdentityKey!!
        val sampleEnv1 = SamCryptoEngine.encryptMessage(
            "Welcome to S.A.M CHAT. All messages in this thread use ECDH-P256 + AES-256-GCM.",
            selfPub
        )
        val decrypted1 = SamCryptoEngine.decryptMessage(sampleEnv1, selfPriv)

        val conv1Id = "conv-dev-1"
        val conv2Id = "conv-dev-2"
        val group1Id = "conv-dev-group-1"

        val conversations = listOf(
            ConversationSummary(
                id = conv1Id,
                title = "Arif Rahman",
                subtitle = "@arif_dhaka • Dhaka, BD",
                type = ConversationType.DIRECT,
                peerUserId = "peer-arif",
                peerPublicKeyB64 = peer1Pub,
                peerFingerprint = SamCryptoEngine.computeFingerprint(peer1Pub),
                lastMessagePreview = decrypted1,
                lastTimestamp = "09:42",
                unreadCount = 1,
                isPinned = true,
                isOnline = true
            ),
            ConversationSummary(
                id = conv2Id,
                title = "Nadia Karim",
                subtitle = "@nadia_k • Security Lead",
                type = ConversationType.DIRECT,
                peerUserId = "peer-nadia",
                peerPublicKeyB64 = peer2Pub,
                peerFingerprint = SamCryptoEngine.computeFingerprint(peer2Pub),
                lastMessagePreview = "Safety number verified on Android Keystore.",
                lastTimestamp = "Yesterday",
                unreadCount = 0,
                isOnline = false
            ),
            ConversationSummary(
                id = group1Id,
                title = "Core Security Circle",
                subtitle = "4 verified members",
                type = ConversationType.GROUP,
                peerPublicKeyB64 = selfPub,
                peerFingerprint = identity.fingerprint,
                lastMessagePreview = "Key rotation policy updated for Q4.",
                lastTimestamp = "Mon",
                unreadCount = 2,
                isPinned = false,
                memberNames = listOf(profile.displayName, "Arif Rahman", "Nadia Karim", "Tariq Hasan"),
                adminNames = listOf(profile.displayName, "Nadia Karim")
            )
        )

        val messages = mapOf(
            conv1Id to listOf(
                ChatMessage(
                    id = "m1",
                    conversationId = conv1Id,
                    senderId = "peer-arif",
                    senderName = "Arif Rahman",
                    content = decrypted1,
                    encryptedEnvelope = sampleEnv1,
                    timestampLabel = "09:42",
                    isMine = false,
                    receiptStatus = ReceiptStatus.READ,
                    reactions = mapOf("🔒" to 1)
                )
            ),
            conv2Id to listOf(
                ChatMessage(
                    id = "m2",
                    conversationId = conv2Id,
                    senderId = "peer-nadia",
                    senderName = "Nadia Karim",
                    content = "Safety number verified on Android Keystore.",
                    timestampLabel = "Yesterday",
                    isMine = false,
                    receiptStatus = ReceiptStatus.READ
                )
            ),
            group1Id to listOf(
                ChatMessage(
                    id = "m3",
                    conversationId = group1Id,
                    senderId = "peer-nadia",
                    senderName = "Nadia Karim",
                    content = "Key rotation policy updated for Q4.",
                    timestampLabel = "Mon",
                    isMine = false,
                    receiptStatus = ReceiptStatus.DELIVERED
                )
            )
        )

        val contacts = listOf(
            FriendContact(
                id = "peer-arif",
                username = "arif_dhaka",
                displayName = "Arif Rahman",
                statusNote = "Dhaka • +880 verified",
                isOnline = true,
                publicKeyB64 = peer1Pub,
                keyFingerprint = SamCryptoEngine.computeFingerprint(peer1Pub)
            ),
            FriendContact(
                id = "peer-nadia",
                username = "nadia_k",
                displayName = "Nadia Karim",
                statusNote = "Security & Infrastructure",
                isOnline = false,
                publicKeyB64 = peer2Pub,
                keyFingerprint = SamCryptoEngine.computeFingerprint(peer2Pub)
            ),
            FriendContact(
                id = "peer-tariq",
                username = "tariq_ops",
                displayName = "Tariq Hasan",
                statusNote = "Field Ops • Keystore Active",
                isOnline = true,
                publicKeyB64 = selfPub,
                keyFingerprint = identity.fingerprint
            )
        )

        val requests = listOf(
            FriendRequestItem(
                id = "req-1",
                fromUserId = "peer-farhan",
                username = "farhan_bd",
                displayName = "Farhan Siddiqui",
                sentAtLabel = "12m ago",
                incoming = true
            )
        )

        val calls = listOf(
            CallRecord(
                id = "call-1",
                peerId = "peer-arif",
                peerName = "Arif Rahman",
                callType = CallType.VIDEO,
                status = CallStatus.ENDED,
                isOutgoing = true,
                timestampLabel = "Today, 08:15",
                durationLabel = "06:42"
            ),
            CallRecord(
                id = "call-2",
                peerId = "peer-nadia",
                peerName = "Nadia Karim",
                callType = CallType.VOICE,
                status = CallStatus.MISSED,
                isOutgoing = false,
                timestampLabel = "Yesterday",
                durationLabel = "Missed"
            )
        )

        val devices = listOf(
            DeviceSession(
                id = identity.deviceId,
                deviceName = "${Build.MANUFACTURER} ${Build.MODEL}",
                platform = "Android ${Build.VERSION.RELEASE}",
                keystoreBacked = identity.keystoreBacked,
                lastActiveLabel = "Current session",
                isCurrent = true
            ),
            DeviceSession(
                id = "dev-desktop-future",
                deviceName = "Windows Workstation (Paired)",
                platform = "Windows 11",
                keystoreBacked = false,
                lastActiveLabel = "2 hours ago",
                isCurrent = false
            )
        )

        val invites = listOf(
            InvitationRecord(
                id = "inv-1",
                codePreview = "SAM-880X-9K2M",
                codeHashShort = SamCryptoEngine.sha256Hex("SAM-880X-9K2M").take(12),
                targetEmail = "arif@samchat.org",
                expiresLabel = "Expires in 48h",
                status = "active"
            )
        )

        val approved = listOf(
            ApprovedEmailRecord("ap-1", "ops-lead@samchat.org", "Operations Lead", true),
            ApprovedEmailRecord("ap-2", "eng@samchat.org", "Engineering Circle", true)
        )

        val accounts = listOf(
            ManagedAccountRecord("acc-1", "arif_dhaka", "Arif Rahman", "a***@samchat.org", ApprovalStatus.APPROVED, UserRole.MEMBER),
            ManagedAccountRecord("acc-2", "zara_new", "Zara Hossain", "z***@samchat.org", ApprovalStatus.PENDING, UserRole.MEMBER)
        )

        val events = listOf(
            SecurityEventRecord("ev-1", "KEY_GENERATED", "ECDH-P256 identity bound to device", "Just now"),
            SecurityEventRecord("ev-2", "INVITE_ISSUED", "Hashed invite SAM-880X-9K2M created", "1h ago")
        )

        _uiState.update {
            it.copy(
                isAuthenticated = true,
                isAppLocked = lockCfg.mode != AppLockMode.NONE,
                authLoading = false,
                currentUser = profile,
                cryptoIdentity = identity,
                infrastructure = it.infrastructure.copy(
                    keystoreBacked = identity.keystoreBacked,
                    isDevTestMode = true
                ),
                conversations = conversations,
                messagesByConversation = messages,
                contacts = contacts,
                friendRequests = requests,
                callHistory = calls,
                devices = devices,
                invitations = invites,
                approvedEmails = approved,
                managedAccounts = accounts,
                securityEvents = events
            )
        }
    }

    private fun startOtpCooldown() {
        otpTimerJob?.cancel()
        otpTimerJob = viewModelScope.launch {
            for (sec in 60 downTo 0) {
                _uiState.update { it.copy(otpCooldownSeconds = sec) }
                if (sec > 0) delay(1000)
            }
        }
    }

    // --- App Lock & Security ---

    fun unlockWithPasscode(candidate: String) {
        viewModelScope.launch {
            val valid = prefsRepo.verifyAppLockPasscode(candidate)
            if (valid) {
                _uiState.update { it.copy(isAppLocked = false, lockError = null) }
            } else {
                _uiState.update { it.copy(lockError = "Incorrect PIN or password.") }
            }
        }
    }

    fun unlockViaBiometricSuccess() {
        _uiState.update { it.copy(isAppLocked = false, lockError = null) }
    }

    fun lockAppNow() {
        if (_uiState.value.appLockConfig.mode != AppLockMode.NONE) {
            _uiState.update { it.copy(isAppLocked = true, lockError = null) }
        }
    }

    fun configureAppLock(mode: AppLockMode, rawPasscode: String?) {
        viewModelScope.launch {
            prefsRepo.saveAppLockPasscode(mode, rawPasscode)
            _uiState.update {
                it.copy(
                    toastMessage = if (mode == AppLockMode.NONE) {
                        "App Lock disabled"
                    } else {
                        "App Lock enabled (PBKDF2 salted hash)"
                    }
                )
            }
        }
    }

    fun updateSecuritySettings(
        biometricEnabled: Boolean? = null,
        autoLockSeconds: Int? = null,
        hideNotificationPreview: Boolean? = null,
        screenPrivacyEnabled: Boolean? = null
    ) {
        viewModelScope.launch {
            prefsRepo.updateSecurityToggles(
                biometricEnabled = biometricEnabled,
                autoLockSeconds = autoLockSeconds,
                hideNotificationPreview = hideNotificationPreview,
                screenPrivacyEnabled = screenPrivacyEnabled
            )
        }
    }

    fun setDarkTheme(enabled: Boolean) {
        viewModelScope.launch {
            prefsRepo.setDarkTheme(enabled)
        }
    }

    // --- Chats & Messaging (Real E2EE Envelope Encryption) ---

    fun updateChatSearch(query: String) {
        _uiState.update { it.copy(chatSearchQuery = query) }
    }

    fun setChatFilter(filter: ChatFilter) {
        _uiState.update { it.copy(chatFilter = filter) }
    }

    fun togglePinConversation(conversationId: String) {
        _uiState.update { state ->
            state.copy(conversations = state.conversations.map {
                if (it.id == conversationId) it.copy(isPinned = !it.isPinned) else it
            })
        }
    }

    fun toggleMuteConversation(conversationId: String) {
        _uiState.update { state ->
            state.copy(conversations = state.conversations.map {
                if (it.id == conversationId) it.copy(isMuted = !it.isMuted) else it
            })
        }
    }

    fun toggleArchiveConversation(conversationId: String) {
        _uiState.update { state ->
            state.copy(conversations = state.conversations.map {
                if (it.id == conversationId) it.copy(isArchived = !it.isArchived) else it
            })
        }
    }

    fun clearConversationMessages(conversationId: String) {
        _uiState.update { state ->
            val updatedMsgs = state.messagesByConversation.toMutableMap().apply {
                put(conversationId, emptyList())
            }
            val updatedConvs = state.conversations.map {
                if (it.id == conversationId) it.copy(lastMessagePreview = "Conversation cleared", unreadCount = 0) else it
            }
            state.copy(messagesByConversation = updatedMsgs, conversations = updatedConvs, toastMessage = "Conversation cleared locally")
        }
    }

    fun markConversationRead(conversationId: String) {
        _uiState.update { state ->
            state.copy(conversations = state.conversations.map {
                if (it.id == conversationId) it.copy(unreadCount = 0) else it
            })
        }
    }

    fun sendEncryptedMessage(
        conversationId: String,
        plaintext: String,
        type: MessageType = MessageType.TEXT,
        replyTo: ChatMessage? = null,
        attachment: AttachmentMeta? = null
    ) {
        val cleanText = plaintext.trim()
        if (cleanText.isEmpty() && attachment == null) return
        val state = _uiState.value
        val user = state.currentUser ?: return
        val conv = state.conversations.find { it.id == conversationId } ?: return
        if (conv.isBlocked) {
            _uiState.update { it.copy(toastMessage = "Unblock user before sending messages.") }
            return
        }

        val targetPubKey = conv.peerPublicKeyB64 ?: state.cryptoIdentity?.publicKeyB64 ?: return
        val payloadToEncrypt = if (cleanText.isNotEmpty()) cleanText else "[Attachment: ${attachment?.fileName}]"
        val envelope = SamCryptoEngine.encryptMessage(payloadToEncrypt, targetPubKey)
        val nowLabel = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())

        val newMsg = ChatMessage(
            conversationId = conversationId,
            senderId = user.id,
            senderName = user.displayName,
            type = type,
            content = payloadToEncrypt,
            encryptedEnvelope = envelope,
            timestampLabel = nowLabel,
            isMine = true,
            receiptStatus = if (activeSession != null) ReceiptStatus.SENT else ReceiptStatus.DELIVERED,
            replyToMessageId = replyTo?.id,
            replyToPreview = replyTo?.content?.take(64),
            attachment = attachment
        )

        _uiState.update { cur ->
            val list = cur.messagesByConversation[conversationId].orEmpty() + newMsg
            val updatedMap = cur.messagesByConversation.toMutableMap().apply { put(conversationId, list) }
            val updatedConvs = cur.conversations.map {
                if (it.id == conversationId) {
                    it.copy(
                        lastMessagePreview = if (type == MessageType.VOICE) "Voice message (${attachment?.durationSeconds ?: 0}s)" else payloadToEncrypt,
                        lastTimestamp = nowLabel
                    )
                } else it
            }
            cur.copy(messagesByConversation = updatedMap, conversations = updatedConvs)
        }

        val session = activeSession
        if (session != null && SupabaseConfig.isSupabaseConfigured) {
            viewModelScope.launch {
                supabaseClient.sendEncryptedMessage(
                    accessToken = session.accessToken,
                    conversationId = conversationId,
                    senderId = user.id,
                    ciphertextB64 = envelope.ciphertextB64,
                    ivB64 = envelope.ivB64,
                    ephemeralPubB64 = envelope.ephemeralPublicKeyB64,
                    messageType = type.name.lowercase()
                )
            }
        }
    }

    fun editMessage(conversationId: String, messageId: String, newText: String) {
        val trimmed = newText.trim()
        if (trimmed.isEmpty()) return
        val conv = _uiState.value.conversations.find { it.id == conversationId } ?: return
        val targetPub = conv.peerPublicKeyB64 ?: _uiState.value.cryptoIdentity?.publicKeyB64 ?: return
        val newEnvelope = SamCryptoEngine.encryptMessage(trimmed, targetPub)

        _uiState.update { cur ->
            val updatedList = cur.messagesByConversation[conversationId].orEmpty().map {
                if (it.id == messageId && it.isMine && !it.isDeleted) {
                    it.copy(content = trimmed, encryptedEnvelope = newEnvelope, isEdited = true)
                } else it
            }
            cur.copy(
                messagesByConversation = cur.messagesByConversation + (conversationId to updatedList)
            )
        }
    }

    fun deleteMessage(conversationId: String, messageId: String) {
        _uiState.update { cur ->
            val updatedList = cur.messagesByConversation[conversationId].orEmpty().map {
                if (it.id == messageId && it.isMine) {
                    it.copy(content = "Message deleted", isDeleted = true, encryptedEnvelope = null)
                } else it
            }
            cur.copy(
                messagesByConversation = cur.messagesByConversation + (conversationId to updatedList)
            )
        }
    }

    fun reactToMessage(conversationId: String, messageId: String, emoji: String) {
        _uiState.update { cur ->
            val updatedList = cur.messagesByConversation[conversationId].orEmpty().map { msg ->
                if (msg.id == messageId) {
                    val nextMap = msg.reactions.toMutableMap()
                    nextMap[emoji] = (nextMap[emoji] ?: 0) + 1
                    msg.copy(reactions = nextMap)
                } else msg
            }
            cur.copy(
                messagesByConversation = cur.messagesByConversation + (conversationId to updatedList)
            )
        }
    }

    fun openOrCreateDirectConversation(contact: FriendContact): String {
        val existing = _uiState.value.conversations.find {
            it.type == ConversationType.DIRECT && it.peerUserId == contact.id
        }
        if (existing != null) return existing.id

        val newId = "conv-${UUID.randomUUID().toString().take(8)}"
        val created = ConversationSummary(
            id = newId,
            title = contact.displayName,
            subtitle = "@${contact.username}",
            type = ConversationType.DIRECT,
            peerUserId = contact.id,
            peerPublicKeyB64 = contact.publicKeyB64,
            peerFingerprint = contact.keyFingerprint,
            lastMessagePreview = "Encrypted channel initialized",
            lastTimestamp = "Now",
            isOnline = contact.isOnline
        )
        _uiState.update { cur ->
            cur.copy(
                conversations = listOf(created) + cur.conversations,
                messagesByConversation = cur.messagesByConversation + (newId to emptyList())
            )
        }
        return newId
    }

    // --- Contacts & Friend Requests ---

    fun updateContactSearch(query: String) {
        val trimmed = query.trim().lowercase()
        val match = if (trimmed.length >= 3) {
            _uiState.value.contacts.find {
                it.username.lowercase().contains(trimmed) || it.displayName.lowercase().contains(trimmed)
            } ?: FriendContact(
                id = "lookup-$trimmed",
                username = trimmed.filter { it.isLetterOrDigit() || it == '_' }.ifEmpty { "member" },
                displayName = trimmed.replaceFirstChar { it.uppercase() },
                statusNote = "Verified invite directory",
                isOnline = false,
                publicKeyB64 = _uiState.value.cryptoIdentity?.publicKeyB64.orEmpty(),
                keyFingerprint = _uiState.value.cryptoIdentity?.fingerprint ?: "PENDING"
            ).takeIf { _uiState.value.infrastructure.isDevTestMode && trimmed.startsWith("sam_") }
        } else null

        _uiState.update { it.copy(contactSearchQuery = query, searchedUserResult = match) }
    }

    fun sendFriendRequest(username: String, displayName: String, userId: String) {
        val already = _uiState.value.friendRequests.any { it.username == username }
        if (already) {
            _uiState.update { it.copy(toastMessage = "Request already pending for @$username") }
            return
        }
        val req = FriendRequestItem(
            id = UUID.randomUUID().toString(),
            fromUserId = userId,
            username = username,
            displayName = displayName,
            sentAtLabel = "Just now",
            incoming = false
        )
        _uiState.update {
            it.copy(
                friendRequests = listOf(req) + it.friendRequests,
                toastMessage = "Friend request sent to @$username"
            )
        }
    }

    fun acceptFriendRequest(requestId: String) {
        val req = _uiState.value.friendRequests.find { it.id == requestId } ?: return
        val newPair = SamCryptoEngine.generateEcIdentityKeyPair()
        val pubB64 = SamCryptoEngine.encodePublicKey(newPair.public)
        val newFriend = FriendContact(
            id = req.fromUserId,
            username = req.username,
            displayName = req.displayName,
            statusNote = "Trusted contact",
            isOnline = true,
            publicKeyB64 = pubB64,
            keyFingerprint = SamCryptoEngine.computeFingerprint(pubB64)
        )
        _uiState.update { cur ->
            cur.copy(
                friendRequests = cur.friendRequests.filterNot { it.id == requestId },
                contacts = listOf(newFriend) + cur.contacts,
                toastMessage = "@${req.username} added to contacts"
            )
        }
    }

    fun rejectFriendRequest(requestId: String) {
        _uiState.update { cur ->
            cur.copy(
                friendRequests = cur.friendRequests.filterNot { it.id == requestId },
                toastMessage = "Friend request declined"
            )
        }
    }

    fun toggleBlockContact(contactId: String) {
        _uiState.update { cur ->
            val updatedContacts = cur.contacts.map {
                if (it.id == contactId) it.copy(isBlocked = !it.isBlocked) else it
            }
            val nowBlocked = updatedContacts.find { it.id == contactId }?.isBlocked ?: false
            val updatedConvs = cur.conversations.map {
                if (it.peerUserId == contactId) it.copy(isBlocked = nowBlocked) else it
            }
            cur.copy(
                contacts = updatedContacts,
                conversations = updatedConvs,
                toastMessage = if (nowBlocked) "User blocked" else "User unblocked"
            )
        }
    }

    fun removeFriend(contactId: String) {
        _uiState.update { cur ->
            cur.copy(
                contacts = cur.contacts.filterNot { it.id == contactId },
                toastMessage = "Contact removed"
            )
        }
    }

    // --- Groups ---

    fun createGroup(name: String, selectedMembers: List<FriendContact>): String? {
        val clean = name.trim()
        if (clean.length < 2) {
            _uiState.update { it.copy(toastMessage = "Group name must be at least 2 characters.") }
            return null
        }
        val selfName = _uiState.value.currentUser?.displayName ?: "You"
        val groupId = "group-${UUID.randomUUID().toString().take(8)}"
        val memberNames = listOf(selfName) + selectedMembers.map { it.displayName }
        val newGroup = ConversationSummary(
            id = groupId,
            title = clean,
            subtitle = "${memberNames.size} verified members",
            type = ConversationType.GROUP,
            peerPublicKeyB64 = _uiState.value.cryptoIdentity?.publicKeyB64,
            peerFingerprint = _uiState.value.cryptoIdentity?.fingerprint,
            lastMessagePreview = "Group created by $selfName",
            lastTimestamp = "Now",
            memberNames = memberNames,
            adminNames = listOf(selfName)
        )
        _uiState.update { cur ->
            cur.copy(
                conversations = listOf(newGroup) + cur.conversations,
                messagesByConversation = cur.messagesByConversation + (groupId to listOf(
                    ChatMessage(
                        conversationId = groupId,
                        senderId = "system",
                        senderName = "System",
                        type = MessageType.SYSTEM,
                        content = "Encrypted group created • ${memberNames.size} members",
                        timestampLabel = "Now",
                        isMine = false
                    )
                )),
                toastMessage = "Group \"$clean\" created"
            )
        }
        return groupId
    }

    fun leaveGroup(groupId: String) {
        _uiState.update { cur ->
            cur.copy(
                conversations = cur.conversations.filterNot { it.id == groupId },
                toastMessage = "Left group"
            )
        }
    }

    // --- WebRTC Voice & Video Calling (STUN-only: stun:stun.l.google.com:19302) ---

    fun startCall(peerId: String, peerName: String, callType: CallType) {
        val callId = UUID.randomUUID().toString()
        val session = activeSession
        val selfUser = _uiState.value.currentUser

        callTimeoutJob?.cancel()
        callTimerJob?.cancel()

        if (!SupabaseConfig.isSupabaseConfigured || session == null || selfUser == null) {
            _uiState.update {
                it.copy(
                    activeCall = ActiveCallState(
                        callId = callId,
                        peerId = peerId,
                        peerName = peerName,
                        callType = callType,
                        status = CallStatus.FAILED,
                        isCameraEnabled = callType == CallType.VIDEO,
                        iceServerLabel = iceServerProvider.primaryLabel,
                        statusDetail = "Signaling unavailable",
                        failureReason = "Direct P2P call cannot connect because Supabase Realtime signaling is not configured (SUPABASE_URL / SUPABASE_ANON_KEY). STUN-only calling uses ${iceServerProvider.primaryLabel} for ICE, and requires Supabase Realtime to exchange SDP offers and ICE candidates."
                    )
                )
            }
            return
        }

        val ctx = getApplication<Application>()
        val hasMic = ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        val hasCam = ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

        _uiState.update {
            it.copy(
                activeCall = ActiveCallState(
                    callId = callId,
                    peerId = peerId,
                    peerName = peerName,
                    callType = callType,
                    status = CallStatus.RINGING,
                    isCameraEnabled = callType == CallType.VIDEO && hasCam,
                    isSpeakerOn = callType == CallType.VIDEO,
                    iceServerLabel = iceServerProvider.primaryLabel,
                    statusDetail = "Joining Supabase Realtime signaling channel..."
                )
            )
        }

        signaling.joinCallSession(callId, session.accessToken)
        startConnectionTimeoutWatchdog(callId)

        webRtcEngine.startOutgoingSession(
            isVideo = callType == CallType.VIDEO,
            hasMicPermission = hasMic,
            hasCameraPermission = hasCam,
            onLocalIceCandidate = { candidate ->
                signaling.sendIceCandidate(
                    CallSignal.IceCandidate(
                        callId = callId,
                        senderId = selfUser.id,
                        sdpMid = candidate.sdpMid ?: "0",
                        sdpMLineIndex = candidate.sdpMLineIndex,
                        candidate = candidate.sdp
                    )
                )
            },
            onOfferCreated = { sdpOffer ->
                signaling.sendOffer(
                    CallSignal.Offer(
                        callId = callId,
                        callerId = selfUser.id,
                        callerName = selfUser.displayName,
                        calleeId = peerId,
                        callType = callType.name,
                        sdp = sdpOffer
                    )
                )
                viewModelScope.launch {
                    supabaseClient.createCallRecord(
                        accessToken = session.accessToken,
                        callId = callId,
                        callerId = selfUser.id,
                        calleeId = peerId,
                        callType = callType.name.lowercase(),
                        sdpOffer = sdpOffer
                    )
                }
            },
            onError = { err ->
                markActiveCallFailed(err)
            }
        )
    }

    fun acceptIncomingCall() {
        val offer = _uiState.value.incomingCall ?: return
        val session = activeSession ?: return
        val selfUser = _uiState.value.currentUser ?: return
        val ctx = getApplication<Application>()
        val hasMic = ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        val hasCam = ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

        _uiState.update {
            it.copy(
                incomingCall = null,
                activeCall = ActiveCallState(
                    callId = offer.callId,
                    peerId = offer.callerId,
                    peerName = offer.callerName,
                    callType = offer.callType,
                    status = CallStatus.CONNECTING,
                    isCameraEnabled = offer.callType == CallType.VIDEO && hasCam,
                    isSpeakerOn = offer.callType == CallType.VIDEO,
                    iceServerLabel = iceServerProvider.primaryLabel,
                    statusDetail = "Answering and gathering STUN ICE candidates..."
                )
            )
        }

        signaling.joinCallSession(offer.callId, session.accessToken)
        startConnectionTimeoutWatchdog(offer.callId)

        webRtcEngine.acceptIncomingOffer(
            offerSdp = offer.sdpOffer,
            isVideo = offer.callType == CallType.VIDEO,
            hasMicPermission = hasMic,
            hasCameraPermission = hasCam,
            onLocalIceCandidate = { candidate ->
                signaling.sendIceCandidate(
                    CallSignal.IceCandidate(
                        callId = offer.callId,
                        senderId = selfUser.id,
                        sdpMid = candidate.sdpMid ?: "0",
                        sdpMLineIndex = candidate.sdpMLineIndex,
                        candidate = candidate.sdp
                    )
                )
            },
            onAnswerCreated = { sdpAnswer ->
                signaling.sendAnswer(
                    calleeUserId = offer.callerId,
                    answer = CallSignal.Answer(
                        callId = offer.callId,
                        senderId = selfUser.id,
                        sdp = sdpAnswer
                    )
                )
                viewModelScope.launch {
                    supabaseClient.updateCallRecord(
                        accessToken = session.accessToken,
                        callId = offer.callId,
                        status = "active",
                        sdpAnswer = sdpAnswer
                    )
                }
            },
            onError = { err ->
                markActiveCallFailed(err)
            }
        )
    }

    fun rejectIncomingCall() {
        val offer = _uiState.value.incomingCall ?: return
        val selfId = _uiState.value.currentUser?.id ?: return
        signaling.sendReject(offer.callerId, offer.callId, selfId)
        activeSession?.let { sess ->
            viewModelScope.launch {
                supabaseClient.updateCallRecord(sess.accessToken, offer.callId, "rejected")
            }
        }
        _uiState.update { it.copy(incomingCall = null) }
    }

    fun retryActiveCall() {
        val cur = _uiState.value.activeCall ?: return
        webRtcEngine.close()
        startCall(cur.peerId, cur.peerName, cur.callType)
    }

    private fun startConnectionTimeoutWatchdog(callId: String) {
        callTimeoutJob?.cancel()
        callTimeoutJob = viewModelScope.launch {
            delay(25_000)
            val cur = _uiState.value.activeCall
            if (cur != null && cur.callId == callId && cur.status != CallStatus.ACTIVE) {
                webRtcEngine.close()
                _uiState.update {
                    it.copy(
                        activeCall = cur.copy(
                            status = CallStatus.TIMEOUT,
                            statusDetail = "Connection timed out after 25s",
                            failureReason = "No direct peer-to-peer connection could be established via ${iceServerProvider.primaryLabel}. STUN-only calling may fail on symmetric NATs, mobile carrier CGNAT, or strict firewalls, or if the peer is offline."
                        )
                    )
                }
                activeSession?.let { sess ->
                    supabaseClient.updateCallRecord(sess.accessToken, callId, "missed")
                }
            }
        }
    }

    private fun startActiveCallDurationTimer(callId: String) {
        callTimerJob?.cancel()
        callTimerJob = viewModelScope.launch {
            while (_uiState.value.activeCall?.callId == callId &&
                _uiState.value.activeCall?.status == CallStatus.ACTIVE
            ) {
                delay(1000)
                _uiState.update { state ->
                    val cur = state.activeCall ?: return@update state
                    if (cur.callId == callId && cur.status == CallStatus.ACTIVE) {
                        state.copy(activeCall = cur.copy(elapsedSeconds = cur.elapsedSeconds + 1))
                    } else state
                }
            }
        }
    }

    private fun markActiveCallFailed(reason: String) {
        callTimeoutJob?.cancel()
        callTimerJob?.cancel()
        webRtcEngine.close()
        _uiState.update { state ->
            val cur = state.activeCall ?: return@update state
            state.copy(
                activeCall = cur.copy(
                    status = CallStatus.FAILED,
                    statusDetail = "Connection failed",
                    failureReason = reason
                )
            )
        }
    }

    fun toggleCallMute() {
        val nextMuted = !(_uiState.value.activeCall?.isMuted ?: false)
        webRtcEngine.setMicEnabled(!nextMuted)
        _uiState.update { s -> s.copy(activeCall = s.activeCall?.copy(isMuted = nextMuted)) }
    }

    fun toggleCallSpeaker() {
        val nextSpeaker = !(_uiState.value.activeCall?.isSpeakerOn ?: false)
        webRtcEngine.configureAudioRouting(nextSpeaker)
        _uiState.update { s -> s.copy(activeCall = s.activeCall?.copy(isSpeakerOn = nextSpeaker)) }
    }

    fun toggleCallCamera() {
        val nextEnabled = !(_uiState.value.activeCall?.isCameraEnabled ?: true)
        webRtcEngine.setCameraEnabled(nextEnabled)
        _uiState.update { s -> s.copy(activeCall = s.activeCall?.copy(isCameraEnabled = nextEnabled)) }
    }

    fun switchCallCamera() {
        webRtcEngine.switchCamera()
        _uiState.update { s -> s.copy(activeCall = s.activeCall?.copy(isFrontCamera = !s.activeCall.isFrontCamera)) }
    }

    fun endActiveCall() {
        callTimeoutJob?.cancel()
        callTimerJob?.cancel()
        val ended = _uiState.value.activeCall ?: return
        val selfId = _uiState.value.currentUser?.id
        if (selfId != null && SupabaseConfig.isSupabaseConfigured && activeSession != null) {
            signaling.sendHangup(ended.callId, selfId, "Call ended by peer")
            signaling.leaveCallSession(ended.callId)
            val sess = activeSession!!
            viewModelScope.launch {
                val finalStatus = when (ended.status) {
                    CallStatus.ACTIVE -> "ended"
                    CallStatus.REJECTED -> "rejected"
                    else -> "missed"
                }
                supabaseClient.updateCallRecord(sess.accessToken, ended.callId, finalStatus, durationSeconds = ended.elapsedSeconds)
            }
        }
        webRtcEngine.close()

        val mins = ended.elapsedSeconds / 60
        val secs = ended.elapsedSeconds % 60
        val durationStr = String.format(Locale.US, "%02d:%02d", mins, secs)
        val recordStatus = when (ended.status) {
            CallStatus.ACTIVE -> CallStatus.ENDED
            CallStatus.FAILED, CallStatus.TIMEOUT -> ended.status
            CallStatus.REJECTED -> CallStatus.REJECTED
            else -> CallStatus.MISSED
        }
        val durationLabel = when (recordStatus) {
            CallStatus.ENDED -> durationStr
            CallStatus.FAILED -> "Failed (P2P)"
            CallStatus.TIMEOUT -> "Timed out"
            CallStatus.REJECTED -> "Declined"
            else -> "Cancelled"
        }
        val record = CallRecord(
            id = ended.callId,
            peerId = ended.peerId,
            peerName = ended.peerName,
            callType = ended.callType,
            status = recordStatus,
            isOutgoing = true,
            timestampLabel = "Just now",
            durationLabel = durationLabel
        )
        _uiState.update {
            it.copy(
                activeCall = null,
                callHistory = listOf(record) + it.callHistory
            )
        }
    }

    // --- Devices & Admin Operations ---

    fun revokeOtherDevice(deviceId: String) {
        _uiState.update { cur ->
            cur.copy(
                devices = cur.devices.filterNot { it.id == deviceId && !it.isCurrent },
                toastMessage = "Device session revoked"
            )
        }
    }

    fun updateAccountApproval(accountId: String, status: ApprovalStatus) {
        if (_uiState.value.currentUser?.role != UserRole.ADMIN) {
            _uiState.update { it.copy(toastMessage = "Administrator role required.") }
            return
        }
        val session = activeSession
        if (session != null && SupabaseConfig.isSupabaseConfigured) {
            viewModelScope.launch {
                val payload = JSONObject().apply {
                    put("action", "update_approval_status")
                    put("targetUserId", accountId)
                    put("status", status.name.lowercase())
                }
                when (val res = supabaseClient.callAdminInvitesEndpoint(session.accessToken, payload)) {
                    is ApiResult.Failure -> {
                        _uiState.update { it.copy(toastMessage = res.message) }
                        return@launch
                    }
                    is ApiResult.Success -> applyLocalAccountApprovalUpdate(accountId, status)
                }
            }
        } else {
            applyLocalAccountApprovalUpdate(accountId, status)
        }
    }

    private fun applyLocalAccountApprovalUpdate(accountId: String, status: ApprovalStatus) {
        _uiState.update { cur ->
            cur.copy(
                managedAccounts = cur.managedAccounts.map {
                    if (it.id == accountId) it.copy(status = status) else it
                },
                securityEvents = listOf(
                    SecurityEventRecord(
                        id = UUID.randomUUID().toString(),
                        eventType = "ACCOUNT_${status.name}",
                        summary = "Account status updated to ${status.name}",
                        timestampLabel = "Just now"
                    )
                ) + cur.securityEvents,
                toastMessage = "Account updated: ${status.name}"
            )
        }
    }

    fun generateInvitationCode(targetEmail: String) {
        if (_uiState.value.currentUser?.role != UserRole.ADMIN) {
            _uiState.update { it.copy(toastMessage = "Administrator role required.") }
            return
        }
        val normalizedTarget = EmailOtpAuthService.normalizeEmail(targetEmail)
        if (normalizedTarget.isNotEmpty() && !EmailOtpAuthService.isValidEmail(normalizedTarget)) {
            _uiState.update { it.copy(toastMessage = "Enter a valid target email address or leave blank.") }
            return
        }
        val session = activeSession
        if (session != null && SupabaseConfig.isSupabaseConfigured) {
            viewModelScope.launch {
                val payload = JSONObject().apply {
                    put("action", "create_invite")
                    if (normalizedTarget.isNotEmpty()) put("targetEmail", normalizedTarget)
                }
                when (val res = supabaseClient.callAdminInvitesEndpoint(session.accessToken, payload)) {
                    is ApiResult.Success -> {
                        val code = res.data.optString("inviteCode")
                        val invObj = res.data.getJSONObject("invitation")
                        val record = InvitationRecord(
                            id = invObj.getString("id"),
                            codePreview = code,
                            codeHashShort = SamCryptoEngine.sha256Hex(code).take(12),
                            targetEmail = invObj.optString("target_email").takeIf { it.isNotBlank() && it != "null" },
                            expiresLabel = "Expires in 72h",
                            status = invObj.optString("status", "active")
                        )
                        recordGeneratedInvite(record, code)
                    }
                    is ApiResult.Failure -> _uiState.update { it.copy(toastMessage = res.message) }
                }
            }
            return
        }

        val code = "SAM-${UUID.randomUUID().toString().take(4).uppercase()}-${UUID.randomUUID().toString().take(4).uppercase()}"
        val record = InvitationRecord(
            id = UUID.randomUUID().toString(),
            codePreview = code,
            codeHashShort = SamCryptoEngine.sha256Hex(code).take(12),
            targetEmail = normalizedTarget.ifBlank { null },
            expiresLabel = "Expires in 72h",
            status = "active"
        )
        recordGeneratedInvite(record, code)
    }

    private fun recordGeneratedInvite(record: InvitationRecord, code: String) {
        _uiState.update { cur ->
            cur.copy(
                invitations = listOf(record) + cur.invitations,
                securityEvents = listOf(
                    SecurityEventRecord(
                        id = UUID.randomUUID().toString(),
                        eventType = "INVITE_CREATED",
                        summary = "Issued invitation hash ${record.codeHashShort}",
                        timestampLabel = "Just now"
                    )
                ) + cur.securityEvents,
                toastMessage = "Invite created: $code"
            )
        }
    }

    fun revokeInvitation(inviteId: String) {
        if (_uiState.value.currentUser?.role != UserRole.ADMIN) {
            _uiState.update { it.copy(toastMessage = "Administrator role required.") }
            return
        }
        val session = activeSession
        if (session != null && SupabaseConfig.isSupabaseConfigured) {
            viewModelScope.launch {
                val payload = JSONObject().apply {
                    put("action", "revoke_invite")
                    put("invitationId", inviteId)
                }
                when (val res = supabaseClient.callAdminInvitesEndpoint(session.accessToken, payload)) {
                    is ApiResult.Success -> applyLocalInviteRevoke(inviteId)
                    is ApiResult.Failure -> _uiState.update { it.copy(toastMessage = res.message) }
                }
            }
        } else {
            applyLocalInviteRevoke(inviteId)
        }
    }

    private fun applyLocalInviteRevoke(inviteId: String) {
        _uiState.update { cur ->
            cur.copy(
                invitations = cur.invitations.map {
                    if (it.id == inviteId) it.copy(status = "revoked") else it
                },
                toastMessage = "Invitation revoked"
            )
        }
    }

    fun addApprovedEmail(email: String, note: String) {
        if (_uiState.value.currentUser?.role != UserRole.ADMIN) {
            _uiState.update { it.copy(toastMessage = "Administrator role required.") }
            return
        }
        val clean = EmailOtpAuthService.normalizeEmail(email)
        if (!EmailOtpAuthService.isValidEmail(clean)) {
            _uiState.update { it.copy(toastMessage = "Enter a valid email address (e.g., member@domain.com)") }
            return
        }
        val session = activeSession
        if (session != null && SupabaseConfig.isSupabaseConfigured) {
            viewModelScope.launch {
                val payload = JSONObject().apply {
                    put("action", "add_approved_email")
                    put("email", clean)
                    put("note", note.trim())
                }
                when (val res = supabaseClient.callAdminInvitesEndpoint(session.accessToken, payload)) {
                    is ApiResult.Success -> {
                        val row = res.data.getJSONObject("approvedEmail")
                        val entry = ApprovedEmailRecord(
                            id = row.getString("id"),
                            email = row.getString("email"),
                            note = row.optString("note", note.ifBlank { "Approved member" }),
                            isActive = row.optBoolean("is_active", true)
                        )
                        applyLocalApprovedEmail(entry)
                    }
                    is ApiResult.Failure -> _uiState.update { it.copy(toastMessage = res.message) }
                }
            }
            return
        }
        val entry = ApprovedEmailRecord(
            id = UUID.randomUUID().toString(),
            email = clean,
            note = note.ifBlank { "Approved member" },
            isActive = true
        )
        applyLocalApprovedEmail(entry)
    }

    private fun applyLocalApprovedEmail(entry: ApprovedEmailRecord) {
        _uiState.update { cur ->
            cur.copy(
                approvedEmails = listOf(entry) + cur.approvedEmails.filterNot { it.email == entry.email },
                toastMessage = "Approved email added: ${entry.email}"
            )
        }
    }

    fun logout(wipeKeys: Boolean = false) {
        callTimeoutJob?.cancel()
        callTimerJob?.cancel()
        otpTimerJob?.cancel()
        webRtcEngine.close()
        signaling.disconnectAll()
        activeSession = null
        viewModelScope.launch {
            if (wipeKeys) {
                prefsRepo.wipeLocalKeysAndSession()
                privateIdentityKey = null
            }
            _uiState.value = SamUiState(
                isInitializing = false,
                isDarkTheme = _uiState.value.isDarkTheme,
                toastMessage = if (wipeKeys) "Account data and local keys wiped" else "Signed out"
            )
        }
    }

    override fun onCleared() {
        super.onCleared()
        callTimeoutJob?.cancel()
        callTimerJob?.cancel()
        signaling.disconnectAll()
        webRtcEngine.release()
    }
}
