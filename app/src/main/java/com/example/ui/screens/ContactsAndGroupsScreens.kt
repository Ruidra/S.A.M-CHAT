package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.Add
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.GroupAdd
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.model.CallType
import com.example.model.ConversationSummary
import com.example.model.ConversationType
import com.example.model.FriendContact
import com.example.ui.theme.AvatarMonogram
import com.example.ui.theme.SamDisplayFont
import com.example.ui.theme.SamEmptyState
import com.example.ui.theme.SamEncryptedTeal
import com.example.ui.theme.SamGlassCard
import com.example.ui.theme.SamMonoFont
import com.example.viewmodel.SamChatViewModel
import com.example.viewmodel.SamUiState
import kotlin.math.abs

@Composable
fun ContactsScreen(
    state: SamUiState,
    viewModel: SamChatViewModel,
    onOpenConversation: (String) -> Unit
) {
    var inspectedContact by remember { mutableStateOf<FriendContact?>(null) }
    var showQrInvite by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "Contacts",
                        style = MaterialTheme.typography.headlineMedium,
                        fontFamily = SamDisplayFont
                    )
                    Text(
                        text = "Username-only discovery • No public phone directory",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(
                    onClick = { showQrInvite = true },
                    modifier = Modifier.testTag("qr_invite_button")
                ) {
                    Icon(Icons.Default.QrCode2, contentDescription = "QR invitation code", tint = MaterialTheme.colorScheme.primary)
                }
            }
        }

        item {
            OutlinedTextField(
                value = state.contactSearchQuery,
                onValueChange = { viewModel.updateContactSearch(it) },
                placeholder = { Text("Search exact username (e.g. sam_member)") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                singleLine = true,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("contact_username_search")
            )
        }

        state.searchedUserResult?.let { found ->
            item {
                SamGlassCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                            AvatarMonogram(name = found.displayName, size = 44.dp, isOnline = found.isOnline)
                            Spacer(modifier = Modifier.width(12.dp))
                            Column {
                                Text(found.displayName, style = MaterialTheme.typography.titleMedium)
                                Text("@${found.username}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                            }
                        }
                        Button(
                            onClick = { viewModel.sendFriendRequest(found.username, found.displayName, found.id) },
                            modifier = Modifier.height(48.dp)
                        ) {
                            Icon(Icons.Default.PersonAdd, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Add")
                        }
                    }
                }
            }
        }

        if (state.friendRequests.isNotEmpty()) {
            item {
                Text(
                    text = "Friend Requests (${state.friendRequests.size})",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            items(state.friendRequests, key = { it.id }) { req ->
                SamGlassCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AvatarMonogram(name = req.displayName, size = 44.dp)
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(req.displayName, style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = "@${req.username} • ${if (req.incoming) "Incoming" else "Sent"} • ${req.sentAtLabel}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (req.incoming) {
                            IconButton(
                                onClick = { viewModel.acceptFriendRequest(req.id) },
                                modifier = Modifier.testTag("accept_friend_${req.id}")
                            ) {
                                Icon(Icons.Default.Check, contentDescription = "Accept request", tint = SamEncryptedTeal)
                            }
                            IconButton(
                                onClick = { viewModel.rejectFriendRequest(req.id) },
                                modifier = Modifier.testTag("reject_friend_${req.id}")
                            ) {
                                Icon(Icons.Default.Close, contentDescription = "Decline request", tint = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
            }
        }

        item {
            Text(
                text = "Verified Friends (${state.contacts.size})",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        if (state.contacts.isEmpty()) {
            item {
                SamEmptyState(
                    icon = Icons.Default.PersonAdd,
                    title = "No contacts yet",
                    subtitle = "Search for an invited member by username to exchange keys and start messaging."
                )
            }
        } else {
            items(state.contacts, key = { it.id }) { contact ->
                ContactRowCard(
                    contact = contact,
                    onChat = {
                        val convId = viewModel.openOrCreateDirectConversation(contact)
                        onOpenConversation(convId)
                    },
                    onVoiceCall = { viewModel.startCall(contact.id, contact.displayName, CallType.VOICE) },
                    onVideoCall = { viewModel.startCall(contact.id, contact.displayName, CallType.VIDEO) },
                    onInspect = { inspectedContact = contact },
                    onToggleBlock = { viewModel.toggleBlockContact(contact.id) },
                    onRemove = { viewModel.removeFriend(contact.id) }
                )
            }
        }
    }

    inspectedContact?.let { contact ->
        AlertDialog(
            onDismissRequest = { inspectedContact = null },
            title = { Text(contact.displayName) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("@${contact.username}", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleSmall)
                    Text(contact.statusNote, style = MaterialTheme.typography.bodySmall)
                    Text("Identity Key Fingerprint:", style = MaterialTheme.typography.labelMedium)
                    Surface(shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.surfaceContainer) {
                        Text(
                            text = contact.keyFingerprint,
                            fontFamily = SamMonoFont,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { inspectedContact = null }) { Text("Close") }
            }
        )
    }

    if (showQrInvite) {
        val codeSeed = state.invitations.firstOrNull()?.codePreview
            ?: "SAM-${state.currentUser?.username?.uppercase()?.take(4) ?: "AUTH"}-INVITE"
        AlertDialog(
            onDismissRequest = { showQrInvite = false },
            title = { Text("QR Contact & Invite Token") },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    DeterministicQrMatrix(seed = codeSeed, modifier = Modifier.size(164.dp))
                    Text(
                        text = codeSeed,
                        fontFamily = SamMonoFont,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = "Share this in person with an invited friend. Never publish invitation tokens publicly.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showQrInvite = false }) { Text("Done") }
            }
        )
    }
}

@Composable
private fun ContactRowCard(
    contact: FriendContact,
    onChat: () -> Unit,
    onVoiceCall: () -> Unit,
    onVideoCall: () -> Unit,
    onInspect: () -> Unit,
    onToggleBlock: () -> Unit,
    onRemove: () -> Unit
) {
    var menuOpen by remember { mutableStateOf(false) }

    SamGlassCard(onClick = onInspect, modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AvatarMonogram(name = contact.displayName, size = 46.dp, isOnline = contact.isOnline && !contact.isBlocked)
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = contact.displayName,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = if (contact.isBlocked) "Blocked" else "@${contact.username} • ${contact.statusNote}",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (contact.isBlocked) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(onClick = onChat, modifier = Modifier.testTag("chat_contact_${contact.id}")) {
                Icon(Icons.AutoMirrored.Filled.Chat, contentDescription = "Message ${contact.displayName}", tint = MaterialTheme.colorScheme.primary)
            }
            IconButton(onClick = onVoiceCall) {
                Icon(Icons.Default.Call, contentDescription = "Voice call ${contact.displayName}")
            }
            Box {
                IconButton(onClick = { menuOpen = true }) {
                    Icon(Icons.Default.MoreVert, contentDescription = "More contact options")
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(
                        text = { Text("Video Call") },
                        leadingIcon = { Icon(Icons.Default.Videocam, contentDescription = null) },
                        onClick = { menuOpen = false; onVideoCall() }
                    )
                    DropdownMenuItem(
                        text = { Text("Verify Fingerprint") },
                        leadingIcon = { Icon(Icons.Default.VerifiedUser, contentDescription = null) },
                        onClick = { menuOpen = false; onInspect() }
                    )
                    DropdownMenuItem(
                        text = { Text(if (contact.isBlocked) "Unblock" else "Block User") },
                        leadingIcon = { Icon(Icons.Default.Block, contentDescription = null) },
                        onClick = { menuOpen = false; onToggleBlock() }
                    )
                    DropdownMenuItem(
                        text = { Text("Remove Contact") },
                        leadingIcon = { Icon(Icons.Default.Delete, contentDescription = null) },
                        onClick = { menuOpen = false; onRemove() }
                    )
                }
            }
        }
    }
}

@Composable
private fun DeterministicQrMatrix(seed: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.medium,
        color = Color.White,
        border = BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
    ) {
        Canvas(modifier = Modifier.fillMaxSize().padding(14.dp)) {
            val grid = 11
            val cell = size.width / grid
            val hash = abs(seed.hashCode())
            for (r in 0 until grid) {
                for (c in 0 until grid) {
                    val isFinder = (r < 3 && c < 3) || (r < 3 && c >= grid - 3) || (r >= grid - 3 && c < 3)
                    val bit = ((hash shr ((r * 3 + c) % 28)) and 1) == 1 || ((r + c * 2) % 3 == 0)
                    if (isFinder || bit) {
                        drawRect(
                            color = Color(0xFF0A1628),
                            topLeft = Offset(c * cell, r * cell),
                            size = Size(cell * 0.9f, cell * 0.9f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun GroupsScreen(
    state: SamUiState,
    viewModel: SamChatViewModel,
    onOpenConversation: (String) -> Unit
) {
    val groups = remember(state.conversations) {
        state.conversations.filter { it.type == ConversationType.GROUP }
    }
    var showCreateDialog by remember { mutableStateOf(false) }
    var inspectedGroup by remember { mutableStateOf<ConversationSummary?>(null) }

    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Column {
                    Text(
                        text = "Groups",
                        style = MaterialTheme.typography.headlineMedium,
                        fontFamily = SamDisplayFont
                    )
                    Text(
                        text = "Role-enforced private group channels",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (groups.isEmpty()) {
                item {
                    SamEmptyState(
                        icon = Icons.Default.Groups,
                        title = "No groups yet",
                        subtitle = "Create an encrypted group conversation with verified contacts."
                    )
                }
            } else {
                items(groups, key = { it.id }) { group ->
                    SamGlassCard(
                        onClick = { onOpenConversation(group.id) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("group_card_${group.id}")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            AvatarMonogram(name = group.title, size = 50.dp, isGroup = true)
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(group.title, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    text = "${group.memberNames.size} members • Admin: ${group.adminNames.firstOrNull() ?: "Owner"}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = group.lastMessagePreview,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            IconButton(onClick = { inspectedGroup = group }) {
                                Icon(Icons.Default.MoreVert, contentDescription = "Group settings")
                            }
                        }
                    }
                }
            }
        }

        FloatingActionButton(
            onClick = { showCreateDialog = true },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(18.dp)
                .testTag("create_group_fab"),
            containerColor = MaterialTheme.colorScheme.primary
        ) {
            Icon(Icons.Default.GroupAdd, contentDescription = "Create group")
        }
    }

    if (showCreateDialog) {
        var groupName by remember { mutableStateOf("") }
        val selectedIds = remember { mutableStateListOf<String>() }

        AlertDialog(
            onDismissRequest = { showCreateDialog = false },
            title = { Text("Create Encrypted Group") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = groupName,
                        onValueChange = { groupName = it },
                        label = { Text("Group Name") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("new_group_name_input")
                    )
                    Text("Select Verified Members:", style = MaterialTheme.typography.labelMedium)
                    state.contacts.forEach { contact ->
                        val checked = selectedIds.contains(contact.id)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    if (checked) selectedIds.remove(contact.id) else selectedIds.add(contact.id)
                                }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = {
                                    if (it) selectedIds.add(contact.id) else selectedIds.remove(contact.id)
                                }
                            )
                            Text("${contact.displayName} (@${contact.username})", style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val members = state.contacts.filter { selectedIds.contains(it.id) }
                        val createdId = viewModel.createGroup(groupName, members)
                        if (createdId != null) {
                            showCreateDialog = false
                            onOpenConversation(createdId)
                        }
                    },
                    modifier = Modifier.testTag("confirm_create_group_button")
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Create")
                }
            },
            dismissButton = {
                TextButton(onClick = { showCreateDialog = false }) { Text("Cancel") }
            }
        )
    }

    inspectedGroup?.let { group ->
        AlertDialog(
            onDismissRequest = { inspectedGroup = null },
            title = { Text(group.title) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Members (${group.memberNames.size}):", style = MaterialTheme.typography.labelMedium)
                    group.memberNames.forEach { member ->
                        val isAdmin = group.adminNames.contains(member)
                        Text(
                            text = if (isAdmin) "• $member (Admin)" else "• $member",
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            },
            confirmButton = {
                OutlinedButton(onClick = {
                    viewModel.leaveGroup(group.id)
                    inspectedGroup = null
                }) {
                    Text("Leave Group", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { inspectedGroup = null }) { Text("Close") }
            }
        )
    }
}
