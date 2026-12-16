package com.example.ui.screens

import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.model.AppLockMode
import com.example.ui.theme.SamDisplayFont
import com.example.ui.theme.SamGlassCard
import com.example.ui.theme.SamGradientBackdrop
import com.example.viewmodel.SamChatViewModel
import com.example.viewmodel.SamUiState

@Composable
fun AppLockScreen(
    state: SamUiState,
    viewModel: SamChatViewModel
) {
    val context = LocalContext.current
    var entry by remember { mutableStateOf("") }
    val targetLen = when (state.appLockConfig.mode) {
        AppLockMode.PIN_4 -> 4
        AppLockMode.PIN_6 -> 6
        else -> 0
    }

    fun launchBiometric() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val prompt = BiometricPrompt.Builder(context)
                .setTitle("Unlock S.A.M CHAT")
                .setSubtitle("Verify your identity to decrypt messages")
                .setNegativeButton("Use Passcode", ContextCompat.getMainExecutor(context)) { _, _ -> }
                .build()
            prompt.authenticate(
                CancellationSignal(),
                ContextCompat.getMainExecutor(context),
                object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) {
                        viewModel.unlockViaBiometricSuccess()
                    }
                }
            )
        }
    }

    SamGradientBackdrop(
        modifier = Modifier
            .fillMaxSize()
            .safeDrawingPadding()
    ) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(
                modifier = Modifier
                    .widthIn(max = 420.dp)
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                Surface(
                    modifier = Modifier.size(68.dp),
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f))
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Default.Lock,
                            contentDescription = "S.A.M CHAT locked",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(30.dp)
                        )
                    }
                }

                Text(
                    text = "S.A.M CHAT Locked",
                    style = MaterialTheme.typography.headlineSmall,
                    fontFamily = SamDisplayFont
                )

                if (state.appLockConfig.mode == AppLockMode.PASSWORD) {
                    SamGlassCard(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            OutlinedTextField(
                                value = entry,
                                onValueChange = { entry = it },
                                label = { Text("App Lock Password") },
                                visualTransformation = PasswordVisualTransformation(),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("app_lock_password_input")
                            )
                            Button(
                                onClick = { viewModel.unlockWithPasscode(entry) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(50.dp)
                                    .testTag("unlock_password_button")
                            ) {
                                Text("Unlock")
                            }
                        }
                    }
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        repeat(targetLen) { index ->
                            val filled = index < entry.length
                            Surface(
                                modifier = Modifier.size(16.dp),
                                shape = CircleShape,
                                color = if (filled) MaterialTheme.colorScheme.primary else ColorDotEmpty(
                                    MaterialTheme.colorScheme.surfaceContainerHigh
                                ),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                            ) {}
                        }
                    }

                    val rows = listOf(
                        listOf("1", "2", "3"),
                        listOf("4", "5", "6"),
                        listOf("7", "8", "9"),
                        listOf("BIO", "0", "DEL")
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        rows.forEach { row ->
                            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                row.forEach { key ->
                                    when (key) {
                                        "BIO" -> {
                                            if (state.appLockConfig.biometricEnabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                                                KeypadButton(
                                                    onClick = { launchBiometric() },
                                                    tag = "biometric_unlock_button"
                                                ) {
                                                    Icon(Icons.Default.Fingerprint, contentDescription = "Biometric unlock")
                                                }
                                            } else {
                                                Spacer(modifier = Modifier.size(70.dp))
                                            }
                                        }
                                        "DEL" -> {
                                            KeypadButton(
                                                onClick = { if (entry.isNotEmpty()) entry = entry.dropLast(1) },
                                                tag = "pin_backspace_button"
                                            ) {
                                                Icon(Icons.AutoMirrored.Filled.Backspace, contentDescription = "Backspace")
                                            }
                                        }
                                        else -> {
                                            KeypadButton(
                                                onClick = {
                                                    if (entry.length < targetLen) {
                                                        val next = entry + key
                                                        entry = next
                                                        if (next.length == targetLen) {
                                                            viewModel.unlockWithPasscode(next)
                                                            entry = ""
                                                        }
                                                    }
                                                },
                                                tag = "pin_digit_$key"
                                            ) {
                                                Text(key, style = MaterialTheme.typography.headlineSmall)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                state.lockError?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }

                if (state.appLockConfig.biometricEnabled &&
                    state.appLockConfig.mode == AppLockMode.PASSWORD &&
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
                ) {
                    OutlinedButton(
                        onClick = { launchBiometric() },
                        modifier = Modifier.height(48.dp)
                    ) {
                        Icon(Icons.Default.Fingerprint, contentDescription = null)
                        Spacer(modifier = Modifier.size(8.dp))
                        Text("Unlock with Biometrics")
                    }
                }
            }
        }
    }
}

@Composable
private fun ColorDotEmpty(color: androidx.compose.ui.graphics.Color) = color

@Composable
private fun KeypadButton(
    onClick: () -> Unit,
    tag: String,
    content: @Composable () -> Unit
) {
    Surface(
        onClick = onClick,
        modifier = Modifier
            .size(70.dp)
            .testTag(tag),
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
    ) {
        Box(contentAlignment = Alignment.Center) {
            content()
        }
    }
}
