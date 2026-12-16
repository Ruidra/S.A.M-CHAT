package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.CloudQueue
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.auth.PhoneOtpAuthService
import com.example.model.AuthStep
import com.example.model.SupportedCountryCodes
import com.example.ui.theme.EncryptedStatusPill
import com.example.ui.theme.SamDisplayFont
import com.example.ui.theme.SamEncryptedTeal
import com.example.ui.theme.SamGlassCard
import com.example.ui.theme.SamGradientBackdrop
import com.example.ui.theme.SamMonoFont
import com.example.ui.theme.SamStatusBanner
import com.example.ui.theme.SamWarningAmber
import com.example.viewmodel.SamChatViewModel
import com.example.viewmodel.SamUiState

@Composable
fun AuthFlowRoot(
    state: SamUiState,
    viewModel: SamChatViewModel
) {
    if (state.authStep != AuthStep.WELCOME) {
        BackHandler {
            val prev = when (state.authStep) {
                AuthStep.PHONE_INPUT -> AuthStep.WELCOME
                AuthStep.OTP_VERIFY -> AuthStep.PHONE_INPUT
                AuthStep.INVITE_OR_APPROVAL -> AuthStep.OTP_VERIFY
                AuthStep.PROFILE_SETUP -> AuthStep.INVITE_OR_APPROVAL
                AuthStep.KEY_GENERATION -> AuthStep.PROFILE_SETUP
                AuthStep.WELCOME -> AuthStep.WELCOME
            }
            viewModel.setAuthStep(prev)
        }
    }

    SamGradientBackdrop(
        modifier = Modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .imePadding()
    ) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 560.dp)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                when (state.authStep) {
                    AuthStep.WELCOME -> WelcomeStep(state, viewModel)
                    AuthStep.PHONE_INPUT -> PhoneInputStep(state, viewModel)
                    AuthStep.OTP_VERIFY -> OtpVerifyStep(state, viewModel)
                    AuthStep.INVITE_OR_APPROVAL -> InviteCheckStep(state, viewModel)
                    AuthStep.PROFILE_SETUP -> ProfileSetupStep(state, viewModel)
                    AuthStep.KEY_GENERATION -> KeyGenerationStep(state)
                }
            }
        }
    }
}

@Composable
private fun WelcomeStep(state: SamUiState, viewModel: SamChatViewModel) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .height(210.dp),
        shape = MaterialTheme.shapes.large,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
    ) {
        Box {
            Image(
                painter = painterResource(id = R.drawable.img_welcome_hero_1797431741143),
                contentDescription = "S.A.M CHAT encrypted network visual",
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color.Transparent,
                                MaterialTheme.colorScheme.background.copy(alpha = 0.92f)
                            )
                        )
                    )
            )
            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(18.dp)
            ) {
                EncryptedStatusPill(
                    label = "INVITE-ONLY • ECDH-P256 + KEYSTORE",
                    verified = true
                )
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "S.A.M CHAT",
                    style = MaterialTheme.typography.displaySmall,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = "Private encrypted messaging and WebRTC calling for trusted circles.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }

    SamGlassCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = "Infrastructure & Security Status",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            InfraRow(
                label = "Supabase Auth, RLS & Realtime",
                ready = state.infrastructure.supabaseConfigured,
                detail = if (state.infrastructure.supabaseConfigured) "Configured" else "Needs SUPABASE_URL & SUPABASE_ANON_KEY"
            )
            InfraRow(
                label = "Build Verification Mode",
                ready = !state.infrastructure.isDevelopmentBuild || state.infrastructure.supabaseConfigured,
                detail = if (state.infrastructure.isDevelopmentBuild) {
                    "Development Build (Local Dev OTP available)"
                } else {
                    "Production Build (Real SMS OTP enforced)"
                }
            )
            InfraRow(
                label = "WebRTC Direct P2P (STUN)",
                ready = true,
                detail = "${state.infrastructure.stunServerUrl} (Best-effort P2P; no TURN required)"
            )
            InfraRow(
                label = "Android Hardware Keystore",
                ready = state.infrastructure.keystoreBacked,
                detail = if (state.infrastructure.keystoreBacked) "Active on device" else "Software fallback"
            )
        }
    }

    if (state.infrastructure.isDevelopmentBuild) {
        SamGlassCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        Icon(
                            imageVector = Icons.Default.Security,
                            contentDescription = null,
                            tint = if (state.devPhoneOtpMode) SamEncryptedTeal else MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Column {
                            Text(
                                text = "Dev Mode (No-SMS Test OTP)",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = if (state.devPhoneOtpMode) {
                                    "ACTIVE • Test code: ${PhoneOtpAuthService.DEV_TEST_OTP_CODE}"
                                } else {
                                    "OFF • Uses real Supabase SMS OTP"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = SamMonoFont,
                                color = if (state.devPhoneOtpMode) SamEncryptedTeal else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Switch(
                        checked = state.devPhoneOtpMode,
                        onCheckedChange = { viewModel.setDevPhoneOtpMode(it) },
                        modifier = Modifier.testTag("dev_mode_otp_switch")
                    )
                }
                Text(
                    text = "For development builds without a paid SMS provider. Never sends real SMS and is compiled out of production builds. Fixed dev OTP: ${PhoneOtpAuthService.DEV_TEST_OTP_CODE}.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }

    if (!state.infrastructure.supabaseConfigured && !(state.devPhoneOtpMode && state.infrastructure.isDevelopmentBuild)) {
        SamStatusBanner(
            title = "Real SMS Requires Supabase + SMS Provider",
            description = if (state.infrastructure.isDevelopmentBuild) {
                "Configure SUPABASE_URL, SUPABASE_ANON_KEY, and an SMS provider for live SMS OTP, or toggle Dev Mode above to test phone verification locally."
            } else {
                "Real SMS OTP requires SUPABASE_URL, SUPABASE_ANON_KEY, and an active SMS provider configured in Supabase Auth."
            },
            accentColor = SamWarningAmber,
            icon = Icons.Default.CloudOff
        )
    }

    Button(
        onClick = { viewModel.setAuthStep(AuthStep.PHONE_INPUT) },
        modifier = Modifier
            .fillMaxWidth()
            .height(54.dp)
            .testTag("start_registration_button"),
        shape = MaterialTheme.shapes.medium
    ) {
        Icon(Icons.Default.Phone, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = if (state.devPhoneOtpMode && state.infrastructure.isDevelopmentBuild) {
                "Register / Sign In with Phone (Dev Mode)"
            } else {
                "Register / Sign In with Phone"
            },
            style = MaterialTheme.typography.labelLarge
        )
    }

    if (state.infrastructure.isDevelopmentBuild) {
        SamGlassCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.Security,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Instant Dev Sandbox (Skip Registration)",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Text(
                    text = "Launches a local workspace with real ECDH-P256 + AES-256-GCM encryption, Keystore wrapping, App Lock PIN, WebRTC UI preview, and Admin Panel.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = { viewModel.enterDevTestMode(asAdmin = true) },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("dev_mode_admin_button"),
                        shape = MaterialTheme.shapes.small
                    ) {
                        Icon(Icons.Default.AdminPanelSettings, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Admin Sandbox")
                    }
                    OutlinedButton(
                        onClick = { viewModel.enterDevTestMode(asAdmin = false) },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("dev_mode_member_button"),
                        shape = MaterialTheme.shapes.small
                    ) {
                        Icon(Icons.Default.Person, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Member Sandbox")
                    }
                }
            }
        }
    }
}

@Composable
private fun InfraRow(label: String, ready: Boolean, detail: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
            Icon(
                imageVector = if (ready) Icons.Default.CheckCircle else Icons.Default.CloudQueue,
                contentDescription = null,
                tint = if (ready) SamEncryptedTeal else SamWarningAmber,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Column {
                Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
                Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun AuthStepHeader(stepNumber: Int, title: String, subtitle: String, onBack: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack, modifier = Modifier.testTag("auth_back_button")) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
            }
            Text(
                text = "STEP $stepNumber OF 5",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary
            )
        }
        Text(title, style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.onBackground)
        Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun PhoneInputStep(state: SamUiState, viewModel: SamChatViewModel) {
    var countryMenuOpen by remember { mutableStateOf(false) }
    val devModeActive = state.devPhoneOtpMode && state.infrastructure.isDevelopmentBuild

    AuthStepHeader(
        stepNumber = 1,
        title = "Phone Verification",
        subtitle = "Bangladesh (+880) and international numbers supported. Registration requires admin approval or an invite code.",
        onBack = { viewModel.setAuthStep(AuthStep.WELCOME) }
    )

    if (devModeActive) {
        SamStatusBanner(
            title = "Development Mode Active (No SMS Sent)",
            description = "Supabase SMS is bypassed in this development build. Continuing will verify locally using documented test code ${PhoneOtpAuthService.DEV_TEST_OTP_CODE}.",
            accentColor = SamEncryptedTeal,
            icon = Icons.Default.Security
        )
    }

    SamGlassCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Box {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .clickable { countryMenuOpen = true }
                        .testTag("country_selector"),
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "${state.selectedCountry.name} (${state.selectedCountry.dialCode})",
                            style = MaterialTheme.typography.bodyLarge
                        )
                        Icon(Icons.Default.ArrowDropDown, contentDescription = "Select country")
                    }
                }
                DropdownMenu(
                    expanded = countryMenuOpen,
                    onDismissRequest = { countryMenuOpen = false }
                ) {
                    SupportedCountryCodes.forEach { country ->
                        DropdownMenuItem(
                            text = { Text("${country.name} (${country.dialCode})") },
                            onClick = {
                                viewModel.selectCountry(country)
                                countryMenuOpen = false
                            }
                        )
                    }
                }
            }

            OutlinedTextField(
                value = state.phoneInput,
                onValueChange = { viewModel.updatePhoneInput(it) },
                label = { Text("Phone Number") },
                prefix = {
                    Text(
                        text = "${state.selectedCountry.dialCode} ",
                        fontFamily = SamMonoFont,
                        color = MaterialTheme.colorScheme.primary
                    )
                },
                placeholder = { Text("1712345678") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("phone_number_input")
            )

            state.authError?.let { err ->
                Text(err, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }

            state.smsUnavailableReason?.let { explanation ->
                SamStatusBanner(
                    title = "Real SMS Authentication Unavailable",
                    description = explanation,
                    accentColor = SamWarningAmber,
                    icon = Icons.Default.CloudOff
                )
                if (state.infrastructure.isDevelopmentBuild) {
                    OutlinedButton(
                        onClick = { viewModel.setDevPhoneOtpMode(true) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("switch_to_dev_otp_button")
                    ) {
                        Icon(Icons.Default.Security, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Switch to Dev Mode (Code: ${PhoneOtpAuthService.DEV_TEST_OTP_CODE})")
                    }
                }
            }

            Button(
                onClick = { viewModel.requestOtp() },
                enabled = !state.authLoading && (devModeActive || state.otpCooldownSeconds == 0),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("request_otp_button"),
                shape = MaterialTheme.shapes.medium
            ) {
                if (state.authLoading) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                } else {
                    Text(
                        when {
                            devModeActive -> "Continue to Dev OTP (No SMS)"
                            state.otpCooldownSeconds > 0 -> "Resend in ${state.otpCooldownSeconds}s"
                            else -> "Request SMS OTP"
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun OtpVerifyStep(state: SamUiState, viewModel: SamChatViewModel) {
    val devModeActive = state.devPhoneOtpMode && state.infrastructure.isDevelopmentBuild
    val fullPhone = "${state.selectedCountry.dialCode}${state.phoneInput}"

    AuthStepHeader(
        stepNumber = 2,
        title = if (devModeActive) "Verify Dev Test Code" else "Verify SMS OTP",
        subtitle = if (devModeActive) {
            "Development Mode for $fullPhone. No SMS was sent — enter documented test code ${PhoneOtpAuthService.DEV_TEST_OTP_CODE}."
        } else {
            "Enter the 6-digit SMS code sent via Supabase Auth to $fullPhone."
        },
        onBack = { viewModel.setAuthStep(AuthStep.PHONE_INPUT) }
    )

    if (devModeActive) {
        SamStatusBanner(
            title = "Development Mode • Test Code: ${PhoneOtpAuthService.DEV_TEST_OTP_CODE}",
            description = "No SMS was transmitted. Enter ${PhoneOtpAuthService.DEV_TEST_OTP_CODE} below to verify locally. Disabled in production builds.",
            accentColor = SamEncryptedTeal,
            icon = Icons.Default.Security
        )
    }

    SamGlassCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(
                value = state.otpInput,
                onValueChange = { viewModel.updateOtpInput(it) },
                label = { Text(if (devModeActive) "Dev Test Code (${PhoneOtpAuthService.DEV_TEST_OTP_CODE})" else "6-Digit SMS OTP Code") },
                placeholder = { Text(if (devModeActive) PhoneOtpAuthService.DEV_TEST_OTP_CODE else "000000") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                textStyle = MaterialTheme.typography.headlineSmall.copy(fontFamily = SamMonoFont),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("otp_code_input")
            )

            state.authError?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }

            Button(
                onClick = { viewModel.verifyOtp() },
                enabled = !state.authLoading,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("verify_otp_button")
            ) {
                if (state.authLoading) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                } else {
                    Text(if (devModeActive) "Verify Dev Test Code" else "Verify SMS Code")
                }
            }

            if (devModeActive) {
                TextButton(
                    onClick = {
                        viewModel.setDevPhoneOtpMode(false)
                        viewModel.setAuthStep(AuthStep.PHONE_INPUT)
                    },
                    modifier = Modifier.align(Alignment.CenterHorizontally)
                ) {
                    Text("Switch to Production SMS Mode")
                }
            } else {
                TextButton(
                    onClick = { viewModel.requestOtp() },
                    enabled = state.otpCooldownSeconds == 0,
                    modifier = Modifier.align(Alignment.CenterHorizontally)
                ) {
                    Text(
                        if (state.otpCooldownSeconds > 0) "Resend available in ${state.otpCooldownSeconds}s"
                        else "Resend SMS OTP"
                    )
                }
            }
        }
    }
}

@Composable
private fun InviteCheckStep(state: SamUiState, viewModel: SamChatViewModel) {
    val devModeActive = state.devPhoneOtpMode && state.infrastructure.isDevelopmentBuild

    AuthStepHeader(
        stepNumber = 3,
        title = "Invitation Authorization",
        subtitle = "S.A.M CHAT is strictly invite-only. Enter your invitation code or verify your pre-approved phone number.",
        onBack = { viewModel.setAuthStep(AuthStep.OTP_VERIFY) }
    )

    if (devModeActive) {
        SamStatusBanner(
            title = "Dev Mode Invite Code: ${PhoneOtpAuthService.DEV_TEST_INVITE_CODE}",
            description = "Local development build check: enter ${PhoneOtpAuthService.DEV_TEST_INVITE_CODE} below to continue without a live Supabase Edge Function.",
            accentColor = SamEncryptedTeal,
            icon = Icons.Default.Security
        )
    }

    SamGlassCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(
                value = state.inviteCodeInput,
                onValueChange = { viewModel.updateInviteCodeInput(it) },
                label = { Text("Invitation Code") },
                placeholder = { Text(if (devModeActive) PhoneOtpAuthService.DEV_TEST_INVITE_CODE else "SAM-XXXX-XXXX") },
                singleLine = true,
                textStyle = MaterialTheme.typography.titleMedium.copy(fontFamily = SamMonoFont),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("invite_code_input")
            )

            state.authError?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }

            Button(
                onClick = { viewModel.verifyInvitation() },
                enabled = !state.authLoading,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("verify_invite_button")
            ) {
                Icon(Icons.Default.VerifiedUser, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Verify Membership")
            }
        }
    }
}

@Composable
private fun ProfileSetupStep(state: SamUiState, viewModel: SamChatViewModel) {
    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        viewModel.updateAvatarUri(uri?.toString())
    }

    AuthStepHeader(
        stepNumber = 4,
        title = "Identity Profile",
        subtitle = "Choose a unique username for private friend discovery without exposing your phone number.",
        onBack = { viewModel.setAuthStep(AuthStep.INVITE_OR_APPROVAL) }
    )

    SamGlassCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                onClick = {
                    photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                },
                modifier = Modifier
                    .size(88.dp)
                    .testTag("avatar_picker_button"),
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primaryContainer,
                border = BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    if (state.avatarUriInput != null) {
                        AsyncImage(
                            model = state.avatarUriInput,
                            contentDescription = "Selected profile picture",
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(CircleShape),
                            contentScale = ContentScale.Crop
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Default.PhotoCamera,
                            contentDescription = "Choose profile photo",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(30.dp)
                        )
                    }
                }
            }

            OutlinedTextField(
                value = state.usernameInput,
                onValueChange = { viewModel.updateUsernameInput(it) },
                label = { Text("Unique Username") },
                prefix = { Text("@", color = MaterialTheme.colorScheme.primary) },
                placeholder = { Text("rahim_bd") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("username_input")
            )

            OutlinedTextField(
                value = state.displayNameInput,
                onValueChange = { viewModel.updateDisplayNameInput(it) },
                label = { Text("Display Name") },
                placeholder = { Text("Rahim Ahmed") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("display_name_input")
            )

            state.authError?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }

            Button(
                onClick = { viewModel.completeProfileAndGenerateKeys() },
                enabled = !state.authLoading,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("complete_profile_button"),
                colors = ButtonDefaults.buttonColors()
            ) {
                Icon(Icons.Default.Key, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Generate Device Keys & Enter")
            }
        }
    }
}

@Composable
private fun KeyGenerationStep(state: SamUiState) {
    Spacer(modifier = Modifier.height(48.dp))
    SamGlassCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            CircularProgressIndicator()
            Text(
                text = "Generating Device Encryption Identity",
                style = MaterialTheme.typography.titleLarge,
                fontFamily = SamDisplayFont
            )
            Text(
                text = "Creating ECDH-P256 keypair and wrapping private key in Android Keystore...",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            state.authError?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
        }
    }
}
