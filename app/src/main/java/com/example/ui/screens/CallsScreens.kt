package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CallMade
import androidx.compose.material.icons.automirrored.filled.CallReceived
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.VideocamOff
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.model.ActiveCallState
import com.example.model.CallStatus
import com.example.model.CallType
import com.example.model.IncomingCallOffer
import com.example.ui.theme.AvatarMonogram
import com.example.ui.theme.EncryptedStatusPill
import com.example.ui.theme.SamCallGreen
import com.example.ui.theme.SamCallRed
import com.example.ui.theme.SamDisplayFont
import com.example.ui.theme.SamEmptyState
import com.example.ui.theme.SamGlassCard
import com.example.ui.theme.SamGradientBackdrop
import com.example.ui.theme.SamMonoFont
import com.example.ui.theme.SamStatusBanner
import com.example.ui.theme.SamWarningAmber
import com.example.viewmodel.SamChatViewModel
import com.example.viewmodel.SamUiState
import org.webrtc.EglBase
import org.webrtc.RendererCommon
import org.webrtc.SurfaceViewRenderer
import org.webrtc.VideoTrack
import java.util.Locale

@Composable
fun CallsScreen(
    state: SamUiState,
    viewModel: SamChatViewModel
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Column {
                Text(
                    text = "Calls",
                    style = MaterialTheme.typography.headlineMedium,
                    fontFamily = SamDisplayFont
                )
                Text(
                    text = "STUN-Only WebRTC Voice & Video • DTLS-SRTP",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        item {
            SamStatusBanner(
                title = "STUN-Only Peer-to-Peer (${state.infrastructure.stunServerUrl})",
                description = if (state.infrastructure.supabaseConfigured) {
                    "Signaling runs over Supabase Realtime. Direct P2P calls work on most home/Wi-Fi networks, but are not guaranteed across symmetric NATs or strict carrier firewalls without a TURN relay."
                } else {
                    "Uses Google public STUN without TURN. Configure SUPABASE_URL & SUPABASE_ANON_KEY in Secrets to enable live offer/answer and ICE signaling."
                },
                accentColor = if (state.infrastructure.supabaseConfigured) SamCallGreen else SamWarningAmber,
                icon = Icons.Default.Security
            )
        }

        if (state.contacts.isNotEmpty()) {
            item {
                Text(
                    text = "Quick Call",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(state.contacts, key = { it.id }) { contact ->
                        SamGlassCard(modifier = Modifier.width(172.dp)) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                AvatarMonogram(name = contact.displayName, size = 46.dp, isOnline = contact.isOnline)
                                Text(contact.displayName, style = MaterialTheme.typography.titleSmall, maxLines = 1)
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    IconButton(
                                        onClick = { viewModel.startCall(contact.id, contact.displayName, CallType.VOICE) },
                                        modifier = Modifier.testTag("quick_voice_${contact.id}")
                                    ) {
                                        Icon(Icons.Default.Call, contentDescription = "Voice call ${contact.displayName}", tint = SamCallGreen)
                                    }
                                    IconButton(
                                        onClick = { viewModel.startCall(contact.id, contact.displayName, CallType.VIDEO) },
                                        modifier = Modifier.testTag("quick_video_${contact.id}")
                                    ) {
                                        Icon(Icons.Default.Videocam, contentDescription = "Video call ${contact.displayName}", tint = MaterialTheme.colorScheme.primary)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        item {
            Text(
                text = "Recent Calls",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        if (state.callHistory.isEmpty()) {
            item {
                SamEmptyState(
                    icon = Icons.Default.Call,
                    title = "No call history",
                    subtitle = "Start a voice or video call from any verified contact."
                )
            }
        } else {
            items(state.callHistory, key = { it.id }) { record ->
                val isFailed = record.status == CallStatus.MISSED ||
                    record.status == CallStatus.FAILED ||
                    record.status == CallStatus.TIMEOUT ||
                    record.status == CallStatus.REJECTED

                SamGlassCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AvatarMonogram(name = record.peerName, size = 44.dp)
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(record.peerName, style = MaterialTheme.typography.titleMedium)
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = if (record.isOutgoing) Icons.AutoMirrored.Filled.CallMade else Icons.AutoMirrored.Filled.CallReceived,
                                    contentDescription = null,
                                    tint = if (isFailed) SamCallRed else SamCallGreen,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = "${record.timestampLabel} • ${record.durationLabel}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (isFailed) SamCallRed else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        IconButton(
                            onClick = { viewModel.startCall(record.peerId, record.peerName, record.callType) }
                        ) {
                            Icon(
                                imageVector = if (record.callType == CallType.VIDEO) Icons.Default.Videocam else Icons.Default.Call,
                                contentDescription = "Call back ${record.peerName}",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun IncomingCallOverlay(
    offer: IncomingCallOffer,
    viewModel: SamChatViewModel
) {
    SamGradientBackdrop(
        modifier = Modifier
            .fillMaxSize()
            .safeDrawingPadding()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                EncryptedStatusPill(label = "INCOMING ${offer.callType.name} CALL • STUN P2P", verified = true)
                Spacer(modifier = Modifier.height(24.dp))
                AvatarMonogram(name = offer.callerName, size = 112.dp, isOnline = true)
                Text(offer.callerName, style = MaterialTheme.typography.headlineMedium, fontFamily = SamDisplayFont)
                Text(
                    text = "Incoming direct peer-to-peer WebRTC call",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Surface(
                        onClick = { viewModel.rejectIncomingCall() },
                        modifier = Modifier
                            .size(68.dp)
                            .testTag("reject_incoming_call"),
                        shape = CircleShape,
                        color = SamCallRed
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(Icons.Default.CallEnd, contentDescription = "Decline call", tint = Color.White, modifier = Modifier.size(30.dp))
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Text("Decline", style = MaterialTheme.typography.labelMedium)
                }

                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Surface(
                        onClick = { viewModel.acceptIncomingCall() },
                        modifier = Modifier
                            .size(68.dp)
                            .testTag("accept_incoming_call"),
                        shape = CircleShape,
                        color = SamCallGreen
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = if (offer.callType == CallType.VIDEO) Icons.Default.Videocam else Icons.Default.Call,
                                contentDescription = "Accept call",
                                tint = Color.White,
                                modifier = Modifier.size(30.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Text("Accept", style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

@Composable
fun ActiveCallOverlay(
    call: ActiveCallState,
    viewModel: SamChatViewModel
) {
    val context = LocalContext.current
    val localVideoTrack by viewModel.webRtcEngine.localVideoTrackFlow.collectAsStateWithLifecycle()
    val remoteVideoTrack by viewModel.webRtcEngine.remoteVideoTrackFlow.collectAsStateWithLifecycle()

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { }

    LaunchedEffect(call.callId) {
        val needed = buildList {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                add(Manifest.permission.RECORD_AUDIO)
            }
            if (call.callType == CallType.VIDEO &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED
            ) {
                add(Manifest.permission.CAMERA)
            }
        }
        if (needed.isNotEmpty()) {
            permissionLauncher.launch(needed.toTypedArray())
        }
    }

    val isFailureState = call.status == CallStatus.FAILED ||
        call.status == CallStatus.TIMEOUT ||
        call.status == CallStatus.REJECTED

    val mins = call.elapsedSeconds / 60
    val secs = call.elapsedSeconds % 60
    val statusLine = when (call.status) {
        CallStatus.RINGING -> "Ringing peer..."
        CallStatus.CONNECTING -> "Negotiating ICE (STUN)..."
        CallStatus.ACTIVE -> String.format(Locale.US, "%02d:%02d", mins, secs)
        CallStatus.TIMEOUT -> "Connection Timed Out"
        CallStatus.FAILED -> "P2P Connection Failed"
        CallStatus.REJECTED -> "Call Declined"
        else -> call.status.name
    }

    SamGradientBackdrop(
        modifier = Modifier
            .fillMaxSize()
            .safeDrawingPadding()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                EncryptedStatusPill(
                    label = if (call.status == CallStatus.ACTIVE) "CONNECTED • ${call.iceServerLabel}" else "STUN P2P • ${call.iceServerLabel}",
                    verified = call.status == CallStatus.ACTIVE
                )
                Spacer(modifier = Modifier.height(10.dp))
                AvatarMonogram(name = call.peerName, size = 88.dp, isOnline = call.status == CallStatus.ACTIVE)
                Text(call.peerName, style = MaterialTheme.typography.headlineMedium, fontFamily = SamDisplayFont)
                Text(
                    text = statusLine,
                    style = MaterialTheme.typography.titleLarge,
                    fontFamily = SamMonoFont,
                    color = if (isFailureState) SamCallRed else MaterialTheme.colorScheme.primary
                )
                Text(
                    text = call.statusDetail,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }

            if (isFailureState) {
                SamGlassCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            imageVector = Icons.Default.ErrorOutline,
                            contentDescription = null,
                            tint = SamCallRed,
                            modifier = Modifier.size(34.dp)
                        )
                        Text(
                            text = "Direct Peer-to-Peer Connection Unavailable",
                            style = MaterialTheme.typography.titleMedium,
                            textAlign = TextAlign.Center
                        )
                        Text(
                            text = call.failureReason
                                ?: "Unable to establish a direct connection with ${call.peerName} using STUN.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Button(
                                onClick = { viewModel.retryActiveCall() },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("retry_call_button")
                            ) {
                                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Retry Call")
                            }
                            OutlinedButton(
                                onClick = { viewModel.endActiveCall() },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("close_failed_call_button")
                            ) {
                                Text("Close")
                            }
                        }
                    }
                }
            } else if (call.callType == CallType.VIDEO) {
                SamGlassCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(220.dp)
                ) {
                    Box(modifier = Modifier.fillMaxSize()) {
                        val remoteTrack = remoteVideoTrack
                        val localTrack = localVideoTrack
                        if (remoteTrack != null) {
                            WebRtcVideoRenderer(
                                videoTrack = remoteTrack,
                                eglContext = viewModel.webRtcEngine.eglContext,
                                mirror = false,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Text(
                                    text = if (call.status == CallStatus.ACTIVE) "Remote video stream active" else "Waiting for peer video...",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        if (localTrack != null && call.isCameraEnabled) {
                            Surface(
                                modifier = Modifier
                                    .size(width = 92.dp, height = 132.dp)
                                    .align(Alignment.BottomEnd)
                                    .padding(10.dp),
                                shape = MaterialTheme.shapes.small,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary)
                            ) {
                                WebRtcVideoRenderer(
                                    videoTrack = localTrack,
                                    eglContext = viewModel.webRtcEngine.eglContext,
                                    mirror = call.isFrontCamera,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .clip(MaterialTheme.shapes.small)
                                )
                            }
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                CallControlCircle(
                    active = call.isMuted,
                    label = if (call.isMuted) "Unmute" else "Mute",
                    onClick = { viewModel.toggleCallMute() },
                    tag = "call_mute_button"
                ) {
                    Icon(if (call.isMuted) Icons.Default.MicOff else Icons.Default.Mic, contentDescription = "Toggle mute")
                }

                CallControlCircle(
                    active = call.isSpeakerOn,
                    label = "Speaker",
                    onClick = { viewModel.toggleCallSpeaker() },
                    tag = "call_speaker_button"
                ) {
                    Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = "Toggle speaker")
                }

                if (call.callType == CallType.VIDEO) {
                    CallControlCircle(
                        active = !call.isCameraEnabled,
                        label = "Camera",
                        onClick = { viewModel.toggleCallCamera() },
                        tag = "call_camera_button"
                    ) {
                        Icon(
                            if (call.isCameraEnabled) Icons.Default.Videocam else Icons.Default.VideocamOff,
                            contentDescription = "Toggle camera"
                        )
                    }
                    CallControlCircle(
                        active = false,
                        label = "Flip",
                        onClick = { viewModel.switchCallCamera() },
                        tag = "call_flip_camera_button"
                    ) {
                        Icon(Icons.Default.Cameraswitch, contentDescription = "Switch camera")
                    }
                }

                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Surface(
                        onClick = { viewModel.endActiveCall() },
                        modifier = Modifier
                            .size(64.dp)
                            .testTag("end_call_button"),
                        shape = CircleShape,
                        color = SamCallRed
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(Icons.Default.CallEnd, contentDescription = "End call", tint = Color.White, modifier = Modifier.size(28.dp))
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text("End", style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

@Composable
private fun WebRtcVideoRenderer(
    videoTrack: VideoTrack,
    eglContext: EglBase.Context,
    mirror: Boolean,
    modifier: Modifier = Modifier
) {
    val rendererRef = androidx.compose.runtime.remember { mutableListOf<SurfaceViewRenderer>() }
    DisposableEffect(videoTrack) {
        onDispose {
            rendererRef.forEach { r ->
                runCatching { videoTrack.removeSink(r) }
                runCatching { r.release() }
            }
            rendererRef.clear()
        }
    }
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            SurfaceViewRenderer(ctx).apply {
                init(eglContext, null)
                setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FILL)
                setMirror(mirror)
                setEnableHardwareScaler(true)
                videoTrack.addSink(this)
                rendererRef.add(this)
            }
        },
        update = { view ->
            view.setMirror(mirror)
        }
    )
}

@Composable
private fun CallControlCircle(
    active: Boolean,
    label: String,
    onClick: () -> Unit,
    tag: String,
    icon: @Composable () -> Unit
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Surface(
            onClick = onClick,
            modifier = Modifier
                .size(56.dp)
                .testTag(tag),
            shape = CircleShape,
            color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
        ) {
            Box(contentAlignment = Alignment.Center) {
                icon()
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(label, style = MaterialTheme.typography.labelSmall)
    }
}
