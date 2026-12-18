package com.gameverse.app.data.room

import com.gameverse.app.core.AppConfig
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * OkHttp WebSocket implementation of [RoomTransport].
 *
 * One socket at a time: connect() replaces any previous socket.
 * OkHttp's own ping interval keeps idle sockets alive through
 * proxies; the protocol-level ping (RoomProtocol.encodePing) is
 * driven by the host so it can show a real RTT.
 *
 * The session token is sent as an Authorization header on the
 * upgrade request only. It is never placed in the URL (URLs get
 * logged by proxies) and never logged here.
 */
class OkHttpRoomTransport(
    private val baseUrl: String = AppConfig.API_BASE_URL,
    private val client: OkHttpClient = sharedClient,
) : RoomTransport {
    override val available: Boolean = true

    private val open = AtomicBoolean(false)
    override val connected: Boolean get() = open.get()

    @Volatile
    private var socket: WebSocket? = null

    @Volatile
    private var listener: ((RoomEvent) -> Unit)? = null

    /** Monotonic socket generation; stale callbacks are dropped. */
    private val generation = AtomicLong(0)

    override fun connect(
        gameId: String,
        lobbyId: String,
        token: String,
        wsPath: String?,
        listener: (RoomEvent) -> Unit,
    ): Boolean {
        if (gameId.isBlank() || lobbyId.isBlank() || token.isBlank()) return false
        val url = roomWsUrl(baseUrl, gameId, lobbyId, wsPath) ?: return false
        disconnect(sendLeave = false)
        this.listener = listener
        val gen = generation.incrementAndGet()
        val request =
            Request.Builder()
                .url(url)
                .header("Authorization", "Bearer $token")
                .header("User-Agent", "GameVerse-Android/${AppConfig.APP_VERSION}")
                .header("X-GameVerse-Client", "android-kotlin")
                .build()
        socket = client.newWebSocket(request, SocketListener(gen))
        return true
    }

    override fun disconnect(sendLeave: Boolean) {
        generation.incrementAndGet()
        val ws = socket
        socket = null
        open.set(false)
        if (ws != null) {
            if (sendLeave) {
                try {
                    ws.send(JSONObject().put("type", "leave").toString())
                } catch (_: Exception) {
                    // Closing anyway; server also handles plain close.
                }
            }
            try {
                ws.close(1000, "leave")
            } catch (_: Exception) {
                // Already gone.
            }
        }
    }

    override fun sendBinary(frame: ByteArray): Boolean {
        val ws = socket ?: return false
        if (!open.get()) return false
        return try {
            ws.send(frame.toByteString())
        } catch (_: Exception) {
            false
        }
    }

    override fun sendText(text: String): Boolean {
        val ws = socket ?: return false
        if (!open.get()) return false
        return try {
            ws.send(text)
        } catch (_: Exception) {
            false
        }
    }

    override fun sendChat(text: String): Boolean {
        // Server trims/caps/rate-limits; mirror the cap so a pasted
        // wall of text fails locally instead of silently truncating.
        val clean = text.trim().take(MAX_CHAT_CHARS)
        if (clean.isEmpty()) return false
        return sendText(
            JSONObject().put("type", "chat").put("text", clean).toString(),
        )
    }

    private fun emit(
        gen: Long,
        event: RoomEvent
    ) {
        if (gen != generation.get()) return
        listener?.invoke(event)
    }

    private inner class SocketListener(private val gen: Long) : WebSocketListener() {
        override fun onOpen(
            webSocket: WebSocket,
            response: Response
        ) {
            if (gen != generation.get()) {
                webSocket.close(1000, "replaced")
                return
            }
            open.set(true)
            emit(gen, RoomEvent.Opened)
        }

        override fun onMessage(
            webSocket: WebSocket,
            text: String
        ) {
            parseTextEvent(text)?.let { emit(gen, it) }
        }

        override fun onMessage(
            webSocket: WebSocket,
            bytes: ByteString
        ) {
            val frame = bytes.toByteArray()
            val pongAt = RoomProtocol.decodePongSentAtMs(frame)
            if (pongAt != null) {
                val rtt = System.currentTimeMillis() - pongAt
                if (rtt >= 0) emit(gen, RoomEvent.Pong(rtt))
                return
            }
            RoomProtocol.decodeSnapshot(frame)?.let { emit(gen, it) }
        }

        override fun onClosing(
            webSocket: WebSocket,
            code: Int,
            reason: String
        ) {
            try {
                webSocket.close(code, reason)
            } catch (_: Exception) {
                // Already closing.
            }
        }

        override fun onClosed(
            webSocket: WebSocket,
            code: Int,
            reason: String
        ) {
            if (gen == generation.get()) open.set(false)
            emit(gen, RoomEvent.Closed(code, reason))
        }

        override fun onFailure(
            webSocket: WebSocket,
            t: Throwable,
            response: Response?
        ) {
            if (gen == generation.get()) open.set(false)
            val status = response?.code ?: 0
            // Never surface the request URL/headers: they carry auth.
            val message =
                when (status) {
                    401 -> "Room connection rejected: not signed in"
                    403 -> "Room connection rejected: join the lobby first"
                    404 -> "Room connection rejected: game not found"
                    409 -> "Room is full"
                    503 -> "Room server not available yet"
                    else ->
                        "Room connection failed" +
                            (t.message?.let { ": $it" } ?: "")
                }
            emit(gen, RoomEvent.Failure(message, status))
        }
    }

    companion object {
        const val MAX_CHAT_CHARS = 300

        private val sharedClient: OkHttpClient =
            OkHttpClient.Builder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(0, TimeUnit.MILLISECONDS) // socket stays open
                .pingInterval(20, TimeUnit.SECONDS)
                .retryOnConnectionFailure(true)
                .build()

        /**
         * Absolute wss URL for the room socket. [wsPath] (the relative
         * path returned by lobby join) wins, but only when it is a
         * same-host relative path for this game — a server response
         * must not be able to point the authenticated socket (and its
         * Authorization header) at another host or route.
         */
        fun roomWsUrl(
            baseUrl: String,
            gameId: String,
            lobbyId: String,
            wsPath: String?,
        ): String? {
            val base = baseUrl.trimEnd('/')
            val wsBase =
                when {
                    base.startsWith("https://") -> "wss://" + base.removePrefix("https://")
                    base.startsWith("http://") -> "ws://" + base.removePrefix("http://")
                    else -> return null
                }
            val expectedPrefix = "/api/games/${enc(gameId)}/room/ws"
            val path =
                wsPath?.takeIf {
                    it.startsWith("$expectedPrefix?") || it == expectedPrefix
                } ?: "$expectedPrefix?lobbyId=${enc(lobbyId)}"
            return wsBase + path
        }

        private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8").replace("+", "%20")

        /** Parse one server JSON frame; null = unknown/malformed, drop. */
        fun parseTextEvent(text: String): RoomEvent? {
            if (text.length > MAX_TEXT_FRAME_CHARS) return null
            val data =
                try {
                    JSONObject(text)
                } catch (_: Exception) {
                    return null
                }
            return when (data.optString("type")) {
                "welcome" ->
                    RoomEvent.Welcome(
                        slot = data.optInt("slot", -1),
                        capacity = data.optInt("capacity", 0),
                        members = parseMembers(data.optJSONArray("members")),
                    )
                "join" ->
                    data.optJSONObject("member")
                        ?.let { RoomEvent.MemberJoined(parseMember(it)) }
                "leave" ->
                    RoomEvent.MemberLeft(
                        userId = data.optString("userId"),
                        slot = data.optInt("slot", -1),
                    )
                "chat" ->
                    RoomEvent.Chat(
                        userId = data.optString("userId"),
                        username = data.optString("username", "Player"),
                        text = data.optString("text").take(MAX_CHAT_CHARS),
                        atMs = data.optLong("at", 0L),
                    ).takeIf { it.text.isNotEmpty() }
                "correction" ->
                    RoomEvent.Correction(
                        seq = data.optLong("seq", 0L),
                        x = data.optDouble("x", 0.0),
                        y = data.optDouble("y", 0.0),
                        z = data.optDouble("z", 0.0),
                    )
                "anti_cheat" ->
                    RoomEvent.AntiCheat(
                        action = data.optString("action"),
                        score = data.optDouble("score", 0.0),
                    )
                else -> null
            }
        }

        private fun parseMembers(array: org.json.JSONArray?): List<RoomMemberInfo> {
            if (array == null) return emptyList()
            val out = ArrayList<RoomMemberInfo>(array.length())
            for (i in 0 until array.length()) {
                array.optJSONObject(i)?.let { out.add(parseMember(it)) }
            }
            return out
        }

        private fun parseMember(o: JSONObject): RoomMemberInfo =
            RoomMemberInfo(
                userId = o.optString("userId"),
                username = o.optString("username", "Player"),
                slot = o.optInt("slot", -1),
                character = if (o.optString("character") == "girl") "girl" else "boy",
                x = o.optDouble("x", 0.0),
                y = o.optDouble("y", 0.0),
                z = o.optDouble("z", 0.0),
                rot = o.optDouble("rot", 0.0),
            )

        private const val MAX_TEXT_FRAME_CHARS = 64 * 1024
    }
}
