package com.gameverse.app.data.room

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Room replication/chat transport for the native host.
 *
 * Server: RoomServer Durable Object behind
 * `WS /api/games/<id>/room/ws?lobbyId=<id>` (backend/api-worker).
 * Membership is established first over HTTP
 * (`POST /api/games/<id>/lobby/join`, see GameVerseApi.lobbyJoin);
 * the socket upgrade then re-verifies session + lobby membership
 * server-side. The session token rides the `Authorization: Bearer`
 * header on the upgrade (OkHttp can set it, unlike a browser
 * WebSocket), never the URL, and must never be logged.
 *
 * Wire protocol v1 (backend/api-worker/src/room.ts, little-endian):
 *  - Movement (client->server, 24 B): u8 type=1, u8 ver, u8 state,
 *    u8 pad, u32 seq, f32 x, f32 y, f32 z, f32 rot.
 *    state: 0 idle, 1 move, 2 sprint, 3 airborne, 4 sit, 5 lie
 *    (same values the Capacitor client sends).
 *  - Snapshot (server->client): u8 type=2, u8 ver, u8 count, u8 pad,
 *    u32 tick, then per player 32 B: u8 slot, u8 state, u16 pad,
 *    u32 ackSeq, f32 x, f32 y, f32 z, f32 rot, f32 vx, f32 vz.
 *  - Ping/Pong (16 B): u8 type=3/4, u8 ver, u16 pad, u32 seq, f64 t.
 *  - JSON text: welcome / join / leave / chat / correction /
 *    anti_cheat from the server; chat / leave from the client.
 *    Chat text is server-validated (trimmed, <=300 chars, 500 ms
 *    rate limit) and broadcast to the whole lobby including sender,
 *    so the UI renders the echo, never a local guess.
 */
interface RoomTransport {
    /** True only when a real WebSocket stack is bundled and usable. */
    val available: Boolean

    /** True between socket open and close/failure. */
    val connected: Boolean

    /**
     * Open the room socket for exactly this game+lobby. [wsPath] is the
     * server-returned relative path from lobby join (preferred); when
     * null the canonical path is built from [gameId]/[lobbyId].
     * Returns false only when the attempt could not even start;
     * success/failure of the upgrade arrives via [listener].
     * Listener callbacks fire on a transport thread — hop to the UI
     * thread before touching views.
     */
    fun connect(
        gameId: String,
        lobbyId: String,
        token: String,
        wsPath: String? = null,
        listener: (RoomEvent) -> Unit,
    ): Boolean

    /** Close the socket. [sendLeave] first sends the JSON leave frame. */
    fun disconnect(sendLeave: Boolean = true)

    fun sendBinary(frame: ByteArray): Boolean
    fun sendText(text: String): Boolean

    /** Send one room chat message; false when not connected/blank. */
    fun sendChat(text: String): Boolean
}

/** One lobby member as the server reports it (welcome/join/lobby join). */
data class RoomMemberInfo(
    val userId: String,
    val username: String,
    val slot: Int,
    val character: String,
    val x: Double,
    val y: Double,
    val z: Double,
    val rot: Double,
)

/** One player entry decoded from a binary snapshot frame. */
data class SnapshotPlayer(
    val slot: Int,
    val state: Int,
    val ackSeq: Long,
    val x: Float,
    val y: Float,
    val z: Float,
    val rot: Float,
    val vx: Float,
    val vz: Float,
)

/** Events forwarded from the room socket to the host UI. */
sealed interface RoomEvent {
    data object Opened : RoomEvent
    data class Welcome(
        val slot: Int,
        val capacity: Int,
        val members: List<RoomMemberInfo>,
    ) : RoomEvent

    data class MemberJoined(val member: RoomMemberInfo) : RoomEvent
    data class MemberLeft(val userId: String, val slot: Int) : RoomEvent
    data class Chat(
        val userId: String,
        val username: String,
        val text: String,
        val atMs: Long,
    ) : RoomEvent

    /** Server rejected a move; authoritative position for [seq]. */
    data class Correction(val seq: Long, val x: Double, val y: Double, val z: Double) : RoomEvent
    data class Snapshot(val tick: Long, val players: List<SnapshotPlayer>) : RoomEvent

    /** Round-trip time from a ping/pong exchange. */
    data class Pong(val rttMs: Double) : RoomEvent
    data class AntiCheat(val action: String, val score: Double) : RoomEvent
    data class Closed(val code: Int, val reason: String) : RoomEvent
    data class Failure(val message: String, val httpStatus: Int = 0) : RoomEvent
}

/** Binary protocol v1 codec (mirrors backend room.ts exactly). */
object RoomProtocol {
    const val VERSION = 1
    const val MSG_MOVE = 1
    const val MSG_SNAPSHOT = 2
    const val MSG_PING = 3
    const val MSG_PONG = 4
    const val MOVE_BYTES = 24
    const val SNAP_HEADER = 8
    const val SNAP_PLAYER = 32
    const val PING_BYTES = 16

    // Movement state byte (Capacitor client parity).
    const val STATE_IDLE = 0
    const val STATE_MOVE = 1
    const val STATE_SPRINT = 2
    const val STATE_AIRBORNE = 3
    const val STATE_SIT = 4
    const val STATE_LIE = 5

    fun encodeMove(
        seq: Long,
        state: Int,
        x: Float,
        y: Float,
        z: Float,
        rot: Float,
    ): ByteArray {
        val buf = ByteBuffer.allocate(MOVE_BYTES).order(ByteOrder.LITTLE_ENDIAN)
        buf.put(MSG_MOVE.toByte())
        buf.put(VERSION.toByte())
        buf.put((state and 0xff).toByte())
        buf.put(0)
        buf.putInt((seq and 0xffffffffL).toInt())
        buf.putFloat(x)
        buf.putFloat(y)
        buf.putFloat(z)
        buf.putFloat(rot)
        return buf.array()
    }

    fun encodePing(seq: Long, sentAtMs: Double): ByteArray {
        val buf = ByteBuffer.allocate(PING_BYTES).order(ByteOrder.LITTLE_ENDIAN)
        buf.put(MSG_PING.toByte())
        buf.put(VERSION.toByte())
        buf.putShort(0)
        buf.putInt((seq and 0xffffffffL).toInt())
        buf.putDouble(sentAtMs)
        return buf.array()
    }

    /** Null on any malformed frame: drop it, never crash the room UI. */
    fun decodeSnapshot(frame: ByteArray): RoomEvent.Snapshot? {
        if (frame.size < SNAP_HEADER) return null
        val buf = ByteBuffer.wrap(frame).order(ByteOrder.LITTLE_ENDIAN)
        if (buf.get(0).toInt() != MSG_SNAPSHOT || buf.get(1).toInt() != VERSION) return null
        val count = buf.get(2).toInt() and 0xff
        if (frame.size != SNAP_HEADER + count * SNAP_PLAYER) return null
        val tick = buf.getInt(4).toLong() and 0xffffffffL
        val players = ArrayList<SnapshotPlayer>(count)
        for (i in 0 until count) {
            val o = SNAP_HEADER + i * SNAP_PLAYER
            val player = SnapshotPlayer(
                slot = buf.get(o).toInt() and 0xff,
                state = buf.get(o + 1).toInt() and 0xff,
                ackSeq = buf.getInt(o + 4).toLong() and 0xffffffffL,
                x = buf.getFloat(o + 8),
                y = buf.getFloat(o + 12),
                z = buf.getFloat(o + 16),
                rot = buf.getFloat(o + 20),
                vx = buf.getFloat(o + 24),
                vz = buf.getFloat(o + 28),
            )
            if (!player.x.isFinite() || !player.y.isFinite() ||
                !player.z.isFinite() || !player.rot.isFinite()
            ) {
                return null
            }
            players.add(player)
        }
        return RoomEvent.Snapshot(tick, players)
    }

    /** Sent-at timestamp from a pong frame, or null if not a pong. */
    fun decodePongSentAtMs(frame: ByteArray): Double? {
        if (frame.size < PING_BYTES) return null
        val buf = ByteBuffer.wrap(frame).order(ByteOrder.LITTLE_ENDIAN)
        if (buf.get(0).toInt() != MSG_PONG || buf.get(1).toInt() != VERSION) return null
        return buf.getDouble(8).takeIf { it.isFinite() }
    }
}

/** Fail-closed transport for hosts without a bundled WebSocket stack. */
object UnavailableRoomTransport : RoomTransport {
    override val available: Boolean = false
    override val connected: Boolean = false
    override fun connect(
        gameId: String,
        lobbyId: String,
        token: String,
        wsPath: String?,
        listener: (RoomEvent) -> Unit,
    ): Boolean = false

    override fun disconnect(sendLeave: Boolean) {}
    override fun sendBinary(frame: ByteArray): Boolean = false
    override fun sendText(text: String): Boolean = false
    override fun sendChat(text: String): Boolean = false
}
