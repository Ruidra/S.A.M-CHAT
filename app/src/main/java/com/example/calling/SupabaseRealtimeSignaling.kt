package com.example.calling

import com.example.data.SupabaseConfig
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

sealed class CallSignal {
    data class Offer(
        val callId: String,
        val callerId: String,
        val callerName: String,
        val calleeId: String,
        val callType: String,
        val sdp: String
    ) : CallSignal()

    data class Answer(
        val callId: String,
        val senderId: String,
        val sdp: String
    ) : CallSignal()

    data class IceCandidate(
        val callId: String,
        val senderId: String,
        val sdpMid: String,
        val sdpMLineIndex: Int,
        val candidate: String
    ) : CallSignal()

    data class Hangup(
        val callId: String,
        val senderId: String,
        val reason: String
    ) : CallSignal()

    data class Reject(
        val callId: String,
        val senderId: String
    ) : CallSignal()
}

interface CallSignalingTransport {
    val incomingSignals: SharedFlow<CallSignal>
    val signalingErrors: SharedFlow<String>

    fun connectInbox(userId: String, accessToken: String)
    fun joinCallSession(callId: String, accessToken: String)
    fun sendOffer(offer: CallSignal.Offer)
    fun sendAnswer(calleeUserId: String, answer: CallSignal.Answer)
    fun sendIceCandidate(candidate: CallSignal.IceCandidate)
    fun sendHangup(callId: String, senderId: String, reason: String)
    fun sendReject(callerUserId: String, callId: String, senderId: String)
    fun leaveCallSession(callId: String)
    fun disconnectAll()
}

/**
 * WebRTC offer/answer and ICE candidate signaling over Supabase Realtime Phoenix WebSocket Broadcast.
 */
class SupabaseRealtimeSignaling(
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .build()
) : CallSignalingTransport {

    private val moshi = Moshi.Builder().build()
    private val mapType = Types.newParameterizedType(Map::class.java, String::class.java, Any::class.java)
    private val mapAdapter = moshi.adapter<Map<String, Any>>(mapType)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val refCounter = AtomicInteger(1)

    private val _incomingSignals = MutableSharedFlow<CallSignal>(extraBufferCapacity = 64)
    override val incomingSignals: SharedFlow<CallSignal> = _incomingSignals.asSharedFlow()

    private val _signalingErrors = MutableSharedFlow<String>(extraBufferCapacity = 16)
    override val signalingErrors: SharedFlow<String> = _signalingErrors.asSharedFlow()

    private var webSocket: WebSocket? = null
    private var heartbeatJob: Job? = null
    private var currentAccessToken: String? = null
    private var inboxTopic: String? = null
    private var activeCallTopic: String? = null

    private fun ensureSocket(accessToken: String) {
        if (!SupabaseConfig.isSupabaseConfigured) {
            scope.launch {
                _signalingErrors.emit("Supabase Realtime signaling is not configured (missing SUPABASE_URL or SUPABASE_ANON_KEY).")
            }
            return
        }
        currentAccessToken = accessToken
        if (webSocket != null) return

        val req = Request.Builder()
            .url(SupabaseConfig.realtimeWebSocketUrl)
            .addHeader("apikey", SupabaseConfig.supabaseAnonKey)
            .addHeader("Authorization", "Bearer $accessToken")
            .build()

        webSocket = httpClient.newWebSocket(req, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                inboxTopic?.let { joinTopic(it, accessToken) }
                activeCallTopic?.let { joinTopic(it, accessToken) }
                startHeartbeat()
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                parsePhoenixMessage(text)?.let { signal ->
                    scope.launch { _incomingSignals.emit(signal) }
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                this@SupabaseRealtimeSignaling.webSocket = null
                heartbeatJob?.cancel()
                scope.launch {
                    _signalingErrors.emit(t.localizedMessage ?: "Supabase Realtime signaling socket disconnected.")
                }
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                this@SupabaseRealtimeSignaling.webSocket = null
                heartbeatJob?.cancel()
            }
        })
    }

    override fun connectInbox(userId: String, accessToken: String) {
        val topic = "realtime:sam_calls_$userId"
        inboxTopic = topic
        ensureSocket(accessToken)
        joinTopic(topic, accessToken)
    }

    override fun joinCallSession(callId: String, accessToken: String) {
        val topic = "realtime:sam_call_$callId"
        activeCallTopic = topic
        ensureSocket(accessToken)
        joinTopic(topic, accessToken)
    }

    override fun sendOffer(offer: CallSignal.Offer) {
        val topic = "realtime:sam_calls_${offer.calleeId}"
        currentAccessToken?.let { joinTopic(topic, it) }
        sendBroadcast(
            topic = topic,
            eventName = "webrtc_offer",
            data = mapOf(
                "callId" to offer.callId,
                "callerId" to offer.callerId,
                "callerName" to offer.callerName,
                "calleeId" to offer.calleeId,
                "callType" to offer.callType,
                "sdp" to offer.sdp
            )
        )
    }

    override fun sendAnswer(calleeUserId: String, answer: CallSignal.Answer) {
        val topic = activeCallTopic ?: "realtime:sam_call_${answer.callId}"
        sendBroadcast(
            topic = topic,
            eventName = "webrtc_answer",
            data = mapOf(
                "callId" to answer.callId,
                "senderId" to answer.senderId,
                "sdp" to answer.sdp
            )
        )
    }

    override fun sendIceCandidate(candidate: CallSignal.IceCandidate) {
        val topic = activeCallTopic ?: "realtime:sam_call_${candidate.callId}"
        sendBroadcast(
            topic = topic,
            eventName = "webrtc_ice",
            data = mapOf(
                "callId" to candidate.callId,
                "senderId" to candidate.senderId,
                "sdpMid" to candidate.sdpMid,
                "sdpMLineIndex" to candidate.sdpMLineIndex,
                "candidate" to candidate.candidate
            )
        )
    }

    override fun sendHangup(callId: String, senderId: String, reason: String) {
        val topic = activeCallTopic ?: "realtime:sam_call_$callId"
        sendBroadcast(
            topic = topic,
            eventName = "webrtc_hangup",
            data = mapOf(
                "callId" to callId,
                "senderId" to senderId,
                "reason" to reason
            )
        )
    }

    override fun sendReject(callerUserId: String, callId: String, senderId: String) {
        sendBroadcast(
            topic = "realtime:sam_call_$callId",
            eventName = "webrtc_reject",
            data = mapOf(
                "callId" to callId,
                "senderId" to senderId
            )
        )
    }

    override fun leaveCallSession(callId: String) {
        val topic = "realtime:sam_call_$callId"
        val frame = mapAdapter.toJson(
            mapOf(
                "topic" to topic,
                "event" to "phx_leave",
                "payload" to emptyMap<String, Any>(),
                "ref" to refCounter.getAndIncrement().toString()
            )
        )
        webSocket?.send(frame)
        if (activeCallTopic == topic) activeCallTopic = null
    }

    override fun disconnectAll() {
        heartbeatJob?.cancel()
        webSocket?.close(1000, "Signed out")
        webSocket = null
        inboxTopic = null
        activeCallTopic = null
    }

    private fun joinTopic(topic: String, accessToken: String) {
        val frame = mapAdapter.toJson(
            mapOf(
                "topic" to topic,
                "event" to "phx_join",
                "payload" to mapOf(
                    "config" to mapOf(
                        "broadcast" to mapOf(
                            "self" to false,
                            "ack" to false
                        )
                    ),
                    "access_token" to accessToken
                ),
                "ref" to refCounter.getAndIncrement().toString()
            )
        )
        webSocket?.send(frame)
    }

    private fun sendBroadcast(topic: String, eventName: String, data: Map<String, Any>) {
        val socket = webSocket
        if (socket == null) {
            scope.launch {
                _signalingErrors.emit("Signaling WebSocket is not connected.")
            }
            return
        }
        val frame = mapAdapter.toJson(
            mapOf(
                "topic" to topic,
                "event" to "broadcast",
                "payload" to mapOf(
                    "type" to "broadcast",
                    "event" to eventName,
                    "payload" to data
                ),
                "ref" to refCounter.getAndIncrement().toString()
            )
        )
        socket.send(frame)
    }

    private fun startHeartbeat() {
        heartbeatJob?.cancel()
        heartbeatJob = scope.launch {
            while (isActive) {
                delay(25_000)
                val hb = mapAdapter.toJson(
                    mapOf(
                        "topic" to "phoenix",
                        "event" to "heartbeat",
                        "payload" to emptyMap<String, Any>(),
                        "ref" to refCounter.getAndIncrement().toString()
                    )
                )
                webSocket?.send(hb)
            }
        }
    }

    @Suppress("UNCHECKED_CAST")
    internal fun parsePhoenixMessage(rawJson: String): CallSignal? {
        return runCatching {
            val root = mapAdapter.fromJson(rawJson) ?: return null
            if (root["event"] != "broadcast") return null
            val wrapper = root["payload"] as? Map<String, Any> ?: return null
            val event = wrapper["event"] as? String ?: return null
            val data = wrapper["payload"] as? Map<String, Any> ?: return null

            when (event) {
                "webrtc_offer" -> CallSignal.Offer(
                    callId = data["callId"] as String,
                    callerId = data["callerId"] as String,
                    callerName = (data["callerName"] as? String) ?: "Caller",
                    calleeId = data["calleeId"] as String,
                    callType = (data["callType"] as? String) ?: "VOICE",
                    sdp = data["sdp"] as String
                )
                "webrtc_answer" -> CallSignal.Answer(
                    callId = data["callId"] as String,
                    senderId = data["senderId"] as String,
                    sdp = data["sdp"] as String
                )
                "webrtc_ice" -> CallSignal.IceCandidate(
                    callId = data["callId"] as String,
                    senderId = data["senderId"] as String,
                    sdpMid = data["sdpMid"] as String,
                    sdpMLineIndex = (data["sdpMLineIndex"] as Number).toInt(),
                    candidate = data["candidate"] as String
                )
                "webrtc_hangup" -> CallSignal.Hangup(
                    callId = data["callId"] as String,
                    senderId = data["senderId"] as String,
                    reason = (data["reason"] as? String) ?: "Call ended"
                )
                "webrtc_reject" -> CallSignal.Reject(
                    callId = data["callId"] as String,
                    senderId = data["senderId"] as String
                )
                else -> null
            }
        }.getOrNull()
    }
}
