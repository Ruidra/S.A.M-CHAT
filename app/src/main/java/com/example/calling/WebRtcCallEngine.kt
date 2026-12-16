package com.example.calling

import android.content.Context
import android.media.AudioManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.webrtc.AudioSource
import org.webrtc.AudioTrack
import org.webrtc.Camera2Enumerator
import org.webrtc.CameraVideoCapturer
import org.webrtc.DataChannel
import org.webrtc.DefaultVideoDecoderFactory
import org.webrtc.DefaultVideoEncoderFactory
import org.webrtc.EglBase
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpReceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.SurfaceTextureHelper
import org.webrtc.VideoSource
import org.webrtc.VideoTrack

sealed class WebRtcConnectionEvent {
    data object Idle : WebRtcConnectionEvent()
    data object CreatingOffer : WebRtcConnectionEvent()
    data object WaitingForPeer : WebRtcConnectionEvent()
    data object ConnectingIce : WebRtcConnectionEvent()
    data object Connected : WebRtcConnectionEvent()
    data class Failed(val reason: String) : WebRtcConnectionEvent()
}

/**
 * Real WebRTC PeerConnection engine configured via modular IceServerProvider (STUN-only by default).
 * Properly handles ICE candidate buffering until remote SDP is applied, media tracks,
 * audio routing, camera switching, and honest ICE connection/failure state reporting.
 */
class WebRtcCallEngine(
    private val context: Context,
    private val iceServerProvider: IceServerProvider = StunOnlyIceServerProvider()
) {
    private val eglBase: EglBase by lazy { EglBase.create() }
    val eglContext: EglBase.Context get() = eglBase.eglBaseContext

    private var factory: PeerConnectionFactory? = null
    private var peerConnection: PeerConnection? = null
    private var audioSource: AudioSource? = null
    private var localAudioTrack: AudioTrack? = null
    private var videoSource: VideoSource? = null
    private var localVideoTrack: VideoTrack? = null
    private var videoCapturer: CameraVideoCapturer? = null
    private var surfaceTextureHelper: SurfaceTextureHelper? = null

    private val pendingRemoteCandidates = mutableListOf<IceCandidate>()
    private var remoteDescriptionApplied = false

    private val _connectionEvent = MutableStateFlow<WebRtcConnectionEvent>(WebRtcConnectionEvent.Idle)
    val connectionEvent: StateFlow<WebRtcConnectionEvent> = _connectionEvent.asStateFlow()

    private val _localVideoTrackFlow = MutableStateFlow<VideoTrack?>(null)
    val localVideoTrackFlow: StateFlow<VideoTrack?> = _localVideoTrackFlow.asStateFlow()

    private val _remoteVideoTrackFlow = MutableStateFlow<VideoTrack?>(null)
    val remoteVideoTrackFlow: StateFlow<VideoTrack?> = _remoteVideoTrackFlow.asStateFlow()

    fun getIceServerLabel(): String = iceServerProvider.primaryLabel

    private fun ensureFactory(): PeerConnectionFactory {
        factory?.let { return it }
        PeerConnectionFactory.initialize(
            PeerConnectionFactory.InitializationOptions.builder(context.applicationContext)
                .setEnableInternalTracer(false)
                .createInitializationOptions()
        )
        val created = PeerConnectionFactory.builder()
            .setVideoEncoderFactory(DefaultVideoEncoderFactory(eglBase.eglBaseContext, true, true))
            .setVideoDecoderFactory(DefaultVideoDecoderFactory(eglBase.eglBaseContext))
            .createPeerConnectionFactory()
        factory = created
        return created
    }

    fun startOutgoingSession(
        isVideo: Boolean,
        hasMicPermission: Boolean,
        hasCameraPermission: Boolean,
        onLocalIceCandidate: (IceCandidate) -> Unit,
        onOfferCreated: (String) -> Unit,
        onError: (String) -> Unit
    ) {
        _connectionEvent.value = WebRtcConnectionEvent.CreatingOffer
        val pc = createPeerConnection(isVideo, hasMicPermission, hasCameraPermission, onLocalIceCandidate, onError)
            ?: return

        val constraints = MediaConstraints().apply {
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", if (isVideo) "true" else "false"))
        }

        pc.createOffer(object : SdpObserverAdapter() {
            override fun onCreateSuccess(desc: SessionDescription) {
                pc.setLocalDescription(object : SdpObserverAdapter() {
                    override fun onSetSuccess() {
                        _connectionEvent.value = WebRtcConnectionEvent.WaitingForPeer
                        onOfferCreated(desc.description)
                    }

                    override fun onSetFailure(error: String?) {
                        val msg = error ?: "Failed setting local SDP offer."
                        _connectionEvent.value = WebRtcConnectionEvent.Failed(msg)
                        onError(msg)
                    }
                }, desc)
            }

            override fun onCreateFailure(error: String?) {
                val msg = error ?: "Failed creating WebRTC offer."
                _connectionEvent.value = WebRtcConnectionEvent.Failed(msg)
                onError(msg)
            }
        }, constraints)
    }

    fun acceptIncomingOffer(
        offerSdp: String,
        isVideo: Boolean,
        hasMicPermission: Boolean,
        hasCameraPermission: Boolean,
        onLocalIceCandidate: (IceCandidate) -> Unit,
        onAnswerCreated: (String) -> Unit,
        onError: (String) -> Unit
    ) {
        _connectionEvent.value = WebRtcConnectionEvent.ConnectingIce
        val pc = createPeerConnection(isVideo, hasMicPermission, hasCameraPermission, onLocalIceCandidate, onError)
            ?: return

        val remoteOffer = SessionDescription(SessionDescription.Type.OFFER, offerSdp)
        pc.setRemoteDescription(object : SdpObserverAdapter() {
            override fun onSetSuccess() {
                remoteDescriptionApplied = true
                flushPendingRemoteCandidates()
                val constraints = MediaConstraints().apply {
                    mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
                    mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", if (isVideo) "true" else "false"))
                }
                pc.createAnswer(object : SdpObserverAdapter() {
                    override fun onCreateSuccess(answerDesc: SessionDescription) {
                        pc.setLocalDescription(object : SdpObserverAdapter() {
                            override fun onSetSuccess() {
                                onAnswerCreated(answerDesc.description)
                            }

                            override fun onSetFailure(error: String?) {
                                val msg = error ?: "Failed setting local SDP answer."
                                _connectionEvent.value = WebRtcConnectionEvent.Failed(msg)
                                onError(msg)
                            }
                        }, answerDesc)
                    }

                    override fun onCreateFailure(error: String?) {
                        val msg = error ?: "Failed creating SDP answer."
                        _connectionEvent.value = WebRtcConnectionEvent.Failed(msg)
                        onError(msg)
                    }
                }, constraints)
            }

            override fun onSetFailure(error: String?) {
                val msg = error ?: "Failed applying remote SDP offer."
                _connectionEvent.value = WebRtcConnectionEvent.Failed(msg)
                onError(msg)
            }
        }, remoteOffer)
    }

    fun applyRemoteAnswer(answerSdp: String, onError: (String) -> Unit) {
        val pc = peerConnection ?: return
        _connectionEvent.value = WebRtcConnectionEvent.ConnectingIce
        val remoteAnswer = SessionDescription(SessionDescription.Type.ANSWER, answerSdp)
        pc.setRemoteDescription(object : SdpObserverAdapter() {
            override fun onSetSuccess() {
                remoteDescriptionApplied = true
                flushPendingRemoteCandidates()
            }

            override fun onSetFailure(error: String?) {
                val msg = error ?: "Failed applying remote SDP answer."
                _connectionEvent.value = WebRtcConnectionEvent.Failed(msg)
                onError(msg)
            }
        }, remoteAnswer)
    }

    fun addRemoteIceCandidate(sdpMid: String, sdpMLineIndex: Int, candidateStr: String) {
        val candidate = IceCandidate(sdpMid, sdpMLineIndex, candidateStr)
        val pc = peerConnection
        if (pc != null && remoteDescriptionApplied) {
            pc.addIceCandidate(candidate)
        } else {
            pendingRemoteCandidates.add(candidate)
        }
    }

    private fun flushPendingRemoteCandidates() {
        val pc = peerConnection ?: return
        pendingRemoteCandidates.forEach { pc.addIceCandidate(it) }
        pendingRemoteCandidates.clear()
    }

    private fun createPeerConnection(
        isVideo: Boolean,
        hasMicPermission: Boolean,
        hasCameraPermission: Boolean,
        onLocalIceCandidate: (IceCandidate) -> Unit,
        onError: (String) -> Unit
    ): PeerConnection? {
        close()
        remoteDescriptionApplied = false
        pendingRemoteCandidates.clear()

        val pcFactory = runCatching { ensureFactory() }.getOrElse {
            val msg = "WebRTC initialization failed: ${it.localizedMessage}"
            _connectionEvent.value = WebRtcConnectionEvent.Failed(msg)
            onError(msg)
            return null
        }

        val rtcConfig = PeerConnection.RTCConfiguration(iceServerProvider.getIceServers()).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            iceTransportsType = PeerConnection.IceTransportsType.ALL
            continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
        }

        val observer = object : PeerConnection.Observer {
            override fun onIceCandidate(candidate: IceCandidate) {
                onLocalIceCandidate(candidate)
            }

            override fun onIceConnectionChange(newState: PeerConnection.IceConnectionState) {
                when (newState) {
                    PeerConnection.IceConnectionState.CHECKING -> {
                        _connectionEvent.value = WebRtcConnectionEvent.ConnectingIce
                    }
                    PeerConnection.IceConnectionState.CONNECTED,
                    PeerConnection.IceConnectionState.COMPLETED -> {
                        _connectionEvent.value = WebRtcConnectionEvent.Connected
                    }
                    PeerConnection.IceConnectionState.FAILED -> {
                        _connectionEvent.value = WebRtcConnectionEvent.Failed(
                            "Direct peer-to-peer connection failed via STUN (${iceServerProvider.primaryLabel}). Symmetric NATs or strict firewalls may block direct P2P calls without a TURN relay."
                        )
                    }
                    PeerConnection.IceConnectionState.DISCONNECTED -> {
                        _connectionEvent.value = WebRtcConnectionEvent.Failed(
                            "Peer connection lost. Check network connectivity and retry."
                        )
                    }
                    else -> Unit
                }
            }

            override fun onAddTrack(receiver: RtpReceiver?, mediaStreams: Array<out MediaStream>?) {
                val track = receiver?.track()
                if (track is VideoTrack) {
                    _remoteVideoTrackFlow.value = track
                }
            }

            override fun onSignalingChange(state: PeerConnection.SignalingState?) = Unit
            override fun onIceConnectionReceivingChange(receiving: Boolean) = Unit
            override fun onIceGatheringChange(state: PeerConnection.IceGatheringState?) = Unit
            override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>?) = Unit
            override fun onAddStream(stream: MediaStream?) = Unit
            override fun onRemoveStream(stream: MediaStream?) = Unit
            override fun onDataChannel(channel: DataChannel?) = Unit
            override fun onRenegotiationNeeded() = Unit
        }

        val pc = pcFactory.createPeerConnection(rtcConfig, observer)
        if (pc == null) {
            val msg = "Unable to allocate PeerConnection."
            _connectionEvent.value = WebRtcConnectionEvent.Failed(msg)
            onError(msg)
            return null
        }
        peerConnection = pc

        val streamIds = listOf("SAM_STREAM")
        if (hasMicPermission) {
            val aSource = pcFactory.createAudioSource(MediaConstraints())
            val aTrack = pcFactory.createAudioTrack("SAM_AUDIO_0", aSource).apply { setEnabled(true) }
            audioSource = aSource
            localAudioTrack = aTrack
            pc.addTrack(aTrack, streamIds)
        }

        if (isVideo && hasCameraPermission) {
            createCameraCapturer()?.let { capturer ->
                val texHelper = SurfaceTextureHelper.create("SamCaptureThread", eglBase.eglBaseContext)
                val vSource = pcFactory.createVideoSource(capturer.isScreencast)
                capturer.initialize(texHelper, context.applicationContext, vSource.capturerObserver)
                runCatching { capturer.startCapture(720, 1280, 24) }
                val vTrack = pcFactory.createVideoTrack("SAM_VIDEO_0", vSource).apply { setEnabled(true) }

                surfaceTextureHelper = texHelper
                videoCapturer = capturer
                videoSource = vSource
                localVideoTrack = vTrack
                _localVideoTrackFlow.value = vTrack
                pc.addTrack(vTrack, streamIds)
            }
        }

        configureAudioRouting(speakerOn = isVideo)
        return pc
    }

    private fun createCameraCapturer(): CameraVideoCapturer? {
        val enumerator = Camera2Enumerator(context.applicationContext)
        val deviceNames = enumerator.deviceNames
        val front = deviceNames.firstOrNull { enumerator.isFrontFacing(it) }
        val fallback = deviceNames.firstOrNull()
        val chosen = front ?: fallback ?: return null
        return enumerator.createCapturer(chosen, null)
    }

    fun setMicEnabled(enabled: Boolean) {
        localAudioTrack?.setEnabled(enabled)
    }

    fun setCameraEnabled(enabled: Boolean) {
        localVideoTrack?.setEnabled(enabled)
    }

    fun switchCamera() {
        videoCapturer?.switchCamera(null)
    }

    fun configureAudioRouting(speakerOn: Boolean) {
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
        @Suppress("DEPRECATION")
        audioManager.isSpeakerphoneOn = speakerOn
    }

    fun close() {
        runCatching { videoCapturer?.stopCapture() }
        runCatching { videoCapturer?.dispose() }
        videoCapturer = null
        runCatching { surfaceTextureHelper?.dispose() }
        surfaceTextureHelper = null
        runCatching { localVideoTrack?.dispose() }
        localVideoTrack = null
        _localVideoTrackFlow.value = null
        _remoteVideoTrackFlow.value = null
        runCatching { videoSource?.dispose() }
        videoSource = null
        runCatching { localAudioTrack?.dispose() }
        localAudioTrack = null
        runCatching { audioSource?.dispose() }
        audioSource = null
        runCatching { peerConnection?.close() }
        runCatching { peerConnection?.dispose() }
        peerConnection = null
        remoteDescriptionApplied = false
        pendingRemoteCandidates.clear()
        _connectionEvent.value = WebRtcConnectionEvent.Idle
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        audioManager?.mode = AudioManager.MODE_NORMAL
    }

    fun release() {
        close()
        runCatching { factory?.dispose() }
        factory = null
        runCatching { eglBase.release() }
    }
}

open class SdpObserverAdapter : SdpObserver {
    override fun onCreateSuccess(desc: SessionDescription) = Unit
    override fun onSetSuccess() = Unit
    override fun onCreateFailure(error: String?) = Unit
    override fun onSetFailure(error: String?) = Unit
}
