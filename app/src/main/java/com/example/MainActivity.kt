package com.example

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Contacts
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.Contacts
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ui.screens.ActiveCallOverlay
import com.example.ui.screens.AppLockScreen
import com.example.ui.screens.AuthFlowRoot
import com.example.ui.screens.CallsScreen
import com.example.ui.screens.ChatThreadScreen
import com.example.ui.screens.ChatsListScreen
import com.example.ui.screens.ContactsScreen
import com.example.ui.screens.GroupsScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.SamChatTheme
import com.example.ui.theme.SamGradientBackdrop
import com.example.viewmodel.SamChatViewModel

private enum class SamTab(
    val route: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
) {
    CHATS("chats", "Chats", Icons.Filled.Forum, Icons.Outlined.Forum),
    CONTACTS("contacts", "Contacts", Icons.Filled.Contacts, Icons.Outlined.Contacts),
    CALLS("calls", "Calls", Icons.Filled.Call, Icons.Outlined.Call),
    GROUPS("groups", "Groups", Icons.Filled.Groups, Icons.Outlined.Groups),
    SETTINGS("settings", "Settings", Icons.Filled.Settings, Icons.Outlined.Settings)
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val viewModel: SamChatViewModel = viewModel()
            val state by viewModel.uiState.collectAsStateWithLifecycle()

            LaunchedEffect(state.appLockConfig.screenPrivacyEnabled) {
                if (state.appLockConfig.screenPrivacyEnabled) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                }
            }

            SamChatTheme(darkTheme = state.isDarkTheme) {
                SamChatAppRoot(viewModel = viewModel, state = state)
            }
        }
    }
}

@Composable
private fun SamChatAppRoot(
    viewModel: SamChatViewModel,
    state: com.example.viewmodel.SamUiState
) {
    val snackbarHostState = remember { SnackbarHostState() }
    var currentTab by rememberSaveable { mutableStateOf(SamTab.CHATS) }
    var openConversationId by rememberSaveable { mutableStateOf<String?>(null) }

    LaunchedEffect(state.toastMessage) {
        val msg = state.toastMessage
        if (msg != null) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearToast()
        }
    }

    LaunchedEffect(state.isAuthenticated) {
        if (!state.isAuthenticated) {
            openConversationId = null
            currentTab = SamTab.CHATS
        }
    }

    when {
        !state.isAuthenticated -> {
            AuthFlowRoot(state = state, viewModel = viewModel)
        }
        state.isAppLocked -> {
            AppLockScreen(state = state, viewModel = viewModel)
        }
        state.activeCall != null -> {
            ActiveCallOverlay(call = state.activeCall, viewModel = viewModel)
        }
        openConversationId != null -> {
            SamGradientBackdrop(modifier = Modifier.fillMaxSize()) {
                ChatThreadScreen(
                    conversationId = openConversationId!!,
                    state = state,
                    viewModel = viewModel,
                    onBack = { openConversationId = null }
                )
            }
        }
        else -> {
            val totalUnread = remember(state.conversations) {
                state.conversations.sumOf { it.unreadCount }
            }
            val pendingRequests = state.friendRequests.count { it.incoming }

            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val useNavRail = maxWidth >= androidx.compose.ui.unit.Dp(600f)
                Scaffold(
                    contentWindowInsets = WindowInsets.safeDrawing,
                    snackbarHost = { SnackbarHost(snackbarHostState) },
                    containerColor = MaterialTheme.colorScheme.background,
                    bottomBar = {
                        if (!useNavRail) {
                            NavigationBar(
                                containerColor = MaterialTheme.colorScheme.surface
                            ) {
                                SamTab.entries.forEach { tab ->
                                    val badgeCount = when (tab) {
                                        SamTab.CHATS -> totalUnread
                                        SamTab.CONTACTS -> pendingRequests
                                        else -> 0
                                    }
                                    NavigationBarItem(
                                        selected = currentTab == tab,
                                        onClick = { currentTab = tab },
                                        modifier = Modifier.testTag("nav_tab_${tab.route}"),
                                        icon = {
                                            TabIconWithBadge(
                                                icon = if (currentTab == tab) tab.selectedIcon else tab.unselectedIcon,
                                                label = tab.label,
                                                badgeCount = badgeCount
                                            )
                                        },
                                        label = { Text(tab.label) }
                                    )
                                }
                            }
                        }
                    }
                ) { innerPadding ->
                    SamGradientBackdrop(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                    ) {
                        Row(modifier = Modifier.fillMaxSize()) {
                            if (useNavRail) {
                                NavigationRail(
                                    containerColor = MaterialTheme.colorScheme.surface
                                ) {
                                    SamTab.entries.forEach { tab ->
                                        val badgeCount = when (tab) {
                                            SamTab.CHATS -> totalUnread
                                            SamTab.CONTACTS -> pendingRequests
                                            else -> 0
                                        }
                                        NavigationRailItem(
                                            selected = currentTab == tab,
                                            onClick = { currentTab = tab },
                                            modifier = Modifier.testTag("rail_tab_${tab.route}"),
                                            icon = {
                                                TabIconWithBadge(
                                                    icon = if (currentTab == tab) tab.selectedIcon else tab.unselectedIcon,
                                                    label = tab.label,
                                                    badgeCount = badgeCount
                                                )
                                            },
                                            label = { Text(tab.label) }
                                        )
                                    }
                                }
                            }

                            Box(modifier = Modifier.weight(1f).fillMaxSize()) {
                                when (currentTab) {
                                    SamTab.CHATS -> ChatsListScreen(
                                        state = state,
                                        viewModel = viewModel,
                                        onOpenConversation = { id -> openConversationId = id }
                                    )
                                    SamTab.CONTACTS -> ContactsScreen(
                                        state = state,
                                        viewModel = viewModel,
                                        onOpenConversation = { id -> openConversationId = id }
                                    )
                                    SamTab.CALLS -> CallsScreen(
                                        state = state,
                                        viewModel = viewModel
                                    )
                                    SamTab.GROUPS -> GroupsScreen(
                                        state = state,
                                        viewModel = viewModel,
                                        onOpenConversation = { id -> openConversationId = id }
                                    )
                                    SamTab.SETTINGS -> SettingsScreen(
                                        state = state,
                                        viewModel = viewModel
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TabIconWithBadge(
    icon: ImageVector,
    label: String,
    badgeCount: Int
) {
    if (badgeCount > 0) {
        BadgedBox(
            badge = {
                Badge {
                    Text(badgeCount.toString())
                }
            }
        ) {
            Icon(icon, contentDescription = label)
        }
    } else {
        Icon(icon, contentDescription = label)
    }
}
