package com.example.model

import java.util.UUID

data class CountryCode(
    val name: String,
    val iso: String,
    val dialCode: String,
    val flagEmoji: String
)

val SupportedCountryCodes = listOf(
    CountryCode("Bangladesh", "BD", "+880", "BD"),
    CountryCode("United States", "US", "+1", "US"),
    CountryCode("United Kingdom", "GB", "+44", "UK"),
    CountryCode("India", "IN", "+91", "IN"),
    CountryCode("United Arab Emirates", "AE", "+971", "AE"),
    CountryCode("Singapore", "SG", "+65", "SG"),
    CountryCode("Canada", "CA", "+1", "CA"),
    CountryCode("Germany", "DE", "+49", "DE"),
    CountryCode("Malaysia", "MY", "+60", "MY"),
    CountryCode("Australia", "AU", "+61", "AU")
)

enum class ApprovalStatus { PENDING, APPROVED, REJECTED, SUSPENDED }
enum class UserRole { MEMBER, ADMIN }
enum class AuthStep {
    WELCOME,
    PHONE_INPUT,
    OTP_VERIFY,
    INVITE_OR_APPROVAL,
    PROFILE_SETUP,
    KEY_GENERATION
}

data class UserProfile(
    val id: String,
    val username: String,
    val displayName: String,
    val phoneE164: String,
    val avatarUri: String? = null,
    val bio: String = "Encrypted & invite-only",
    val approvalStatus: ApprovalStatus = ApprovalStatus.PENDING,
    val role: UserRole = UserRole.MEMBER,
    val isOnline: Boolean = true
)

data class CryptoIdentity(
    val deviceId: String,
    val algorithm: String = "ECDH-P256 + HKDF-SHA256 + AES-256-GCM",
    val publicKeyB64: String,
    val fingerprint: String,
    val keystoreBacked: Boolean
)

data class EncryptedEnvelope(
    val ciphertextB64: String,
    val ivB64: String,
    val ephemeralPublicKeyB64: String,
    val protocolVersion: String = "SAM-E2EE-v1"
)

enum class ConversationType { DIRECT, GROUP }
enum class MessageType { TEXT, IMAGE, VIDEO, DOCUMENT, VOICE, SYSTEM }
enum class ReceiptStatus { SENT, DELIVERED, READ }

data class AttachmentMeta(
    val fileName: String,
    val mimeType: String,
    val byteSize: Long,
    val localUri: String? = null,
    val durationSeconds: Int = 0
)

data class ChatMessage(
    val id: String = UUID.randomUUID().toString(),
    val conversationId: String,
    val senderId: String,
    val senderName: String,
    val type: MessageType = MessageType.TEXT,
    val content: String,
    val encryptedEnvelope: EncryptedEnvelope? = null,
    val timestampLabel: String,
    val isMine: Boolean,
    val receiptStatus: ReceiptStatus = ReceiptStatus.SENT,
    val replyToMessageId: String? = null,
    val replyToPreview: String? = null,
    val isEdited: Boolean = false,
    val isDeleted: Boolean = false,
    val reactions: Map<String, Int> = emptyMap(),
    val attachment: AttachmentMeta? = null
)

data class ConversationSummary(
    val id: String,
    val title: String,
    val subtitle: String,
    val type: ConversationType,
    val peerUserId: String? = null,
    val peerPublicKeyB64: String? = null,
    val peerFingerprint: String? = null,
    val lastMessagePreview: String,
    val lastTimestamp: String,
    val unreadCount: Int = 0,
    val isPinned: Boolean = false,
    val isMuted: Boolean = false,
    val isArchived: Boolean = false,
    val isOnline: Boolean = false,
    val isTyping: Boolean = false,
    val isBlocked: Boolean = false,
    val memberNames: List<String> = emptyList(),
    val adminNames: List<String> = emptyList()
)

data class FriendContact(
    val id: String,
    val username: String,
    val displayName: String,
    val statusNote: String,
    val isOnline: Boolean,
    val isBlocked: Boolean = false,
    val publicKeyB64: String,
    val keyFingerprint: String
)

data class FriendRequestItem(
    val id: String,
    val fromUserId: String,
    val username: String,
    val displayName: String,
    val sentAtLabel: String,
    val incoming: Boolean
)

enum class CallType { VOICE, VIDEO }
enum class CallStatus { RINGING, CONNECTING, ACTIVE, ENDED, MISSED, REJECTED, FAILED, TIMEOUT }

data class CallRecord(
    val id: String,
    val peerId: String,
    val peerName: String,
    val callType: CallType,
    val status: CallStatus,
    val isOutgoing: Boolean,
    val timestampLabel: String,
    val durationLabel: String
)

data class IncomingCallOffer(
    val callId: String,
    val callerId: String,
    val callerName: String,
    val callType: CallType,
    val sdpOffer: String
)

data class ActiveCallState(
    val callId: String,
    val peerId: String,
    val peerName: String,
    val callType: CallType,
    val status: CallStatus,
    val elapsedSeconds: Int = 0,
    val isMuted: Boolean = false,
    val isSpeakerOn: Boolean = false,
    val isCameraEnabled: Boolean = true,
    val isFrontCamera: Boolean = true,
    val iceServerLabel: String = "stun:stun.l.google.com:19302",
    val statusDetail: String = "",
    val failureReason: String? = null
)

enum class AppLockMode { NONE, PIN_4, PIN_6, PASSWORD }

data class AppLockConfig(
    val mode: AppLockMode = AppLockMode.NONE,
    val biometricEnabled: Boolean = false,
    val autoLockSeconds: Int = 60,
    val hideNotificationPreview: Boolean = true,
    val screenPrivacyEnabled: Boolean = false
)

data class DeviceSession(
    val id: String,
    val deviceName: String,
    val platform: String,
    val keystoreBacked: Boolean,
    val lastActiveLabel: String,
    val isCurrent: Boolean
)

data class InvitationRecord(
    val id: String,
    val codePreview: String,
    val codeHashShort: String,
    val targetPhoneE164: String?,
    val expiresLabel: String,
    val status: String
)

data class ApprovedNumberRecord(
    val id: String,
    val phoneE164: String,
    val note: String,
    val isActive: Boolean
)

data class ManagedAccountRecord(
    val id: String,
    val username: String,
    val displayName: String,
    val phoneMasked: String,
    val status: ApprovalStatus,
    val role: UserRole
)

data class SecurityEventRecord(
    val id: String,
    val eventType: String,
    val summary: String,
    val timestampLabel: String
)

data class InfrastructureStatus(
    val supabaseConfigured: Boolean,
    val stunServerUrl: String = "stun:stun.l.google.com:19302",
    val keystoreBacked: Boolean,
    val isDevTestMode: Boolean,
    val isDevelopmentBuild: Boolean = false
)
