package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.PhonelinkLock
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.model.AppLockMode
import com.example.model.ApprovalStatus
import com.example.model.UserRole
import com.example.ui.theme.AvatarMonogram
import com.example.ui.theme.SamDisplayFont
import com.example.ui.theme.SamEncryptedTeal
import com.example.ui.theme.SamGlassCard
import com.example.ui.theme.SamMonoFont
import com.example.viewmodel.SamChatViewModel
import com.example.viewmodel.SamUiState

@Composable
fun SettingsScreen(
    state: SamUiState,
    viewModel: SamChatViewModel
) {
    var showPinSetup by remember { mutableStateOf(false) }
    var showAdminPanel by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }

    val user = state.currentUser

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text(
                text = "Settings & Security",
                style = MaterialTheme.typography.headlineMedium,
                fontFamily = SamDisplayFont
            )
        }

        // Profile Card
        item {
            SamGlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        AvatarMonogram(name = user?.displayName ?: "S.A.M", size = 56.dp, isOnline = true)
                        Spacer(modifier = Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(user?.displayName ?: "Member", style = MaterialTheme.typography.titleLarge)
                            Text("@${user?.username ?: "member"} • ${user?.role?.name}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                            Text(user?.email ?: "", style = MaterialTheme.typography.bodySmall, fontFamily = SamMonoFont, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Key, contentDescription = null, tint = SamEncryptedTeal, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Column {
                            Text("Device Identity Fingerprint", style = MaterialTheme.typography.labelMedium)
                            Text(
                                text = state.cryptoIdentity?.fingerprint ?: "Not generated",
                                fontFamily = SamMonoFont,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        // Admin Panel Entry (role-gated)
        if (user?.role == UserRole.ADMIN) {
            item {
                SamGlassCard(
                    onClick = { showAdminPanel = true },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("open_admin_panel_button")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.AdminPanelSettings, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(modifier = Modifier.width(12.dp))
                            Column {
                                Text("Administrator Panel", style = MaterialTheme.typography.titleMedium)
                                Text("Approve members, issue/revoke invites, audit security", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }

        // Theme & App Lock
        item {
            SamGlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Appearance & App Lock", style = MaterialTheme.typography.titleMedium)

                    ToggleRow(
                        icon = Icons.Default.DarkMode,
                        title = "Dark Navy Theme (Default)",
                        subtitle = "Switch between dark navy and light arctic slate",
                        checked = state.isDarkTheme,
                        onCheckedChange = { viewModel.setDarkTheme(it) },
                        tag = "dark_theme_switch"
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Default.PhonelinkLock, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(modifier = Modifier.width(12.dp))
                            Column {
                                Text("PIN / Password App Lock", style = MaterialTheme.typography.bodyLarge)
                                Text(
                                    text = "Mode: ${state.appLockConfig.mode.name} (PBKDF2 hashed)",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        OutlinedButton(
                            onClick = { showPinSetup = true },
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("configure_app_lock_button")
                        ) {
                            Text("Configure")
                        }
                    }

                    if (state.appLockConfig.mode != AppLockMode.NONE) {
                        ToggleRow(
                            icon = Icons.Default.Fingerprint,
                            title = "Biometric Unlock",
                            subtitle = "Use Android fingerprint / face authentication",
                            checked = state.appLockConfig.biometricEnabled,
                            onCheckedChange = { viewModel.updateSecuritySettings(biometricEnabled = it) },
                            tag = "biometric_switch"
                        )
                        Button(
                            onClick = { viewModel.lockAppNow() },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("lock_now_button")
                        ) {
                            Icon(Icons.Default.Lock, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Lock App Now")
                        }
                    }

                    ToggleRow(
                        icon = Icons.Default.NotificationsOff,
                        title = "Hide Message Previews in Notifications",
                        subtitle = "Redacts sender text in FCM wakeups",
                        checked = state.appLockConfig.hideNotificationPreview,
                        onCheckedChange = { viewModel.updateSecuritySettings(hideNotificationPreview = it) },
                        tag = "hide_notif_switch"
                    )

                    ToggleRow(
                        icon = Icons.Default.VisibilityOff,
                        title = "Screen Privacy (FLAG_SECURE)",
                        subtitle = "Blocks screenshots & remote display streaming when enabled",
                        checked = state.appLockConfig.screenPrivacyEnabled,
                        onCheckedChange = { viewModel.updateSecuritySettings(screenPrivacyEnabled = it) },
                        tag = "screen_privacy_switch"
                    )
                }
            }
        }

        // Active Devices
        item {
            SamGlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Devices, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(modifier = Modifier.width(10.dp))
                        Text("Active Devices (${state.devices.size})", style = MaterialTheme.typography.titleMedium)
                    }
                    state.devices.forEach { dev ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(dev.deviceName, style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    text = "${dev.platform} • ${dev.lastActiveLabel}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (!dev.isCurrent) {
                                TextButton(onClick = { viewModel.revokeOtherDevice(dev.id) }) {
                                    Text("Revoke", color = MaterialTheme.colorScheme.error)
                                }
                            } else {
                                Text("This device", style = MaterialTheme.typography.labelSmall, color = SamEncryptedTeal)
                            }
                        }
                    }
                }
            }
        }

        // Account Actions
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedButton(
                    onClick = { viewModel.logout(wipeKeys = false) },
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp)
                        .testTag("logout_button")
                ) {
                    Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Sign Out")
                }
                Button(
                    onClick = { showDeleteConfirm = true },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp)
                        .testTag("delete_account_button")
                ) {
                    Icon(Icons.Default.DeleteForever, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Wipe & Delete")
                }
            }
        }
    }

    if (showPinSetup) {
        AppLockSetupDialog(
            currentMode = state.appLockConfig.mode,
            onDismiss = { showPinSetup = false },
            onSave = { mode, secret ->
                viewModel.configureAppLock(mode, secret)
                showPinSetup = false
            }
        )
    }

    if (showAdminPanel) {
        AdminPanelDialog(
            state = state,
            viewModel = viewModel,
            onDismiss = { showAdminPanel = false }
        )
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("Delete Account & Wipe Keys?") },
            text = { Text("This deletes your local Android Keystore-wrapped private keys and clears your session permanently.") },
            confirmButton = {
                Button(
                    onClick = {
                        showDeleteConfirm = false
                        viewModel.logout(wipeKeys = true)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Confirm Wipe")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun ToggleRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    tag: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Spacer(modifier = Modifier.width(12.dp))
            Column {
                Text(title, style = MaterialTheme.typography.bodyLarge)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(tag)
        )
    }
}

@Composable
private fun AppLockSetupDialog(
    currentMode: AppLockMode,
    onDismiss: () -> Unit,
    onSave: (AppLockMode, String?) -> Unit
) {
    var selectedMode by remember { mutableStateOf(if (currentMode == AppLockMode.NONE) AppLockMode.PIN_4 else currentMode) }
    var secretInput by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Configure App Lock") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(
                        AppLockMode.PIN_4 to "4-PIN",
                        AppLockMode.PIN_6 to "6-PIN",
                        AppLockMode.PASSWORD to "Pass",
                        AppLockMode.NONE to "Off"
                    ).forEach { (mode, label) ->
                        FilterChip(
                            selected = selectedMode == mode,
                            onClick = { selectedMode = mode; secretInput = ""; errorMsg = null },
                            label = { Text(label) }
                        )
                    }
                }
                if (selectedMode != AppLockMode.NONE) {
                    OutlinedTextField(
                        value = secretInput,
                        onValueChange = {
                            secretInput = if (selectedMode == AppLockMode.PASSWORD) it
                            else it.filter { ch -> ch.isDigit() }.take(if (selectedMode == AppLockMode.PIN_4) 4 else 6)
                            errorMsg = null
                        },
                        label = {
                            Text(
                                when (selectedMode) {
                                    AppLockMode.PIN_4 -> "Enter 4-Digit PIN"
                                    AppLockMode.PIN_6 -> "Enter 6-Digit PIN"
                                    else -> "Enter Password (min 6 chars)"
                                }
                            )
                        },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(
                            keyboardType = if (selectedMode == AppLockMode.PASSWORD) KeyboardType.Password else KeyboardType.NumberPassword
                        ),
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("setup_lock_secret_input")
                    )
                }
                errorMsg?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val valid = when (selectedMode) {
                        AppLockMode.NONE -> true
                        AppLockMode.PIN_4 -> secretInput.length == 4
                        AppLockMode.PIN_6 -> secretInput.length == 6
                        AppLockMode.PASSWORD -> secretInput.length >= 6
                    }
                    if (!valid) {
                        errorMsg = "Please complete the required PIN/password length."
                    } else {
                        onSave(selectedMode, secretInput.ifBlank { null })
                    }
                },
                modifier = Modifier.testTag("save_app_lock_button")
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun AdminPanelDialog(
    state: SamUiState,
    viewModel: SamChatViewModel,
    onDismiss: () -> Unit
) {
    var tabIndex by remember { mutableIntStateOf(0) }
    var targetEmailInput by remember { mutableStateOf("") }
    var allowEmailInput by remember { mutableStateOf("") }
    var allowNoteInput by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Administrator Panel") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Server-enforced admin controls. Private E2EE messages remain unreadable to administrators.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                TabRow(selectedTabIndex = tabIndex) {
                    Tab(selected = tabIndex == 0, onClick = { tabIndex = 0 }, text = { Text("Accounts") })
                    Tab(selected = tabIndex == 1, onClick = { tabIndex = 1 }, text = { Text("Invites") })
                    Tab(selected = tabIndex == 2, onClick = { tabIndex = 2 }, text = { Text("Audit") })
                }

                when (tabIndex) {
                    0 -> {
                        state.managedAccounts.forEach { acc ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("${acc.displayName} (@${acc.username})", style = MaterialTheme.typography.bodyMedium)
                                    Text("${acc.emailMasked} • ${acc.status.name}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                                }
                                IconButton(onClick = { viewModel.updateAccountApproval(acc.id, ApprovalStatus.APPROVED) }) {
                                    Icon(Icons.Default.Check, contentDescription = "Approve", tint = SamEncryptedTeal)
                                }
                                IconButton(onClick = { viewModel.updateAccountApproval(acc.id, ApprovalStatus.SUSPENDED) }) {
                                    Icon(Icons.Default.Close, contentDescription = "Suspend", tint = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                    }
                    1 -> {
                        OutlinedTextField(
                            value = targetEmailInput,
                            onValueChange = { targetEmailInput = it },
                            label = { Text("Optional Target Email (name@domain.com)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("admin_target_email_input")
                        )
                        Button(
                            onClick = {
                                viewModel.generateInvitationCode(targetEmailInput)
                                targetEmailInput = ""
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("admin_generate_invite_button")
                        ) {
                            Text("Generate Hashed Invite Code")
                        }
                        state.invitations.forEach { inv ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(inv.codePreview, fontFamily = SamMonoFont, style = MaterialTheme.typography.bodyMedium)
                                    val targetPart = inv.targetEmail?.let { " • $it" }.orEmpty()
                                    Text("${inv.status}$targetPart • SHA256:${inv.codeHashShort}", style = MaterialTheme.typography.bodySmall)
                                }
                                if (inv.status == "active") {
                                    TextButton(onClick = { viewModel.revokeInvitation(inv.id) }) {
                                        Text("Revoke", color = MaterialTheme.colorScheme.error)
                                    }
                                }
                            }
                        }
                        HorizontalDivider()
                        Text("Approved Emails Allowlist", style = MaterialTheme.typography.labelMedium)
                        OutlinedTextField(
                            value = allowEmailInput,
                            onValueChange = { allowEmailInput = it },
                            label = { Text("Email Address") },
                            placeholder = { Text("member@company.com") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("admin_allow_email_input")
                        )
                        OutlinedTextField(
                            value = allowNoteInput,
                            onValueChange = { allowNoteInput = it },
                            label = { Text("Note") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedButton(
                            onClick = {
                                viewModel.addApprovedEmail(allowEmailInput, allowNoteInput)
                                allowEmailInput = ""
                                allowNoteInput = ""
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("admin_add_approved_email_button")
                        ) {
                            Text("Add Approved Email")
                        }
                        state.approvedEmails.forEach { entry ->
                            Text("• ${entry.email} (${entry.note})", style = MaterialTheme.typography.bodySmall, fontFamily = SamMonoFont)
                        }
                    }
                    2 -> {
                        state.securityEvents.forEach { ev ->
                            Column(modifier = Modifier.fillMaxWidth()) {
                                Text(ev.eventType, fontFamily = SamMonoFont, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                                Text("${ev.summary} • ${ev.timestampLabel}", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}
