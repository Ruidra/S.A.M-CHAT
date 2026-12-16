package com.example.calling

import com.example.data.SupabaseConfig
import org.webrtc.PeerConnection

/**
 * Modular ICE configuration contract.
 * Currently uses STUN-only via Google's public STUN server.
 * TURN support can be added later by providing a new IceServerProvider implementation
 * without rewriting signaling or the WebRTC PeerConnection engine.
 */
interface IceServerProvider {
    val primaryLabel: String
    val isStunOnly: Boolean
    fun getIceServers(): List<PeerConnection.IceServer>
}

class StunOnlyIceServerProvider(
    private val stunUrl: String = SupabaseConfig.GOOGLE_STUN_URL
) : IceServerProvider {

    override val primaryLabel: String = stunUrl
    override val isStunOnly: Boolean = true

    override fun getIceServers(): List<PeerConnection.IceServer> = listOf(
        PeerConnection.IceServer.builder(stunUrl).createIceServer()
    )
}
