package com.gameverse.app.data.voice

import android.content.Context
import com.gameverse.app.data.model.ApiResult
import org.json.JSONObject
import org.webrtc.AudioSource
import org.webrtc.AudioTrack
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
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import kotlin.math.max
import kotlin.math.min

/**
 * Real proximity voice: WebRTC audio-only mesh, STUN only.
 *
 * Signaling/presence use the existing backend voice mailbox. The
 * backend only relays between fresh presence records in the same
 * game+lobby, so media cannot cross lobbies. Peers are created for
 * server-reported nearby players, volume follows server distance,
 * and peers are dropped beyond the unsubscribe hysteresis.
 *
 * No TURN/SFU account is required for this increment. Symmetric NAT
 * may still prevent some peer connections; that limitation is shown
 * in status/docs instead of claiming universal connectivity.
 */
class WebRtcVoiceTransport(
    context: Context,
    private val signaling: VoiceSignaling,
    private val position: () -> Triple<Double, Double, Double>,
) : VoiceTransport {
    override val available: Boolean = true

    private val appContext = context.applicationContext
    private val peers = ConcurrentHashMap<String, Peer>()
    private var executor: ScheduledExecutorService? = null
    private var factory: PeerConnectionFactory? = null
    private var eglBase: EglBase? = null
    private var audioSource: AudioSource? = null
    private var localTrack: AudioTrack? = null
    private var gameId: String = ""
    private var lobbyId: String = ""

    @Volatile private var micMuted: Boolean = true

    @Volatile private var speakerMuted: Boolean = false

    @Volatile var status: String = "voice: idle"
        private set

    private class Peer(
        val connection: PeerConnection,
        @Volatile var remoteTrack: AudioTrack? = null,
        @Volatile var volume: Float = 0f,
    )

    @Synchronized
    override fun join(
        gameId: String,
        lobbyId: String
    ): Boolean {
        if (gameId.isBlank() || lobbyId.isBlank()) {
            status = "voice: no lobby"
            return false
        }
        if (executor != null && this.gameId == gameId && this.lobbyId == lobbyId) return true
        leave()
        this.gameId = gameId
        this.lobbyId = lobbyId
        return try {
            PeerConnectionFactory.initialize(
                PeerConnectionFactory.InitializationOptions.builder(appContext)
                    .createInitializationOptions(),
            )
            val egl = EglBase.create()
            eglBase = egl
            val builtFactory =
                PeerConnectionFactory.builder()
                    .setVideoEncoderFactory(DefaultVideoEncoderFactory(egl.eglBaseContext, true, true))
                    .setVideoDecoderFactory(DefaultVideoDecoderFactory(egl.eglBaseContext))
                    .createPeerConnectionFactory()
            factory = builtFactory
            val source = builtFactory.createAudioSource(MediaConstraints())
            audioSource = source
            localTrack =
                builtFactory.createAudioTrack("gameverse-mic", source).apply {
                    setEnabled(!micMuted)
                }
            val scheduler = Executors.newSingleThreadScheduledExecutor()
            executor = scheduler
            scheduler.scheduleWithFixedDelay({ tick() }, 0, 1500, TimeUnit.MILLISECONDS)
            status = "voice: joining lobby"
            true
        } catch (e: Exception) {
            status = "voice: WebRTC unavailable (${e.javaClass.simpleName})"
            leave()
            false
        }
    }

    private fun tick() {
        val signalingRef = signaling
        try {
            val (x, y, z) = position()
            signalingRef.heartbeat(gameId, lobbyId, x, y, z, micMuted)
            when (val nearby = signalingRef.nearby(gameId, lobbyId)) {
                is ApiResult.Ok -> {
                    val seen = HashSet<String>()
                    for (peer in nearby.value) {
                        if (!peer.inRange || peer.distance > UNSUBSCRIBE_DISTANCE) continue
                        seen += peer.userId
                        val volume = if (speakerMuted) 0f else peer.volume.toFloat().coerceIn(0f, 1f)
                        val existing = peers[peer.userId]
                        if (existing == null) {
                            if (peer.distance <= SUBSCRIBE_DISTANCE) createPeer(peer.userId, initiator = true, volume)
                        } else {
                            setPeerVolume(peer.userId, volume)
                        }
                    }
                    for (userId in peers.keys.toList()) {
                        if (userId !in seen) dropPeer(userId)
                    }
                    status = "voice: ${peers.size} nearby peer(s)"
                }
                is ApiResult.Err -> status = "voice: ${nearby.message}"
            }
            when (val signals = signalingRef.pollSignals(gameId, lobbyId)) {
                is ApiResult.Ok -> signals.value.forEach(::handleSignal)
                is ApiResult.Err -> status = "voice: ${signals.message}"
            }
        } catch (e: Exception) {
            status = "voice: ${e.javaClass.simpleName}"
        }
    }

    private fun createPeer(
        userId: String,
        initiator: Boolean,
        volume: Float
    ): Peer? {
        peers[userId]?.let { return it }
        val builtFactory = factory ?: return null
        val config =
            PeerConnection.RTCConfiguration(
                listOf(
                    PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer(),
                    PeerConnection.IceServer.builder("stun:stun1.l.google.com:19302").createIceServer(),
                ),
            ).apply {
                sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
                continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
            }
        lateinit var peerRef: Peer
        val observer =
            object : PeerConnection.Observer {
                override fun onSignalingChange(state: PeerConnection.SignalingState?) {
                    Unit
                }

                override fun onIceConnectionChange(state: PeerConnection.IceConnectionState?) {
                    if (state == PeerConnection.IceConnectionState.FAILED ||
                        state == PeerConnection.IceConnectionState.CLOSED
                    ) {
                        dropPeer(userId)
                    }
                }

                override fun onIceConnectionReceivingChange(receiving: Boolean) {
                    Unit
                }

                override fun onIceGatheringChange(state: PeerConnection.IceGatheringState?) {
                    Unit
                }

                override fun onIceCandidate(candidate: IceCandidate?) {
                    candidate ?: return
                    executor?.execute {
                        signaling.signal(
                            gameId,
                            lobbyId,
                            userId,
                            "ice",
                            JSONObject()
                                .put("sdpMid", candidate.sdpMid)
                                .put("sdpMLineIndex", candidate.sdpMLineIndex)
                                .put("candidate", candidate.sdp),
                        )
                    }
                }

                override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>?) {
                    Unit
                }

                override fun onAddStream(stream: MediaStream?) {
                    stream?.audioTracks?.firstOrNull()?.let { track ->
                        peerRef.remoteTrack = track
                        track.setVolume(if (speakerMuted) 0.0 else peerRef.volume.toDouble())
                    }
                }

                override fun onRemoveStream(stream: MediaStream?) {
                    Unit
                }

                override fun onDataChannel(channel: DataChannel?) {
                    Unit
                }

                override fun onRenegotiationNeeded() {
                    Unit
                }

                override fun onAddTrack(
                    receiver: RtpReceiver?,
                    streams: Array<out MediaStream>?
                ) {
                    val track = receiver?.track() as? AudioTrack ?: return
                    peerRef.remoteTrack = track
                    track.setVolume(if (speakerMuted) 0.0 else peerRef.volume.toDouble())
                }
            }
        val connection = builtFactory.createPeerConnection(config, observer) ?: return null
        val peer = Peer(connection, volume = volume)
        peerRef = peer
        peers[userId] = peer
        localTrack?.let { connection.addTrack(it, listOf("gameverse-voice")) }
        if (initiator) {
            connection.createOffer(
                sdpObserver { description ->
                    connection.setLocalDescription(sdpObserver {}, description)
                    executor?.execute {
                        signaling.signal(
                            gameId,
                            lobbyId,
                            userId,
                            "offer",
                            JSONObject().put("type", "offer").put("sdp", description.description),
                        )
                    }
                },
                MediaConstraints()
            )
        }
        return peer
    }

    private fun handleSignal(signal: com.gameverse.app.data.remote.VoiceSignal) {
        when (signal.type) {
            "offer" -> {
                val peer = createPeer(signal.fromUser, initiator = false, volume = 0.7f) ?: return
                val sdp = signal.payload.optString("sdp")
                if (sdp.isBlank()) return
                peer.connection.setRemoteDescription(
                    sdpObserver {
                        peer.connection.createAnswer(
                            sdpObserver { answer ->
                                peer.connection.setLocalDescription(sdpObserver {}, answer)
                                executor?.execute {
                                    signaling.signal(
                                        gameId,
                                        lobbyId,
                                        signal.fromUser,
                                        "answer",
                                        JSONObject().put("type", "answer").put("sdp", answer.description),
                                    )
                                }
                            },
                            MediaConstraints()
                        )
                    },
                    SessionDescription(SessionDescription.Type.OFFER, sdp),
                )
            }
            "answer" -> {
                val peer = peers[signal.fromUser] ?: return
                val sdp = signal.payload.optString("sdp")
                if (sdp.isNotBlank()) {
                    peer.connection.setRemoteDescription(
                        sdpObserver {},
                        SessionDescription(SessionDescription.Type.ANSWER, sdp),
                    )
                }
            }
            "ice" -> {
                val peer = peers[signal.fromUser] ?: createPeer(signal.fromUser, false, 0.7f) ?: return
                val candidate = signal.payload.optString("candidate")
                if (candidate.isNotBlank()) {
                    peer.connection.addIceCandidate(
                        IceCandidate(
                            signal.payload.optString("sdpMid"),
                            signal.payload.optInt("sdpMLineIndex", 0),
                            candidate,
                        ),
                    )
                }
            }
        }
    }

    private fun sdpObserver(onCreate: (SessionDescription) -> Unit): SdpObserver =
        object : SdpObserver {
            override fun onCreateSuccess(description: SessionDescription?) {
                description?.let(onCreate)
            }

            override fun onSetSuccess() {
                Unit
            }

            override fun onCreateFailure(error: String?) {
                status = "voice: SDP create failed"
            }

            override fun onSetFailure(error: String?) {
                status = "voice: SDP set failed"
            }
        }

    @Synchronized
    override fun leave() {
        val scheduler = executor
        executor = null
        if (gameId.isNotBlank() && lobbyId.isNotBlank()) {
            Thread { signaling.leave(gameId, lobbyId) }.start()
        }
        peers.keys.toList().forEach(::dropPeer)
        localTrack?.dispose()
        localTrack = null
        audioSource?.dispose()
        audioSource = null
        factory?.dispose()
        factory = null
        eglBase?.release()
        eglBase = null
        scheduler?.shutdownNow()
        gameId = ""
        lobbyId = ""
        status = "voice: idle"
    }

    override fun setMicMuted(muted: Boolean) {
        micMuted = muted
        localTrack?.setEnabled(!muted)
    }

    fun setSpeakerMuted(muted: Boolean) {
        speakerMuted = muted
        peers.values.forEach { peer ->
            peer.remoteTrack?.setVolume(if (muted) 0.0 else peer.volume.toDouble())
        }
    }

    override fun setPeerVolume(
        userId: String,
        volume: Float
    ) {
        val peer = peers[userId] ?: return
        peer.volume = min(1f, max(0f, volume))
        peer.remoteTrack?.setVolume(if (speakerMuted) 0.0 else peer.volume.toDouble())
    }

    override fun dropPeer(userId: String) {
        peers.remove(userId)?.connection?.close()
    }

    companion object {
        const val SUBSCRIBE_DISTANCE = 18.0
        const val UNSUBSCRIBE_DISTANCE = 22.0
    }
}
