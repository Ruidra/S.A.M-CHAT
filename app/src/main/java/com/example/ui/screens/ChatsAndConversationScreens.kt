package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Reply
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.EnhancedEncryption
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.model.AttachmentMeta
import com.example.model.CallType
import com.example.model.ChatMessage
import com.example.model.ConversationSummary
import com.example.model.ConversationType
import com.example.model.MessageType
import com.example.model.ReceiptStatus
import com.example.ui.theme.AvatarMonogram
import com.example.ui.theme.EncryptedStatusPill
import com.example.ui.theme.SamDisplayFont
import com.example.ui.theme.SamEmptyState
import com.example.ui.theme.SamEncryptedTeal
import com.example.ui.theme.SamGlassCard
import com.example.ui.theme.SamMonoFont
import com.example.ui.theme.SamStatusBanner
import com.example.ui.theme.SamWarningAmber
import com.example.viewmodel.ChatFilter
import com.example.viewmodel.SamChatViewModel
import com.example.viewmodel.SamUiState
import kotlinx.coroutines.delay

@Composable
fun ChatsListScreen(
    state: SamUiState,
    viewModel: SamChatViewModel,
    onOpenConversation: (String) -> Unit
) {
    val filtered = remember(state.conversations, state.chatSearchQuery, state.chatFilter) {
        state.conversations
            .filter { conv ->
                val matchesSearch = state.chatSearchQuery.isBlank() ||
                    conv.title.contains(state.chatSearchQuery, ignoreCase = true) ||
                    conv.lastMessagePreview.contains(state.chatSearchQuery, ignoreCase = true)
                val matchesFilter = when (state.chatFilter) {
                    ChatFilter.ALL -> !conv.isArchived
                    ChatFilter.UNREAD -> !conv.isArchived && conv.unreadCount > 0
                    ChatFilter.ARCHIVED -> conv.isArchived
                }
                matchesSearch && matchesFilter
            }
            .sortedByDescending { it.isPinned }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "S.A.M CHAT",
                        style = MaterialTheme.typography.headlineMedium,
                        fontFamily = SamDisplayFont,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = "Private Encrypted Channels",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                EncryptedStatusPill(
                    label = if (state.infrastructure.isDevTestMode) "DEV SANDBOX" else "E2EE ACTIVE",
                    verified = !state.infrastructure.isDevTestMode
                )
            }
        }

        if (state.infrastructure.isDevTestMode) {
            item {
                SamStatusBanner(
                    title = "Dev Test Mode Active",
                    description = "Using local Android Keystore ECDH-P256 cryptography. Configure Supabase Secrets for live cross-device messaging.",
                    accentColor = SamWarningAmber,
                    icon = Icons.Default.EnhancedEncryption
                )
            }
        }

        item {
            OutlinedTextField(
                value = state.chatSearchQuery,
                onValueChange = { viewModel.updateChatSearch(it) },
                placeholder = { Text("Search encrypted chats or messages") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                singleLine = true,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("chat_search_input")
            )
        }

        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = state.chatFilter == ChatFilter.ALL,
                    onClick = { viewModel.setChatFilter(ChatFilter.ALL) },
                    label = { Text("All") },
                    modifier = Modifier.testTag("filter_all_chip")
                )
                FilterChip(
                    selected = state.chatFilter == ChatFilter.UNREAD,
                    onClick = { viewModel.setChatFilter(ChatFilter.UNREAD) },
                    label = { Text("Unread") },
                    modifier = Modifier.testTag("filter_unread_chip")
                )
                FilterChip(
                    selected = state.chatFilter == ChatFilter.ARCHIVED,
                    onClick = { viewModel.setChatFilter(ChatFilter.ARCHIVED) },
                    label = { Text("Archived") },
                    modifier = Modifier.testTag("filter_archived_chip")
                )
            }
        }

        if (filtered.isEmpty()) {
            item {
                SamEmptyState(
                    icon = Icons.Default.Forum,
                    title = "No conversations here",
                    subtitle = "Start a verified conversation from Contacts or create an encrypted Group."
                )
            }
        } else {
            items(filtered, key = { it.id }) { conv ->
                ConversationCard(
                    conversation = conv,
                    onOpen = {
                        viewModel.markConversationRead(conv.id)
                        onOpenConversation(conv.id)
                    },
                    onPin = { viewModel.togglePinConversation(conv.id) },
                    onMute = { viewModel.toggleMuteConversation(conv.id) },
                    onArchive = { viewModel.toggleArchiveConversation(conv.id) },
                    onClear = { viewModel.clearConversationMessages(conv.id) }
                )
            }
        }
    }
}

@Composable
private fun ConversationCard(
    conversation: ConversationSummary,
    onOpen: () -> Unit,
    onPin: () -> Unit,
    onMute: () -> Unit,
    onArchive: () -> Unit,
    onClear: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }

    SamGlassCard(
        onClick = onOpen,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("conversation_card_${conversation.id}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AvatarMonogram(
                name = conversation.title,
                size = 50.dp,
                isOnline = conversation.isOnline,
                isGroup = conversation.type == ConversationType.GROUP
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            text = conversation.title,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (conversation.isPinned) {
                            Spacer(modifier = Modifier.width(5.dp))
                            Icon(
                                Icons.Default.PushPin,
                                contentDescription = "Pinned",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                        if (conversation.isMuted) {
                            Spacer(modifier = Modifier.width(4.dp))
                            Icon(
                                Icons.Default.NotificationsOff,
                                contentDescription = "Muted",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                    Text(
                        text = conversation.lastTimestamp,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (conversation.isBlocked) "Blocked conversation" else conversation.lastMessagePreview,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (conversation.unreadCount > 0) {
                        Spacer(modifier = Modifier.width(8.dp))
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primary
                        ) {
                            Text(
                                text = conversation.unreadCount.toString(),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
            }
            Box {
                IconButton(
                    onClick = { menuExpanded = true },
                    modifier = Modifier.testTag("conv_menu_${conversation.id}")
                ) {
                    Icon(Icons.Default.MoreVert, contentDescription = "Conversation actions")
                }
                DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                    DropdownMenuItem(
                        text = { Text(if (conversation.isPinned) "Unpin" else "Pin") },
                        leadingIcon = { Icon(Icons.Default.PushPin, contentDescription = null) },
                        onClick = { menuExpanded = false; onPin() }
                    )
                    DropdownMenuItem(
                        text = { Text(if (conversation.isMuted) "Unmute" else "Mute") },
                        leadingIcon = { Icon(Icons.Default.NotificationsOff, contentDescription = null) },
                        onClick = { menuExpanded = false; onMute() }
                    )
                    DropdownMenuItem(
                        text = { Text(if (conversation.isArchived) "Unarchive" else "Archive") },
                        leadingIcon = { Icon(Icons.Default.Archive, contentDescription = null) },
                        onClick = { menuExpanded = false; onArchive() }
                    )
                    DropdownMenuItem(
                        text = { Text("Clear Messages") },
                        leadingIcon = { Icon(Icons.Default.Delete, contentDescription = null) },
                        onClick = { menuExpanded = false; onClear() }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ChatThreadScreen(
    conversationId: String,
    state: SamUiState,
    viewModel: SamChatViewModel,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)

    val context = LocalContext.current
    val conversation = state.conversations.find { it.id == conversationId }
    val messages = state.messagesByConversation[conversationId].orEmpty()
    val listState = rememberLazyListState()

    var composerText by remember { mutableStateOf("") }
    var replyTarget by remember { mutableStateOf<ChatMessage?>(null) }
    var editingMessage by remember { mutableStateOf<ChatMessage?>(null) }
    var selectedActionMessage by remember { mutableStateOf<ChatMessage?>(null) }
    var inspectCipherMessage by remember { mutableStateOf<ChatMessage?>(null) }
    var showVerifyDialog by remember { mutableStateOf(false) }
    var showAttachSheet by remember { mutableStateOf(false) }
    var isRecordingVoice by remember { mutableStateOf(false) }
    var recordingSeconds by remember { mutableIntStateOf(0) }

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            viewModel.sendEncryptedMessage(
                conversationId = conversationId,
                plaintext = "Encrypted Photo Attachment",
                type = MessageType.IMAGE,
                attachment = AttachmentMeta(
                    fileName = "photo_${System.currentTimeMillis()}.enc",
                    mimeType = "image/*",
                    byteSize = 248_000,
                    localUri = uri.toString()
                )
            )
        }
    }

    val documentPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.sendEncryptedMessage(
                conversationId = conversationId,
                plaintext = "Encrypted Document",
                type = MessageType.DOCUMENT,
                attachment = AttachmentMeta(
                    fileName = uri.lastPathSegment ?: "document.enc",
                    mimeType = "application/octet-stream",
                    byteSize = 128_000,
                    localUri = uri.toString()
                )
            )
        }
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            isRecordingVoice = true
            recordingSeconds = 0
        }
    }

    LaunchedEffect(isRecordingVoice) {
        while (isRecordingVoice) {
            delay(1000)
            recordingSeconds++
        }
    }

    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.lastIndex)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
    ) {
        // Top Header
        Surface(
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack, modifier = Modifier.testTag("chat_back_button")) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to chats")
                }
                if (conversation != null) {
                    AvatarMonogram(
                        name = conversation.title,
                        size = 40.dp,
                        isOnline = conversation.isOnline,
                        isGroup = conversation.type == ConversationType.GROUP
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = conversation.title,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (conversation.isOnline) "Online • ECDH-P256 Verified" else conversation.subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (conversation.isOnline) SamEncryptedTeal else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(
                        onClick = { showVerifyDialog = true },
                        modifier = Modifier.testTag("verify_safety_number_button")
                    ) {
                        Icon(Icons.Default.VerifiedUser, contentDescription = "Verify safety number", tint = SamEncryptedTeal)
                    }
                    IconButton(
                        onClick = {
                            viewModel.startCall(
                                peerId = conversation.peerUserId ?: conversation.id,
                                peerName = conversation.title,
                                callType = CallType.VOICE
                            )
                        },
                        modifier = Modifier.testTag("start_voice_call_button")
                    ) {
                        Icon(Icons.Default.Call, contentDescription = "Voice call")
                    }
                    IconButton(
                        onClick = {
                            viewModel.startCall(
                                peerId = conversation.peerUserId ?: conversation.id,
                                peerName = conversation.title,
                                callType = CallType.VIDEO
                            )
                        },
                        modifier = Modifier.testTag("start_video_call_button")
                    ) {
                        Icon(Icons.Default.Videocam, contentDescription = "Video call")
                    }
                }
            }
        }

        // Messages List
        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    EncryptedStatusPill(
                        label = "Messages encrypted with ECDH-P256 + AES-256-GCM",
                        verified = true
                    )
                }
            }
            items(messages, key = { it.id }) { msg ->
                MessageBubble(
                    message = msg,
                    isGroup = conversation?.type == ConversationType.GROUP,
                    onLongPress = { selectedActionMessage = msg },
                    onReact = { emoji -> viewModel.reactToMessage(conversationId, msg.id, emoji) }
                )
            }
        }

        // Reply / Edit Banner
        val activeReply = replyTarget
        val activeEdit = editingMessage
        if (activeReply != null || activeEdit != null) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (activeEdit != null) "Editing message" else "Replying to ${activeReply?.senderName}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = (activeEdit?.content ?: activeReply?.content).orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(onClick = { replyTarget = null; editingMessage = null }) {
                        Icon(Icons.Default.Close, contentDescription = "Cancel")
                    }
                }
            }
        }

        // Composer
        Surface(
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                if (showAttachSheet) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        FilterChip(
                            selected = false,
                            onClick = {
                                showAttachSheet = false
                                photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
                            },
                            label = { Text("Photo / Video") },
                            leadingIcon = { Icon(Icons.Default.Image, contentDescription = null) }
                        )
                        FilterChip(
                            selected = false,
                            onClick = {
                                showAttachSheet = false
                                documentPicker.launch(arrayOf("*/*"))
                            },
                            label = { Text("Document") },
                            leadingIcon = { Icon(Icons.Default.Description, contentDescription = null) }
                        )
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = { showAttachSheet = !showAttachSheet },
                        modifier = Modifier.testTag("attach_media_button")
                    ) {
                        Icon(Icons.Default.AttachFile, contentDescription = "Attach encrypted file")
                    }

                    if (isRecordingVoice) {
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp),
                            shape = RoundedCornerShape(24.dp),
                            color = MaterialTheme.colorScheme.errorContainer
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(horizontal = 16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "Recording voice... ${recordingSeconds}s",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                                IconButton(
                                    onClick = {
                                        isRecordingVoice = false
                                        viewModel.sendEncryptedMessage(
                                            conversationId = conversationId,
                                            plaintext = "Voice message (${recordingSeconds.coerceAtLeast(1)}s)",
                                            type = MessageType.VOICE,
                                            attachment = AttachmentMeta(
                                                fileName = "voice_${System.currentTimeMillis()}.m4a",
                                                mimeType = "audio/mp4",
                                                byteSize = 32_000,
                                                durationSeconds = recordingSeconds.coerceAtLeast(1)
                                            )
                                        )
                                    }
                                ) {
                                    Icon(Icons.Default.Stop, contentDescription = "Stop & send voice note")
                                }
                            }
                        }
                    } else {
                        OutlinedTextField(
                            value = composerText,
                            onValueChange = { composerText = it },
                            placeholder = { Text("Encrypted message...") },
                            singleLine = false,
                            maxLines = 4,
                            shape = RoundedCornerShape(24.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("message_composer_input")
                        )
                    }

                    Spacer(modifier = Modifier.width(4.dp))
                    if (composerText.isBlank() && !isRecordingVoice) {
                        IconButton(
                            onClick = {
                                val granted = ContextCompat.checkSelfPermission(
                                    context,
                                    Manifest.permission.RECORD_AUDIO
                                ) == PackageManager.PERMISSION_GRANTED
                                if (granted) {
                                    isRecordingVoice = true
                                    recordingSeconds = 0
                                } else {
                                    micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                }
                            },
                            modifier = Modifier.testTag("record_voice_button")
                        ) {
                            Icon(Icons.Default.Mic, contentDescription = "Record voice message")
                        }
                    } else if (!isRecordingVoice) {
                        IconButton(
                            onClick = {
                                val editMsg = editingMessage
                                if (editMsg != null) {
                                    viewModel.editMessage(conversationId, editMsg.id, composerText)
                                    editingMessage = null
                                } else {
                                    viewModel.sendEncryptedMessage(
                                        conversationId = conversationId,
                                        plaintext = composerText,
                                        replyTo = replyTarget
                                    )
                                    replyTarget = null
                                }
                                composerText = ""
                            },
                            modifier = Modifier.testTag("send_message_button")
                        ) {
                            Icon(
                                Icons.AutoMirrored.Filled.Send,
                                contentDescription = "Send encrypted message",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }
        }
    }

    // Message Context Actions Dialog
    selectedActionMessage?.let { msg ->
        AlertDialog(
            onDismissRequest = { selectedActionMessage = null },
            title = { Text("Message Options") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("👍", "❤️", "🔒", "🔥", "😂").forEach { emoji ->
                            Surface(
                                onClick = {
                                    viewModel.reactToMessage(conversationId, msg.id, emoji)
                                    selectedActionMessage = null
                                },
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                modifier = Modifier.size(48.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(emoji, style = MaterialTheme.typography.titleMedium)
                                }
                            }
                        }
                    }
                    TextButton(onClick = {
                        replyTarget = msg
                        selectedActionMessage = null
                    }) {
                        Icon(Icons.AutoMirrored.Filled.Reply, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Reply")
                    }
                    if (msg.isMine && !msg.isDeleted) {
                        TextButton(onClick = {
                            editingMessage = msg
                            composerText = msg.content
                            selectedActionMessage = null
                        }) {
                            Icon(Icons.Default.Edit, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Edit")
                        }
                        TextButton(onClick = {
                            viewModel.deleteMessage(conversationId, msg.id)
                            selectedActionMessage = null
                        }) {
                            Icon(Icons.Default.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Delete", color = MaterialTheme.colorScheme.error)
                        }
                    }
                    if (msg.encryptedEnvelope != null) {
                        TextButton(onClick = {
                            inspectCipherMessage = msg
                            selectedActionMessage = null
                        }) {
                            Icon(Icons.Default.EnhancedEncryption, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Inspect Ciphertext Envelope")
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { selectedActionMessage = null }) { Text("Close") }
            }
        )
    }

    // Ciphertext Envelope Inspector Dialog
    inspectCipherMessage?.encryptedEnvelope?.let { env ->
        AlertDialog(
            onDismissRequest = { inspectCipherMessage = null },
            title = { Text("E2EE Envelope (${env.protocolVersion})") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Ciphertext (AES-256-GCM):", style = MaterialTheme.typography.labelMedium)
                    Text(env.ciphertextB64.take(96) + "...", fontFamily = SamMonoFont, style = MaterialTheme.typography.bodySmall)
                    Text("Random 96-bit IV:", style = MaterialTheme.typography.labelMedium)
                    Text(env.ivB64, fontFamily = SamMonoFont, style = MaterialTheme.typography.bodySmall)
                    Text("Ephemeral EC P-256 Public Key:", style = MaterialTheme.typography.labelMedium)
                    Text(env.ephemeralPublicKeyB64.take(72) + "...", fontFamily = SamMonoFont, style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                TextButton(onClick = { inspectCipherMessage = null }) { Text("Done") }
            }
        )
    }

    // Safety Number Dialog
    if (showVerifyDialog && conversation != null) {
        AlertDialog(
            onDismissRequest = { showVerifyDialog = false },
            title = { Text("Safety Number Verification") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Compare this SHA-256 identity key fingerprint with ${conversation.title} out-of-band:",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.surfaceContainer
                    ) {
                        Text(
                            text = conversation.peerFingerprint ?: state.cryptoIdentity?.fingerprint ?: "Not available",
                            fontFamily = SamMonoFont,
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.padding(14.dp)
                        )
                    }
                    Text(
                        "Your device fingerprint: ${state.cryptoIdentity?.fingerprint}",
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = SamMonoFont,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showVerifyDialog = false }) { Text("Verified") }
            }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MessageBubble(
    message: ChatMessage,
    isGroup: Boolean,
    onLongPress: () -> Unit,
    onReact: (String) -> Unit
) {
    if (message.type == MessageType.SYSTEM) {
        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Text(
                text = message.content,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 4.dp)
            )
        }
        return
    }

    val bubbleAlign = if (message.isMine) Alignment.End else Alignment.Start
    val bubbleShape = RoundedCornerShape(
        topStart = 18.dp,
        topEnd = 18.dp,
        bottomStart = if (message.isMine) 18.dp else 4.dp,
        bottomEnd = if (message.isMine) 4.dp else 18.dp
    )

    Column(modifier = Modifier.fillMaxWidth(), horizontalAlignment = bubbleAlign) {
        Surface(
            modifier = Modifier
                .widthIn(max = 310.dp)
                .clip(bubbleShape)
                .combinedClickable(
                    onClick = {},
                    onLongClick = onLongPress
                ),
            shape = bubbleShape,
            color = Color.Transparent,
            border = if (message.isMine) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
        ) {
            Box(
                modifier = Modifier.background(
                    if (message.isMine) {
                        Brush.linearGradient(
                            listOf(
                                MaterialTheme.colorScheme.secondary,
                                MaterialTheme.colorScheme.primary
                            )
                        )
                    } else {
                        Brush.linearGradient(
                            listOf(
                                MaterialTheme.colorScheme.surfaceContainer,
                                MaterialTheme.colorScheme.surfaceContainerLow
                            )
                        )
                    }
                )
            ) {
                Column(modifier = Modifier.padding(horizontal = 13.dp, vertical = 9.dp)) {
                    if (isGroup && !message.isMine) {
                        Text(
                            text = message.senderName,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    message.replyToPreview?.let { replyText ->
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = Color.Black.copy(alpha = 0.2f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 6.dp)
                        ) {
                            Text(
                                text = replyText,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (message.isMine) Color.White.copy(alpha = 0.85f) else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(6.dp)
                            )
                        }
                    }

                    Text(
                        text = message.content,
                        style = MaterialTheme.typography.bodyLarge,
                        color = if (message.isMine) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                    )

                    Spacer(modifier = Modifier.height(4.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        if (message.isEdited) {
                            Text(
                                text = "edited",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (message.isMine) MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.75f)
                                else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text(
                            text = message.timestampLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (message.isMine) MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.8f)
                            else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (message.isMine) {
                            Icon(
                                imageVector = if (message.receiptStatus == ReceiptStatus.SENT) Icons.Default.Check else Icons.Default.DoneAll,
                                contentDescription = message.receiptStatus.name,
                                tint = if (message.receiptStatus == ReceiptStatus.READ) SamEncryptedTeal
                                else MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.85f),
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                }
            }
        }

        if (message.reactions.isNotEmpty()) {
            Row(
                modifier = Modifier.padding(top = 3.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                message.reactions.forEach { (emoji, count) ->
                    Surface(
                        onClick = { onReact(emoji) },
                        shape = RoundedCornerShape(999.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
                    ) {
                        Text(
                            text = "$emoji $count",
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }
            }
        }
    }
}
