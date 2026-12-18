package com.gameverse.app.game

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.view.Choreographer
import android.view.Gravity
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.text.InputFilter
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import com.gameverse.app.core.CrashCapture
import com.gameverse.app.data.settings.AppSettings
import com.gameverse.app.data.settings.GraphicsQuality
import com.gameverse.app.data.settings.SharedPrefsSettingsStore
import com.gameverse.app.data.auth.KeyStoreTokenStore
import com.gameverse.app.data.model.ApiResult
import com.gameverse.app.data.remote.HttpGameVerseApi
import com.gameverse.app.data.remote.LobbyState
import com.gameverse.app.data.room.OkHttpRoomTransport
import com.gameverse.app.data.room.RoomEvent
import com.gameverse.app.data.room.RoomMemberInfo
import com.gameverse.app.data.room.RoomProtocol
import com.gameverse.app.data.room.SnapshotPlayer
import com.gameverse.app.data.voice.VoiceSignaling
import com.gameverse.app.data.voice.WebRtcVoiceTransport
import com.gameverse.app.nativebridge.NativeRuntime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import kotlin.math.hypot
import kotlin.random.Random

/**
 * Landscape gameplay host activity.
 *
 * Engine HUD (platform-controlled, games cannot restyle/remove it):
 * floating joystick bottom-left, Run on the left, Sit bottom-right
 * corner with Jump above Sit and Lie left of Sit (64dp), contextual
 * action left of Jump / above Lie (label game-declared, hidden when
 * the game declares none), chat top-left, settings top-right,
 * mic/speaker beside chat, declared HUD elements at their anchors.
 * Controls feed the native session (NativeRuntime.setControls);
 * movement/pose/camera rules live in C++ (gv/session.hpp).
 *
 * Scope: the package scene + declared runtime kernel tick
 * natively and the Vulkan renderer presents the textured scene
 * with the GPU/CPU-skinned Boy/Girl character (device verification
 * pending). Multiplayer: on entry the host joins the game's lobby
 * over HTTP (developer-chosen size), opens the room WebSocket
 * (OkHttp), wires the chat popup to it, sends binary movement at
 * 20 Hz from the native player pose, and decodes snapshots/pong.
 * Remote players from snapshots are pushed to the native scene
 * (NativeRuntime.setRemotePlayers, stride-6 slot/x/y/z/yaw/state)
 * and rendered as CPU-skinned copies of the protected character
 * mesh posed by their replicated state; the native status line
 * reports how many remote copies were drawn.
 *
 * Lifecycle: surfaceCreated/Destroyed attach/detach Vulkan;
 * onResume starts the frame loop + AAudio, onPause stops both;
 * onDestroy with isFinishing tears the native host down.
 */
class GameActivity : ComponentActivity(), Choreographer.FrameCallback {

    private lateinit var surfaceView: GameSurfaceView
    private lateinit var statusView: TextView
    private lateinit var hudLayer: FrameLayout
    private var lastHudSignature: String = ""
    private lateinit var chatPanel: LinearLayout
    private lateinit var errorPanel: LinearLayout
    private lateinit var errorText: TextView
    private lateinit var settingsPanel: View
    private lateinit var contextButton: Button
    private lateinit var fpsView: TextView
    private val hudButtons = LinkedHashMap<String, View>()
    private var hudEditMode = false
    private var hudEditBar: LinearLayout? = null
    private var title: String = "GameVerse"
    private var character: String = "boy"
    private var gameId: String = ""
    private var lobbyId: String = ""
    private var running = false
    private var contentViewSet = false
    private var lastFrameNanos = 0L
    private var lastStatusMs = 0L
    private var fpsFrames = 0
    private var fpsWindowMs = 0L
    private var fpsValue = 0
    private var lastFallbackMs = 0L

    // Engine control state forwarded to native every frame.
    private var joyX = 0f
    private var joyY = 0f
    private var camDX = 0f
    private var camDY = 0f
    private var buttons = 0
    // Hardware keyboard/mouse (desktop-style): same package, touch
    // buttons hide while keyboard is in use, touch brings them back.
    private val keysDown = mutableSetOf<Int>()
    private var keyboardMode = false
    private var speakerMuted = false
    private var micButton: android.widget.ImageButton? = null
    private var speakerButton: android.widget.ImageButton? = null
    private lateinit var settings: AppSettings
    private var voiceTransport: WebRtcVoiceTransport? = null
    private var voiceJoined = false
    private var micMuted = true

    // ---- room session (lobby join + WebSocket chat/movement) ----
    private lateinit var chatStatus: TextView
    private lateinit var chatMessages: LinearLayout
    private lateinit var chatScroll: ScrollView
    private lateinit var chatInput: EditText
    private val roomApi = HttpGameVerseApi()
    private val roomTransport = OkHttpRoomTransport()
    private val roomScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var roomToken: String = ""
    private var roomJoined = false
    private var roomConnecting = false
    private var roomLeaving = false
    private var roomStatus = "room: not joined"
    private var ownSlot = -1
    private var roomCapacity = 0
    private val roomMembers = LinkedHashMap<String, RoomMemberInfo>()
    private val remoteSnapshots = HashMap<Int, SnapshotPlayer>()
    private var lastSnapshotTick = -1L
    private var lastAckSeq = 0L
    private var pingMs: Double? = null
    private var corrections = 0
    private var moveSeq = 0L
    private var pingSeq = 0L
    private var lastMoveMs = 0L
    private var lastPingMs = 0L
    private var lastHeartbeatMs = 0L
    private var heartbeatInFlight = false
    private var reconnectAttempt = 0
    private var reconnectJob: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CrashCapture.install(this)
        title = intent.getStringExtra(EXTRA_TITLE)?.ifEmpty { null } ?: "GameVerse"
        character = intent.getStringExtra(EXTRA_CHARACTER) ?: "boy"
        gameId = intent.getStringExtra(EXTRA_GAME_ID) ?: ""
        lobbyId = intent.getStringExtra(EXTRA_LOBBY_ID) ?: ""
        // Re-register the launch request from extras so a system
        // recreation (process death) restores native state; the
        // normal path already registered it in AppState.playGame.
        NativeRuntime.launchGame(
            intent.getStringExtra(EXTRA_PACKAGE_PATH) ?: "",
            intent.getStringExtra(EXTRA_ENTRY_SCENE) ?: "",
            character,
        )
        settings = SharedPrefsSettingsStore(this).load()
        applySettingsToNative()
        loadCharacterAsset()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        surfaceView = GameSurfaceView(this)
        surfaceView.onCameraDrag = { dx, dy ->
            camDX += dx
            camDY += dy
        }
        statusView = TextView(this).apply {
            setTextColor(Color.rgb(0xF2, 0xF2, 0xF4))
            textSize = 11f
            typeface = Typeface.MONOSPACE
            background = pillBackground()
            setPadding(dp(10), dp(6), dp(10), dp(6))
            text = ""; visibility = View.GONE
        }
        hudLayer = FrameLayout(this)
        chatPanel = buildChatPanel()
        settingsPanel = buildSettingsPanel()
        errorText = panelText("")
        errorPanel = panel().apply {
            visibility = View.GONE
            addView(panelTitle("Game could not start"))
            addView(errorText)
            addView(overlayButton("Leave game") { finish() })
        }
        contextButton = overlayButton(NativeRuntime.contextLabel().ifEmpty { "Use" }) {}
        contextButton.visibility =
            if (NativeRuntime.contextLabel().isEmpty()) View.GONE else View.VISIBLE
        bindHoldButton(contextButton, NativeRuntime.BTN_CONTEXT)
        // FPS: plain number only - no background, no round/pill
        // (owner order 2026-12-18). Shadow keeps it readable.
        fpsView = TextView(this).apply {
            setTextColor(Color.WHITE); textSize=17f
            typeface = Typeface.DEFAULT_BOLD
            setShadowLayer(6f, 0f, 2f, Color.BLACK)
            background = null; setPadding(0, 0, 0, 0)
            text="--"; visibility=if(settings.showFps) View.VISIBLE else View.GONE
        }

        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.rgb(0x12, 0x12, 0x14))
            addView(surfaceView, matchParent())
            addView(hudLayer, matchParent())
            // Chat top-left; mic + speaker beside it.
            addView(
                iconButton("hud/chat.png", "Chat") { togglePanel(chatPanel) },
                corner(Gravity.TOP or Gravity.START, 12, 12),
            )
            micButton = iconButton("hud/mic-off.png", "Voice") { onMicPressed() }
                as? android.widget.ImageButton
            addView(micButton, corner(Gravity.TOP or Gravity.START, 68, 12))
            speakerButton = iconButton("hud/speaker.png", "Speaker") {
                speakerMuted = !speakerMuted
                NativeRuntime.voiceSetSpeakerMuted(speakerMuted)
                voiceTransport?.setSpeakerMuted(speakerMuted)
                setHudIcon(speakerButton, if (speakerMuted) "hud/speaker-off.png" else "hud/speaker.png")
            } as? android.widget.ImageButton
            addView(speakerButton, corner(Gravity.TOP or Gravity.START, 124, 12))
            // Settings top-right.
            addView(
                iconButton("hud/settings.png", "Settings") {
                    togglePanel(settingsPanel)
                },
                corner(Gravity.TOP or Gravity.END, 12, 12),
            )
            addView(fpsView, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT,FrameLayout.LayoutParams.WRAP_CONTENT,Gravity.TOP or Gravity.END).apply{setMargins(dp(12),dp(64),dp(16),dp(12))})
            // Joystick bottom-left (floating, left half).
            addView(
                JoystickView(this@GameActivity) { x, y ->
                    joyX = x
                    joyY = y
                },
                FrameLayout.LayoutParams(dp(150), dp(150), Gravity.BOTTOM or Gravity.START)
                    .apply { setMargins(dp(18), dp(18), dp(18), dp(18)) },
            )
            // Run on the left side, above the joystick.
            val runButton = controlButton("hud/run.png", "Run")
            bindHoldButton(runButton, NativeRuntime.BTN_RUN)
            hudButtons["run"]=runButton
            addView(
                runButton,
                FrameLayout.LayoutParams(dp(64), dp(64), Gravity.BOTTOM or Gravity.START)
                    .apply { setMargins(dp(28), dp(18), dp(18), dp(184)) },
            )
            // Sit bottom-right corner; Jump above Sit; Lie left of Sit;
            // contextual action left of Jump, above Lie. All 64dp.
            val sitButton = controlButton("hud/sit.png", "Sit")
            bindHoldButton(sitButton, NativeRuntime.BTN_SIT)
            hudButtons["sit"]=sitButton
            addView(sitButton, bottomEnd(12, 12))
            val jumpButton = controlButton("hud/jump.png", "Jump")
            bindHoldButton(jumpButton, NativeRuntime.BTN_JUMP)
            hudButtons["jump"]=jumpButton
            addView(jumpButton, bottomEnd(12, 88))
            val lieButton = controlButton("hud/lie.png", "Lie")
            bindHoldButton(lieButton, NativeRuntime.BTN_LIE)
            hudButtons["lie"]=lieButton
            addView(lieButton, bottomEnd(88, 12))
            hudButtons["context"]=contextButton
            addView(contextButton, bottomEnd(88, 88))
            applyHudLayout()
            // Popups last (above HUD): chat top-left, settings top-right.
            addView(
                chatPanel,
                FrameLayout.LayoutParams(dp(330), FrameLayout.LayoutParams.WRAP_CONTENT,
                    Gravity.TOP or Gravity.START)
                    .apply { setMargins(dp(12), dp(68), dp(12), dp(12)) },
            )
            addView(
                errorPanel,
                FrameLayout.LayoutParams(dp(340), FrameLayout.LayoutParams.WRAP_CONTENT,
                    Gravity.CENTER)
                    .apply { setMargins(dp(12), dp(12), dp(12), dp(12)) },
            )
            addView(
                settingsPanel,
                FrameLayout.LayoutParams(dp(320), dp(360),
                    Gravity.TOP or Gravity.END)
                    .apply { setMargins(dp(12), dp(68), dp(12), dp(12)) },
            )
        }
        setContentView(root)
        surfaceView.post { applyResolution() }
        contentViewSet = true
        hideSystemBars()
        surfaceView.requestFocus()

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    chatPanel.visibility == View.VISIBLE ->
                        chatPanel.visibility = View.GONE
                    settingsPanel.visibility == View.VISIBLE ->
                        settingsPanel.visibility = View.GONE
                    else -> finish()
                }
            }
        })
        startRoomSession()
    }

    override fun onResume() {
        super.onResume()
        hideSystemBars()
        NativeRuntime.onResume()
        NativeRuntime.audioStart() // status overlay reports failure honestly
        running = true
        lastFrameNanos = 0L
        Choreographer.getInstance().postFrameCallback(this)
        // Presence expires after 15 s without heartbeat and the socket
        // may have dropped while paused: rejoin instead of sitting in
        // a dead room. No-op while connected/connecting.
        if (gameId.isNotBlank() && roomToken.isNotBlank() &&
            !roomTransport.connected && !roomConnecting &&
            reconnectJob?.isActive != true
        ) {
            joinLobbyAndConnect()
        }
    }

    override fun onPause() {
        running = false
        Choreographer.getInstance().removeFrameCallback(this)
        buttons = 0
        joyX = 0f
        joyY = 0f
        NativeRuntime.setControls(0f, 0f, 0f, 0f, 0)
        NativeRuntime.audioStop()
        NativeRuntime.onPause()
        super.onPause()
    }

    override fun onDestroy() {
        if (isFinishing) {
            roomLeaving = true
            reconnectJob?.cancel()
            roomTransport.disconnect(sendLeave = true)
            if (roomJoined && gameId.isNotBlank() && roomToken.isNotBlank()) {
                // Free the lobby seat now instead of waiting for the
                // 15 s presence expiry. Fire-and-forget on a raw
                // thread: roomScope is about to be cancelled.
                val token = roomToken
                val id = gameId
                Thread { roomApi.lobbyLeave(token, id) }.start()
            }
            roomJoined = false
            voiceTransport?.leave()
            voiceJoined = false
            NativeRuntime.voiceLeave()
            NativeRuntime.setRemotePlayers(FloatArray(0))
            NativeRuntime.onDestroy()
        }
        roomScope.cancel()
        super.onDestroy()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    override fun doFrame(frameTimeNanos: Long) {
        if (!running) return
        val dt = if (lastFrameNanos == 0L) {
            0f
        } else {
            (frameTimeNanos - lastFrameNanos) / 1_000_000_000f
        }
        lastFrameNanos = frameTimeNanos

        var effJoyX = joyX; var effJoyY = joyY; var effButtons = buttons
        if (keyboardMode) {
            effJoyX = (if (keysDown.contains(android.view.KeyEvent.KEYCODE_D) || keysDown.contains(android.view.KeyEvent.KEYCODE_DPAD_RIGHT)) 0.8f else 0f) -
                      (if (keysDown.contains(android.view.KeyEvent.KEYCODE_A) || keysDown.contains(android.view.KeyEvent.KEYCODE_DPAD_LEFT)) 0.8f else 0f)
            effJoyY = (if (keysDown.contains(android.view.KeyEvent.KEYCODE_W) || keysDown.contains(android.view.KeyEvent.KEYCODE_DPAD_UP)) 0.8f else 0f) -
                      (if (keysDown.contains(android.view.KeyEvent.KEYCODE_S) || keysDown.contains(android.view.KeyEvent.KEYCODE_DPAD_DOWN)) 0.8f else 0f)
            if (keysDown.contains(android.view.KeyEvent.KEYCODE_SHIFT_LEFT) || keysDown.contains(android.view.KeyEvent.KEYCODE_SHIFT_RIGHT)) { effJoyX *= 1.25f; effJoyY *= 1.25f }
            if (keysDown.contains(android.view.KeyEvent.KEYCODE_SPACE)) effButtons = effButtons or NativeRuntime.BTN_JUMP
            if (keysDown.contains(android.view.KeyEvent.KEYCODE_E)) effButtons = effButtons or NativeRuntime.BTN_CONTEXT
        }
        NativeRuntime.setControls(effJoyX, effJoyY, camDX, camDY, effButtons)
        camDX = 0f
        camDY = 0f

        if (surfaceView.surfaceAlive) {
            val drawResult = try {
                NativeRuntime.renderFrame(dt)
            } catch (e: Throwable) {
                // A Java-side failure in the frame loop must show its
                // reason in-app, not close the app silently.
                running = false
                showError("Frame error: ${e.message ?: e.javaClass.simpleName}")
                return
            }
            when (drawResult) {
                // CPU fallback only when Vulkan itself is unavailable.
                // On DRAW_ERROR the swapchain still owns the surface;
                // lockCanvas() would fight the Vulkan consumer (and can
                // crash on some drivers) -- the status line shows the
                // error instead.
                NativeRuntime.DRAW_UNAVAILABLE -> {
                    val now = System.currentTimeMillis()
                    if (now - lastFallbackMs > 500) {
                        lastFallbackMs = now
                        surfaceView.drawFallback(title, NativeRuntime.rendererStatus())
                    }
                }
                NativeRuntime.DRAW_ERROR -> {
                    // Swapchain owns the surface, so no lockCanvas;
                    // show the native reason in the HUD instead.
                    showError(NativeRuntime.rendererStatus())
                }
                NativeRuntime.DRAW_OK -> {
                    if (errorPanel.visibility == View.VISIBLE) {
                        errorPanel.visibility = View.GONE
                    }
                }
                else -> Unit // not ready yet (surface settling)
            }
        }

        val nowMs = System.currentTimeMillis()
        fpsFrames++
        if (fpsWindowMs == 0L) fpsWindowMs = nowMs
        if (nowMs - fpsWindowMs >= 500) {
            fpsValue = (fpsFrames * 1000 / (nowMs - fpsWindowMs)).toInt()
            fpsFrames = 0; fpsWindowMs = nowMs
        }
        tickRoom(nowMs)
        if (nowMs - lastStatusMs > 400) {
            lastStatusMs = nowMs
            fpsView.visibility=if(settings.showFps) View.VISIBLE else View.GONE
            if(settings.showFps) fpsView.text="$fpsValue"
            refreshDeclaredHud()
            val label = NativeRuntime.contextLabel()
            contextButton.visibility = if (label.isEmpty()) View.GONE else View.VISIBLE
            if (label.isNotEmpty()) contextButton.text = label
        }
        Choreographer.getInstance().postFrameCallback(this)
    }

    private fun showError(reason: String) {
        if (errorText.text.toString() != reason) errorText.text = reason
        errorPanel.visibility = View.VISIBLE
    }

    // ---- declared HUD (game slots at anchors; engine owns layout) ----

    private fun refreshDeclaredHud() {
        val elements = try {
            JSONArray(NativeRuntime.hudJson())
        } catch (e: Exception) {
            JSONArray()
        }
        // Rebuild only when declared set/values change, so extra
        // buttons stay touchable between refresh ticks.
        val signature = elements.toString()
        if (signature == lastHudSignature) return
        lastHudSignature = signature
        hudLayer.removeAllViews()
        // Stack same-anchor elements vertically.
        val perAnchor = mutableMapOf<String, Int>()
        for (i in 0 until elements.length()) {
            val el = elements.optJSONObject(i) ?: continue
            val kind = el.optString("kind")
            val label = el.optString("label")
            val anchor = el.optString("anchor", "top-center")
            val value = el.optDouble("value", 0.0)
            val max = el.optDouble("max", 0.0)
            val text = when (kind) {
                "bar" -> if (max > 0) {
                    "$label ${value.toInt()}/${max.toInt()}"
                } else {
                    "$label ${value.toInt()}"
                }
                "counter", "chip" -> "$label ${value.toInt()}"
                else -> label
            }
            if (kind == "button") {
                val btn = TextView(this).apply {
                    setTextColor(Color.WHITE); textSize = 14f
                    background = pillBackground()
                    setPadding(dp(16), dp(10), dp(16), dp(10))
                    this.text = label.ifEmpty { el.optString("id") }
                    isClickable = true
                    setOnTouchListener { v, e ->
                        if (e.action == android.view.MotionEvent.ACTION_DOWN) {
                            v.alpha = 0.7f
                            NativeRuntime.pressHudButton(el.optString("id"))
                        } else if (e.action == android.view.MotionEvent.ACTION_UP ||
                            e.action == android.view.MotionEvent.ACTION_CANCEL) v.alpha = 1f
                        true
                    }
                }
                val btnIndex = perAnchor.getOrDefault(anchor, 0)
                perAnchor[anchor] = btnIndex + 1
                val gravity = when (anchor) {
                    "top-left" -> Gravity.TOP or Gravity.START
                    "top-right" -> Gravity.TOP or Gravity.END
                    "bottom-left" -> Gravity.BOTTOM or Gravity.START
                    "bottom-center" -> Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                    "center" -> Gravity.CENTER
                    else -> Gravity.BOTTOM or Gravity.END
                }
                val top = if (gravity and Gravity.TOP != 0) dp(64 + btnIndex * 52) else dp(12)
                val bottom = if (gravity and Gravity.BOTTOM != 0) dp(170 + btnIndex * 52) else dp(12)
                hudLayer.addView(btn, FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT, gravity,
                ).apply { setMargins(dp(12), top, dp(12), bottom) })
                continue
            }
            val chip = TextView(this).apply {
                setTextColor(Color.rgb(0xF2, 0xF2, 0xF4))
                textSize = 13f
                background = pillBackground()
                setPadding(dp(10), dp(5), dp(10), dp(5))
                this.text = text
            }
            val index = perAnchor.getOrDefault(anchor, 0)
            perAnchor[anchor] = index + 1
            val gravity = when (anchor) {
                "top-left" -> Gravity.TOP or Gravity.START
                "top-right" -> Gravity.TOP or Gravity.END
                "bottom-left" -> Gravity.BOTTOM or Gravity.START
                "bottom-right" -> Gravity.BOTTOM or Gravity.END
                "bottom-center" -> Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                "center" -> Gravity.CENTER
                else -> Gravity.TOP or Gravity.CENTER_HORIZONTAL
            }
            val top = if (gravity and Gravity.TOP != 0) dp(64 + index * 36) else dp(12)
            val bottom = if (gravity and Gravity.BOTTOM != 0) dp(170 + index * 36) else dp(12)
            hudLayer.addView(
                chip,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    gravity,
                ).apply { setMargins(dp(12), top, dp(12), bottom) },
            )
        }
    }

    // ---- chat / settings popups ----

    private fun buildChatPanel(): LinearLayout = panel().apply {
        visibility = View.GONE
        addView(panelTitle("Room chat"))
        chatStatus = panelText("Connecting to room…")
        addView(chatStatus)
        chatMessages = LinearLayout(this@GameActivity).apply {
            orientation = LinearLayout.VERTICAL
        }
        chatScroll = ScrollView(this@GameActivity).apply {
            addView(chatMessages)
        }
        addView(
            chatScroll,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(170),
            ),
        )
        chatInput = EditText(this@GameActivity).apply {
            hint = "Message…"
            setTextColor(Color.rgb(0xF2, 0xF2, 0xF4))
            setHintTextColor(Color.rgb(0xA7, 0xA7, 0xB0))
            textSize = 14f
            isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_SEND
            // Server cap is 300 chars; enforce the same bound here.
            filters = arrayOf(InputFilter.LengthFilter(OkHttpRoomTransport.MAX_CHAT_CHARS))
            background = pillBackground()
            setPadding(dp(10), dp(8), dp(10), dp(8))
            setOnEditorActionListener { _, actionId, event ->
                val enter = event?.keyCode == KeyEvent.KEYCODE_ENTER &&
                    event.action == KeyEvent.ACTION_DOWN
                if (actionId == EditorInfo.IME_ACTION_SEND || enter) {
                    sendChatFromInput()
                    true
                } else {
                    false
                }
            }
        }
        val inputRow = LinearLayout(this@GameActivity).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(
                chatInput,
                LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f,
                ).apply { setMargins(0, dp(6), dp(6), 0) },
            )
            addView(
                overlayButton("Send") { sendChatFromInput() },
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply { setMargins(0, dp(6), 0, 0) },
            )
        }
        addView(inputRow)
        addView(overlayButton("Close") { visibility = View.GONE })
    }

    private fun sendChatFromInput() {
        val text = chatInput.text.toString().trim()
        if (text.isEmpty()) return
        if (!roomTransport.connected) {
            // Keep the draft; never pretend it was sent.
            setChatStatus("Not connected — message not sent. $roomStatus")
            return
        }
        if (roomTransport.sendChat(text)) {
            // The server broadcasts to the whole lobby including us;
            // the message appears when that echo arrives.
            chatInput.setText("")
        } else {
            setChatStatus("Could not send — try again. $roomStatus")
        }
    }

    private fun setChatStatus(text: String) {
        if (::chatStatus.isInitialized) chatStatus.text = text
    }

    private fun appendChatLine(text: String, system: Boolean = false) {
        if (!::chatMessages.isInitialized) return
        val line = TextView(this).apply {
            this.text = text
            textSize = 13f
            setTextColor(
                if (system) {
                    Color.rgb(0xA7, 0xA7, 0xB0)
                } else {
                    Color.rgb(0xF2, 0xF2, 0xF4)
                },
            )
            if (system) setTypeface(typeface, Typeface.ITALIC)
            setPadding(0, dp(2), 0, dp(2))
        }
        chatMessages.addView(line)
        while (chatMessages.childCount > MAX_CHAT_LINES) {
            chatMessages.removeViewAt(0)
        }
        chatScroll.post { chatScroll.fullScroll(View.FOCUS_DOWN) }
    }

    // In-game settings: ONLY exit, sensitivity, camera zoom,
    // graphics, FPS show, custom HUD (owner order 2026-12-18).
    // Premium brand panel: Deep Black/Charcoal, Electric Purple,
    // Neon Blue, Neutral Gray (GameVerse-Brand tokens).
    private fun buildSettingsPanel(): View {
        val inner = panel().apply {
        visibility = View.GONE
        elevation = dp(18).toFloat()
        background = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(Color.rgb(0x15, 0x18, 0x21), Color.rgb(0x0B, 0x0D, 0x12)),
        ).apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(24).toFloat()
            setStroke(dp(1), Color.rgb(0x2A, 0x31, 0x45))
        }
        setPadding(dp(16), dp(14), dp(16), dp(16))

        fun card(): LinearLayout = LinearLayout(this@GameActivity).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(16).toFloat()
                setColor(Color.argb(0xCC, 0x1D, 0x23, 0x33))
                setStroke(dp(1), Color.rgb(0x2A, 0x31, 0x45))
            }
            setPadding(dp(14), dp(12), dp(14), dp(12))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { setMargins(0, dp(8), 0, 0) }
        }
        fun optionLabel(text: String) = TextView(this@GameActivity).apply {
            this.text = text
            setTextColor(Color.WHITE)
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            letterSpacing = 0.02f
        }
        fun valueChip() = TextView(this@GameActivity).apply {
            setTextColor(Color.rgb(0x35, 0xC8, 0xFF))
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(999).toFloat()
                setColor(Color.argb(0x33, 0x76, 0x57, 0xFF))
                setStroke(dp(1), Color.argb(0x88, 0x76, 0x57, 0xFF))
            }
            setPadding(dp(10), dp(3), dp(10), dp(3))
        }
        fun labelRow(label: String, chip: TextView) =
            LinearLayout(this@GameActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(optionLabel(label), LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                addView(chip)
            }

        // Header: title + exit (top, owner rule).
        val headRow = LinearLayout(this@GameActivity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            val titles = LinearLayout(this@GameActivity).apply {
                orientation = LinearLayout.VERTICAL
                addView(TextView(this@GameActivity).apply {
                    text = "Settings"
                    setTextColor(Color.WHITE)
                    textSize = 19f
                    typeface = Typeface.DEFAULT_BOLD
                    letterSpacing = 0.01f
                })
                addView(TextView(this@GameActivity).apply {
                    text = "GAME"
                    setTextColor(Color.rgb(0x35, 0xC8, 0xFF))
                    textSize = 10f
                    typeface = Typeface.DEFAULT_BOLD
                    letterSpacing = 0.28f
                })
            }
            addView(titles, LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            val exit = iconButton("hud/exit.png", "Exit") { finish() }
            exit.background = null
            addView(exit, LinearLayout.LayoutParams(dp(44), dp(44)))
        }
        addView(headRow)
        // Accent divider.
        addView(View(this@GameActivity).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(Color.rgb(0x76, 0x57, 0xFF), Color.rgb(0x35, 0xC8, 0xFF)),
            ).apply { cornerRadius = dp(999).toFloat() }
            layoutParams = LinearLayout.LayoutParams(dp(56), dp(3))
                .apply { setMargins(0, dp(10), 0, dp(2)) }
        })

        fun slider(label: String, min: Int, max: Int, get: () -> Int, set: (Int) -> Unit) {
            val chip = valueChip()
            fun refresh() { chip.text = "${get()}%" }
            refresh()
            addView(card().apply {
                addView(labelRow(label, chip))
                addView(SeekBar(this@GameActivity).apply {
                    this.max = max - min
                    progress = get() - min
                    progressTintList = ColorStateList.valueOf(Color.rgb(0x76, 0x57, 0xFF))
                    progressBackgroundTintList =
                        ColorStateList.valueOf(Color.rgb(0x2A, 0x31, 0x45))
                    thumbTintList = ColorStateList.valueOf(Color.rgb(0x35, 0xC8, 0xFF))
                    setPadding(dp(2), dp(10), dp(2), 0)
                    setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                        override fun onProgressChanged(sb: SeekBar?, v: Int, user: Boolean) {
                            if (user) { set(min + v); saveAndApplySettings(); refresh() }
                        }
                        override fun onStartTrackingTouch(sb: SeekBar?) {}
                        override fun onStopTrackingTouch(sb: SeekBar?) {}
                    })
                })
            })
        }
        slider("Sensitivity", 20, 300, { settings.cameraSensitivityPercent }) {
            settings = settings.copy(cameraSensitivityPercent = it)
        }
        slider("Camera zoom", 33, 133, { settings.cameraDistancePercent }) {
            settings = settings.copy(cameraDistancePercent = it)
        }

        // Graphics: segmented Low / High / Ultra.
        val segButtons = mutableListOf<TextView>()
        fun refreshGraphics() {
            val values = listOf(GraphicsQuality.LOW, GraphicsQuality.HIGH, GraphicsQuality.ULTRA)
            segButtons.forEachIndexed { i, b ->
                val selected = settings.graphicsQuality == values[i]
                b.setTextColor(if (selected) Color.WHITE else Color.rgb(0x92, 0x98, 0xA5))
                b.background = if (selected) GradientDrawable(
                    GradientDrawable.Orientation.LEFT_RIGHT,
                    intArrayOf(Color.rgb(0x76, 0x57, 0xFF), Color.rgb(0x35, 0xC8, 0xFF)),
                ).apply { cornerRadius = dp(12).toFloat() }
                else GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(12).toFloat()
                    setColor(Color.argb(0x55, 0x0B, 0x0D, 0x12))
                }
            }
        }
        addView(card().apply {
            addView(optionLabel("Graphics"))
            val seg = LinearLayout(this@GameActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, dp(10), 0, 0)
            }
            listOf(
                "Low" to GraphicsQuality.LOW,
                "High" to GraphicsQuality.HIGH,
                "Ultra" to GraphicsQuality.ULTRA,
            ).forEach { (label, value) ->
                val b = TextView(this@GameActivity).apply {
                    text = label
                    textSize = 13f
                    typeface = Typeface.DEFAULT_BOLD
                    gravity = Gravity.CENTER
                    setPadding(0, dp(9), 0, dp(9))
                    isClickable = true
                    setOnClickListener {
                        settings = settings.copy(graphicsQuality = value)
                        saveAndApplySettings(); refreshGraphics()
                    }
                }
                segButtons += b
                seg.addView(b, LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f,
                ).apply { setMargins(dp(3), 0, dp(3), 0) })
            }
            addView(seg)
        })
        refreshGraphics()

        // Show FPS: label + toggle pill.
        val fpsToggle = TextView(this@GameActivity).apply {
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(dp(14), dp(6), dp(14), dp(6))
            isClickable = true
        }
        fun refreshFps() {
            val on = settings.showFps
            fpsToggle.text = if (on) "ON" else "OFF"
            fpsToggle.setTextColor(if (on) Color.WHITE else Color.rgb(0x92, 0x98, 0xA5))
            fpsToggle.background = if (on) GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(Color.rgb(0x76, 0x57, 0xFF), Color.rgb(0x35, 0xC8, 0xFF)),
            ).apply { cornerRadius = dp(999).toFloat() }
            else GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(999).toFloat()
                setColor(Color.argb(0x55, 0x0B, 0x0D, 0x12))
                setStroke(dp(1), Color.rgb(0x2A, 0x31, 0x45))
            }
        }
        fpsToggle.setOnClickListener {
            settings = settings.copy(showFps = !settings.showFps)
            saveAndApplySettings(); refreshFps(); fpsView.visibility = if (settings.showFps) View.VISIBLE else View.GONE; if (settings.showFps) fpsView.text = "$fpsValue"
        }
        refreshFps()
        addView(card().apply {
            addView(LinearLayout(this@GameActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(optionLabel("Show FPS"), LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                addView(fpsToggle)
            })
        })

        // Custom HUD: full-width row, press glow only (no scale).
        addView(card().apply {
            isClickable = true
            background = android.graphics.drawable.StateListDrawable().apply {
                fun shape(fill: Int, stroke: Int) = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(16).toFloat()
                    setColor(fill); setStroke(dp(1), stroke)
                }
                addState(intArrayOf(android.R.attr.state_pressed),
                    shape(Color.argb(0x55, 0x76, 0x57, 0xFF), Color.rgb(0x35, 0xC8, 0xFF)))
                addState(intArrayOf(),
                    shape(Color.argb(0xCC, 0x1D, 0x23, 0x33), Color.rgb(0x2A, 0x31, 0x45)))
            }
            setOnClickListener { startHudEdit() }
            addView(LinearLayout(this@GameActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(optionLabel("Custom HUD"), LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                addView(TextView(this@GameActivity).apply {
                    text = "›"
                    setTextColor(Color.rgb(0x35, 0xC8, 0xFF))
                    textSize = 22f
                    typeface = Typeface.DEFAULT_BOLD
                })
            })
        })
        // Restored options (owner 2026-12-18: too many removed).
        slider("Resolution", 50, 100, { settings.resolutionPercent }) {
            settings = settings.copy(resolutionPercent = it); applyResolution()
        }
        slider("Volume", 0, 100, { settings.volumePercent }) {
            settings = settings.copy(volumePercent = it)
        }
        fun toggleRow(label: String, get: () -> Boolean, set: (Boolean) -> Unit) {
            val t = TextView(this@GameActivity).apply {
                textSize = 12f; typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER; setPadding(dp(14), dp(6), dp(14), dp(6)); isClickable = true
            }
            fun refresh() {
                val on = get(); t.text = if (on) "ON" else "OFF"
                t.setTextColor(if (on) Color.WHITE else Color.rgb(0x92, 0x98, 0xA5))
                t.background = if (on) GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                    intArrayOf(Color.rgb(0x76, 0x57, 0xFF), Color.rgb(0x35, 0xC8, 0xFF))).apply { cornerRadius = dp(999).toFloat() }
                else GradientDrawable().apply { shape = GradientDrawable.RECTANGLE; cornerRadius = dp(999).toFloat()
                    setColor(Color.argb(0x55, 0x0B, 0x0D, 0x12)); setStroke(dp(1), Color.rgb(0x2A, 0x31, 0x45)) }
            }
            t.setOnClickListener { set(!get()); saveAndApplySettings(); refresh() }
            refresh()
            addView(card().apply { addView(LinearLayout(this@GameActivity).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                addView(optionLabel(label), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                addView(t)
            }) })
        }
        toggleRow("Camera follow", { settings.smoothCameraFollow }) { settings = settings.copy(smoothCameraFollow = it) }
        toggleRow("Invert camera", { settings.invertCamera }) { settings = settings.copy(invertCamera = it) }
        toggleRow("Sound", { settings.soundEffectsEnabled }) { settings = settings.copy(soundEffectsEnabled = it) }
        toggleRow("Music", { settings.musicEnabled }) { settings = settings.copy(musicEnabled = it) }
        toggleRow("Voice mic", { settings.voiceEnabled }) { settings = settings.copy(voiceEnabled = it) }
        }
        return android.widget.ScrollView(this).apply {
            visibility = View.GONE; isFillViewport = false
            addView(inner)
        }
    }

    private fun togglePanel(panel: View) {
        val show = panel.visibility != View.VISIBLE
        chatPanel.visibility = View.GONE
        settingsPanel.visibility = View.GONE
        if (show) panel.visibility = View.VISIBLE
    }

    private fun panel(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = pillBackground()
        setPadding(dp(14), dp(12), dp(14), dp(12))
    }

    private fun panelTitle(text: String): TextView = TextView(this).apply {
        this.text = text
        setTextColor(Color.rgb(0xF2, 0xF2, 0xF4))
        textSize = 16f
        setPadding(0, 0, 0, dp(8))
    }

    private fun panelText(text: String): TextView = TextView(this).apply {
        this.text = text
        setTextColor(Color.rgb(0xC9, 0xC9, 0xD1))
        textSize = 13f
        setPadding(0, 0, 0, dp(10))
    }

    // ---- room session: lobby join, WebSocket, chat, movement ----

    private fun startRoomSession() {
        if (gameId.isBlank()) {
            roomStatus = "room: offline (no game)"
            setChatStatus(
                "No game loaded (host test), so there is no room. " +
                    "Play a published game to use room chat.",
            )
            return
        }
        roomToken = KeyStoreTokenStore(this).load() ?: ""
        if (roomToken.isBlank()) {
            roomStatus = "room: sign in required"
            setChatStatus("Sign in to join the room and use chat.")
            return
        }
        joinLobbyAndConnect()
    }

    /**
     * HTTP lobby join first (server assigns the lobby/slot and only
     * then accepts the socket upgrade), then open the WebSocket.
     * A lobbyId from the intent targets a private/party room;
     * otherwise plain matchmaking fills the fullest lobby with space.
     */
    private fun joinLobbyAndConnect() {
        if (roomLeaving || roomConnecting || gameId.isBlank() ||
            roomToken.isBlank()
        ) {
            return
        }
        roomConnecting = true
        roomStatus = "room: joining lobby…"
        setChatStatus("Joining lobby…")
        val pose = NativeRuntime.playerPose()
        val targetedLobbyId = lobbyId
        roomScope.launch {
            val result = withContext(Dispatchers.IO) {
                roomApi.lobbyJoin(
                    roomToken, gameId, character,
                    pose[0], pose[1], pose[2], pose[3],
                    lobbyId = targetedLobbyId,
                )
            }
            roomConnecting = false
            if (roomLeaving) return@launch
            when (result) {
                is ApiResult.Ok -> {
                    applyLobbyState(result.value)
                    connectRoomSocket(result.value.wsUrl)
                }
                is ApiResult.Err -> {
                    roomJoined = false
                    roomStatus = "room: ${result.message}"
                    setChatStatus("Could not join lobby: ${result.message}")
                    // 401/404 will not fix themselves by retrying.
                    if (result.httpStatus != 401 && result.httpStatus != 404) {
                        scheduleRoomReconnect()
                    }
                }
            }
        }
    }

    private fun applyLobbyState(state: LobbyState) {
        roomJoined = true
        lobbyId = state.lobbyId
        ownSlot = state.slot
        roomCapacity = state.capacity
        roomMembers.clear()
        for (member in state.members) {
            roomMembers[member.userId] = RoomMemberInfo(
                member.userId, member.username, member.slot,
                member.character, member.x, member.y, member.z, member.rot,
            )
        }
        lastHeartbeatMs = System.currentTimeMillis()
    }

    private fun connectRoomSocket(wsUrl: String?) {
        roomStatus = "room: connecting…"
        setChatStatus("Connecting to room…")
        val started = roomTransport.connect(
            gameId, lobbyId, roomToken, wsUrl,
        ) { event ->
            // Transport thread -> UI thread for all view/state work.
            runOnUiThread { onRoomEvent(event) }
        }
        if (!started) {
            roomStatus = "room: could not start connection"
            setChatStatus("Could not start the room connection.")
            scheduleRoomReconnect()
        }
    }

    private fun onRoomEvent(event: RoomEvent) {
        if (roomLeaving) return
        when (event) {
            RoomEvent.Opened -> {
                reconnectAttempt = 0
                roomStatus = "room: connected"
                setChatStatus(roomStatusLine())
            }
            is RoomEvent.Welcome -> {
                ownSlot = event.slot
                roomCapacity = event.capacity
                roomMembers.clear()
                for (member in event.members) {
                    roomMembers[member.userId] = member
                }
                remoteSnapshots.clear()
                pushRemotePlayers()
                lastSnapshotTick = -1L
                roomStatus = "room: connected"
                setChatStatus(roomStatusLine())
                appendChatLine(
                    "Connected — ${event.members.size} in room " +
                        "(slot ${event.slot + 1}/${event.capacity})",
                    system = true,
                )
            }
            is RoomEvent.MemberJoined -> {
                roomMembers[event.member.userId] = event.member
                appendChatLine("${event.member.username} joined", system = true)
                setChatStatus(roomStatusLine())
            }
            is RoomEvent.MemberLeft -> {
                val name = roomMembers.remove(event.userId)?.username
                remoteSnapshots.remove(event.slot)
                pushRemotePlayers()
                if (name != null) appendChatLine("$name left", system = true)
                setChatStatus(roomStatusLine())
            }
            is RoomEvent.Chat ->
                appendChatLine("${event.username}: ${event.text}")
            is RoomEvent.Correction -> {
                // Authoritative position differs from ours. There is
                // no native set-position bridge yet, so count it and
                // keep sending the real pose; never fake a teleport.
                corrections++
            }
            is RoomEvent.Snapshot -> {
                if (event.tick > lastSnapshotTick) {
                    lastSnapshotTick = event.tick
                    // Snapshot is the authoritative player set:
                    // rebuild so departed slots vanish even without
                    // a MemberLeft, then push to the native scene.
                    remoteSnapshots.clear()
                    for (player in event.players) {
                        if (player.slot == ownSlot) {
                            lastAckSeq = player.ackSeq
                        } else {
                            remoteSnapshots[player.slot] = player
                        }
                    }
                    pushRemotePlayers()
                }
            }
            is RoomEvent.Pong -> pingMs = event.rttMs
            is RoomEvent.AntiCheat -> {
                appendChatLine(
                    "Server anti-cheat: ${event.action} " +
                        "(score ${event.score.toInt()})",
                    system = true,
                )
            }
            is RoomEvent.Closed -> {
                remoteSnapshots.clear()
                pushRemotePlayers()
                roomStatus = "room: disconnected"
                setChatStatus("Disconnected from room. Reconnecting…")
                scheduleRoomReconnect()
            }
            is RoomEvent.Failure -> {
                remoteSnapshots.clear()
                pushRemotePlayers()
                roomStatus = "room: ${event.message}"
                setChatStatus("${event.message}. Reconnecting…")
                if (event.httpStatus != 401) scheduleRoomReconnect()
            }
        }
    }

    /** Exponential backoff + jitter, same shape as the Capacitor client. */
    private fun scheduleRoomReconnect() {
        if (roomLeaving || gameId.isBlank() || roomToken.isBlank()) return
        if (reconnectJob?.isActive == true || roomConnecting) return
        val delayMs = minOf(15_000L, 500L shl minOf(reconnectAttempt, 5)) +
            Random.nextLong(0, 500)
        reconnectAttempt++
        reconnectJob = roomScope.launch {
            delay(delayMs)
            // Re-join the lobby first: presence may have expired or
            // the seat may have been rebalanced while we were gone.
            joinLobbyAndConnect()
        }
    }

    /**
     * Per-frame room timers: 20 Hz binary movement, 2 s protocol
     * ping, 5 s lobby heartbeat (presence expires at 15 s; heartbeat
     * may rebalance us into a fuller lobby, which means a new socket).
     */
    private fun tickRoom(nowMs: Long) {
        if (!roomJoined || roomLeaving) return
        if (roomTransport.connected && nowMs - lastMoveMs >= MOVE_INTERVAL_MS) {
            lastMoveMs = nowMs
            val pose = NativeRuntime.playerPose()
            roomTransport.sendBinary(
                RoomProtocol.encodeMove(
                    seq = ++moveSeq,
                    state = movementState(),
                    x = pose[0].toFloat(),
                    y = pose[1].toFloat(),
                    z = pose[2].toFloat(),
                    rot = pose[3].toFloat(),
                ),
            )
        }
        if (roomTransport.connected && nowMs - lastPingMs >= PING_INTERVAL_MS) {
            lastPingMs = nowMs
            roomTransport.sendBinary(
                RoomProtocol.encodePing(++pingSeq, nowMs.toDouble()),
            )
        }
        if (!heartbeatInFlight && nowMs - lastHeartbeatMs >= HEARTBEAT_INTERVAL_MS) {
            lastHeartbeatMs = nowMs
            heartbeatInFlight = true
            val pose = NativeRuntime.playerPose()
            val previousLobbyId = lobbyId
            roomScope.launch {
                val result = withContext(Dispatchers.IO) {
                    roomApi.lobbyHeartbeat(
                        roomToken, gameId, character,
                        pose[0], pose[1], pose[2], pose[3],
                    )
                }
                heartbeatInFlight = false
                if (roomLeaving) return@launch
                when (result) {
                    is ApiResult.Ok -> {
                        applyLobbyState(result.value)
                        if (result.value.lobbyId != previousLobbyId) {
                            appendChatLine(
                                "Moved to a fuller room", system = true,
                            )
                            connectRoomSocket(result.value.wsUrl)
                        }
                    }
                    is ApiResult.Err -> {
                        // 409 = seat expired/rebalanced away: rejoin.
                        if (result.httpStatus == 409) {
                            roomJoined = false
                            roomTransport.disconnect(sendLeave = false)
                            joinLobbyAndConnect()
                        }
                    }
                }
            }
        }
    }

    /** Movement state byte from engine controls (Capacitor parity). */
    /**
     * Push the tracked remote snapshot set to the native scene as
     * stride-6 floats (slot, x, y, z, yaw, state). Empty set clears
     * the native avatars. Own slot is never included.
     */
    private fun pushRemotePlayers() {
        val packed =
            FloatArray(remoteSnapshots.size * NativeRuntime.REMOTE_STRIDE)
        var i = 0
        for (player in remoteSnapshots.values.sortedBy { it.slot }) {
            packed[i++] = player.slot.toFloat()
            packed[i++] = player.x
            packed[i++] = player.y
            packed[i++] = player.z
            packed[i++] = player.rot
            packed[i++] = player.state.toFloat()
        }
        NativeRuntime.setRemotePlayers(packed)
    }

    private fun movementState(): Int = when {
        buttons and NativeRuntime.BTN_SIT != 0 -> RoomProtocol.STATE_SIT
        buttons and NativeRuntime.BTN_LIE != 0 -> RoomProtocol.STATE_LIE
        buttons and NativeRuntime.BTN_JUMP != 0 -> RoomProtocol.STATE_AIRBORNE
        buttons and NativeRuntime.BTN_RUN != 0 ||
            hypot(joyX, joyY) > 0.92f -> RoomProtocol.STATE_SPRINT
        hypot(joyX, joyY) > 0.05f -> RoomProtocol.STATE_MOVE
        else -> RoomProtocol.STATE_IDLE
    }

    private fun roomStatusLine(): String {
        if (!roomTransport.connected) return roomStatus
        val slot = if (ownSlot >= 0 && roomCapacity > 0) {
            " slot ${ownSlot + 1}/$roomCapacity"
        } else {
            ""
        }
        val ping = pingMs?.let { " • ${it.toInt()}ms" } ?: ""
        return "room: connected$slot • ${roomMembers.size} in room" +
            " • ${remoteSnapshots.size} remote$ping"
    }

    // ---- voice ----

    private fun onMicPressed() {
        if (!settings.voiceEnabled) return
        val granted = checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        if (!granted) {
            // Ask first; voice never starts without permission.
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQ_MIC)
            return
        }
        joinOrToggleMute()
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<String>,
        grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_MIC &&
            grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED
        ) {
            joinOrToggleMute()
        }
    }

    private fun joinOrToggleMute() {
        val token = KeyStoreTokenStore(this).load()
        if (token.isNullOrBlank() || lobbyId.isBlank()) return
        val transport = voiceTransport ?: WebRtcVoiceTransport(
            this,
            VoiceSignaling(HttpGameVerseApi(), token),
        ) { NativeRuntime.playerPosition() }.also { voiceTransport = it }
        if (!voiceJoined) {
            voiceJoined = transport.join(gameId, lobbyId)
            NativeRuntime.voiceJoin(gameId, lobbyId, micPermission = true)
        }
        if (voiceJoined) {
            micMuted = !micMuted
            transport.setMicMuted(micMuted)
            NativeRuntime.voiceSetMuted(micMuted)
            setHudIcon(micButton, if (micMuted) "hud/mic-off.png" else "hud/mic.png")
        }
    }

    // ---- settings / character asset ----

    private fun applySettingsToNative() {
        val tier = when (settings.graphicsQuality) {
            GraphicsQuality.LOW -> NativeRuntime.QUALITY_LOW
            GraphicsQuality.HIGH -> NativeRuntime.QUALITY_HIGH
            GraphicsQuality.ULTRA -> NativeRuntime.QUALITY_ULTRA
        }
        NativeRuntime.setSettings(
            qualityTier = tier,
            cameraPercent = settings.cameraDistancePercent.toFloat(),
            sensitivity = settings.cameraSensitivityPercent / 100f,
            follow = settings.smoothCameraFollow,
            voiceEnabled = settings.voiceEnabled,
            invertCamera = settings.invertCamera,
        )
    }

    private fun saveAndApplySettings() {
        SharedPrefsSettingsStore(this).save(settings)
        applySettingsToNative()
    }

    private fun loadCharacterAsset() {
        // Protected Boy/Girl asset from APK assets (single source in
        // apps/android/www/assets, bundled via gradle sourceSets).
        val path = if (character == "girl") {
            "girl-rigged.gvchar"
        } else {
            "boy-rigged.gvchar"
        }
        try {
            val bytes = assets.open(path).use { it.readBytes() }
            NativeRuntime.loadCharacter(bytes)
        } catch (e: Exception) {
            // Status line reports the native character state; a
            // missing asset must not crash the host.
        }
        // Decoded atlas texture (RGBA8) for the skinned character.
        try {
            val atlasPath = if (character == "girl") {
                "girl-rigged.webp"
            } else {
                "boy-rigged.webp"
            }
            val bitmap = assets.open(atlasPath).use {
                android.graphics.BitmapFactory.decodeStream(it)
            }
            if (bitmap != null) {
                val pixels = IntArray(bitmap.width * bitmap.height)
                bitmap.getPixels(
                    pixels, 0, bitmap.width, 0, 0,
                    bitmap.width, bitmap.height,
                )
                val rgba = ByteArray(pixels.size * 4)
                for (i in pixels.indices) {
                    val px = pixels[i]
                    rgba[i * 4] = (px shr 16).toByte()
                    rgba[i * 4 + 1] = (px shr 8).toByte()
                    rgba[i * 4 + 2] = px.toByte()
                    rgba[i * 4 + 3] = (px shr 24).toByte()
                }
                NativeRuntime.loadCharacterTexture(
                    rgba, bitmap.width, bitmap.height,
                )
                bitmap.recycle()
            }
        } catch (e: Exception) {
            // Fallback atlas stays in use; native status says so.
        }
    }

    // ---- gamepad / keyboard input -> JNI ----

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val fromGamepad = event.source and InputDevice.SOURCE_GAMEPAD ==
            InputDevice.SOURCE_GAMEPAD ||
            event.source and InputDevice.SOURCE_DPAD == InputDevice.SOURCE_DPAD ||
            event.source and InputDevice.SOURCE_JOYSTICK ==
            InputDevice.SOURCE_JOYSTICK
        // Hardware keyboard: desktop-style, touch buttons hide.
        val kbKeys = intArrayOf(KeyEvent.KEYCODE_W, KeyEvent.KEYCODE_A,
            KeyEvent.KEYCODE_S, KeyEvent.KEYCODE_D, KeyEvent.KEYCODE_SPACE,
            KeyEvent.KEYCODE_E, KeyEvent.KEYCODE_SHIFT_LEFT, KeyEvent.KEYCODE_SHIFT_RIGHT)
        if (!fromGamepad && event.keyCode in kbKeys && running) {
            if (!keyboardMode) { keyboardMode = true; hudButtons.values.forEach { it.visibility = View.GONE } }
            if (event.action == KeyEvent.ACTION_DOWN) keysDown.add(event.keyCode)
            else if (event.action == KeyEvent.ACTION_UP) keysDown.remove(event.keyCode)
            return true
        }
        if (fromGamepad || isDpadKey(event.keyCode)) {
            val consumed = NativeRuntime.onKey(
                event.keyCode,
                event.action,
                event.repeatCount,
            )
            if (consumed) return true
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onGenericMotionEvent(event: MotionEvent): Boolean {
        if (event.source and InputDevice.SOURCE_JOYSTICK ==
            InputDevice.SOURCE_JOYSTICK &&
            event.action == MotionEvent.ACTION_MOVE
        ) {
            val lx = event.getAxisValue(MotionEvent.AXIS_X)
            val ly = event.getAxisValue(MotionEvent.AXIS_Y)
            NativeRuntime.onAxis(NativeRuntime.AXIS_LEFT_X, lx)
            NativeRuntime.onAxis(NativeRuntime.AXIS_LEFT_Y, ly)
            NativeRuntime.onAxis(NativeRuntime.AXIS_RIGHT_X, event.getAxisValue(MotionEvent.AXIS_Z))
            NativeRuntime.onAxis(NativeRuntime.AXIS_RIGHT_Y, event.getAxisValue(MotionEvent.AXIS_RZ))
            NativeRuntime.onAxis(NativeRuntime.AXIS_HAT_X, event.getAxisValue(MotionEvent.AXIS_HAT_X))
            NativeRuntime.onAxis(NativeRuntime.AXIS_HAT_Y, event.getAxisValue(MotionEvent.AXIS_HAT_Y))
            NativeRuntime.onAxis(
                NativeRuntime.AXIS_TRIGGER_L,
                event.getAxisValue(MotionEvent.AXIS_LTRIGGER),
            )
            NativeRuntime.onAxis(
                NativeRuntime.AXIS_TRIGGER_R,
                event.getAxisValue(MotionEvent.AXIS_RTRIGGER),
            )
            // Left stick drives the same engine joystick when the
            // touch joystick is idle.
            if (hypot(joyX, joyY) < 0.05f) {
                joyX = lx
                joyY = -ly
            }
            return true
        }
        return super.onGenericMotionEvent(event)
    }

    private fun isDpadKey(keyCode: Int): Boolean = keyCode in intArrayOf(
        KeyEvent.KEYCODE_DPAD_UP,
        KeyEvent.KEYCODE_DPAD_DOWN,
        KeyEvent.KEYCODE_DPAD_LEFT,
        KeyEvent.KEYCODE_DPAD_RIGHT,
        KeyEvent.KEYCODE_DPAD_CENTER,
        KeyEvent.KEYCODE_BUTTON_A,
        KeyEvent.KEYCODE_BUTTON_B,
        KeyEvent.KEYCODE_BUTTON_X,
        KeyEvent.KEYCODE_BUTTON_Y,
    )

    // ---- view helpers ----

    private fun matchParent(): FrameLayout.LayoutParams = FrameLayout.LayoutParams(
        FrameLayout.LayoutParams.MATCH_PARENT,
        FrameLayout.LayoutParams.MATCH_PARENT,
    )

    private fun corner(gravity: Int, xDp: Int, yDp: Int): FrameLayout.LayoutParams =
        FrameLayout.LayoutParams(dp(48), dp(48), gravity)
            .apply { setMargins(dp(xDp), dp(yDp), dp(xDp), dp(yDp)) }

    private fun bottomEnd(xDp: Int, yDp: Int): FrameLayout.LayoutParams =
        FrameLayout.LayoutParams(dp(64), dp(64), Gravity.BOTTOM or Gravity.END)
            .apply { setMargins(dp(12), dp(12), dp(xDp), dp(yDp)) }

    private fun overlayButton(label: String, onClick: (View) -> Unit): Button =
        Button(this).apply {
            text = label
            setTextColor(Color.rgb(0xF2, 0xF2, 0xF4))
            textSize = 15f
            background = pillBackground()
            stateListAnimator = null
            setOnClickListener { onClick(it) }
        }

    /** Engine control button: new transparent icon (no background
     *  fill at all), press = glow ring only (no scale), instant. */
    private fun controlButton(assetPath: String, label: String): ImageButton {
        val button = ImageButton(this).apply {
            contentDescription = label
            scaleType = android.widget.ImageView.ScaleType.CENTER_INSIDE
            setPadding(dp(8), dp(8), dp(8), dp(8))
            background = glassButtonBackground()
            stateListAnimator = null
        }
        try {
            val bitmap = assets.open(assetPath).use { BitmapFactory.decodeStream(it) }
            if (bitmap != null) button.setImageBitmap(bitmap)
        } catch (e: Exception) { }
        return button
    }

    private fun glassButtonBackground(): android.graphics.drawable.StateListDrawable {
        fun shape(fill: Int, stroke: Int, width: Int) = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(fill); setStroke(dp(width), stroke)
        }
        return android.graphics.drawable.StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed),
                shape(Color.argb(0x55,0x7C,0x5C,0xFF), Color.rgb(0x35,0xC8,0xFF), 3))
            addState(intArrayOf(),
                shape(Color.TRANSPARENT, Color.TRANSPARENT, 0))
        }
    }

    /** Swap a HUD icon asset (mic/speaker on-off states). */
    private fun setHudIcon(button: android.widget.ImageButton?, assetPath: String) {
        if (button == null) return
        try {
            val bitmap = assets.open(assetPath).use { BitmapFactory.decodeStream(it) }
            if (bitmap != null) button.setImageBitmap(bitmap)
        } catch (e: Exception) { }
    }

    // Top HUD icons (chat/mic/speaker/settings): full transparent,
    // no background, no round circle - icon glyph only.

    // ---- Custom HUD: drag/resize persist (Capacitor Edit buttons) ----
    private fun hudPrefs() = getSharedPreferences("gv_hud", Context.MODE_PRIVATE)
    private fun applyHudLayout() {
        val prefs = hudPrefs()
        for ((name, view) in hudButtons) {
            val scale = prefs.getFloat("hud_${name}_scale", 1f).coerceIn(0.7f, 1.4f)
            view.scaleX = scale; view.scaleY = scale
            view.translationX = prefs.getFloat("hud_${name}_dx", 0f)
            view.translationY = prefs.getFloat("hud_${name}_dy", 0f)
        }
    }
    private fun startHudEdit() {
        settingsPanel.visibility = View.GONE
        hudEditMode = true
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = pillBackground(); setPadding(dp(10),dp(8),dp(10),dp(8))
            addView(panelText("Drag buttons. Tap + / - after selecting."))
            addView(overlayButton("+") { resizeSelectedHud(0.1f) })
            addView(overlayButton("-") { resizeSelectedHud(-0.1f) })
            addView(overlayButton("Reset") {
                hudPrefs().edit().clear().apply(); applyHudLayout()
            })
            addView(overlayButton("Done") { stopHudEdit() })
        }
        hudEditBar = bar
        (window.decorView as? android.view.ViewGroup)?.let { root ->
            // root is decor; content is first child frame
            val content = (root.getChildAt(0) as? android.view.ViewGroup)
            content?.addView(bar, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply{ setMargins(dp(12),dp(64),dp(12),dp(12)) })
        }
        for ((name, view) in hudButtons) attachHudDrag(name, view)
    }
    private var hudSelected: String? = null
    private fun resizeSelectedHud(delta: Float) {
        val name = hudSelected ?: return
        val prefs = hudPrefs()
        val scale = (prefs.getFloat("hud_${name}_scale",1f)+delta).coerceIn(0.7f,1.4f)
        prefs.edit().putFloat("hud_${name}_scale",scale).apply()
        applyHudLayout()
    }
    private fun attachHudDrag(name: String, view: View) {
        var lastX=0f; var lastY=0f
        view.setOnTouchListener { v, e ->
            if (!hudEditMode) return@setOnTouchListener false
            when(e.actionMasked){
                MotionEvent.ACTION_DOWN->{ hudSelected=name; lastX=e.rawX; lastY=e.rawY; v.isPressed=true; true }
                MotionEvent.ACTION_MOVE->{
                    v.translationX += e.rawX-lastX; v.translationY += e.rawY-lastY
                    lastX=e.rawX; lastY=e.rawY; true }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL->{
                    v.isPressed=false
                    hudPrefs().edit().putFloat("hud_${name}_dx",v.translationX)
                        .putFloat("hud_${name}_dy",v.translationY).apply(); true }
                else->false
            }
        }
    }
    private fun stopHudEdit() {
        hudEditMode=false
        hudEditBar?.let{ (it.parent as? android.view.ViewGroup)?.removeView(it) }
        hudEditBar=null
        // Restore hold bindings (drag listener replaced them).
        val bits=mapOf("run" to NativeRuntime.BTN_RUN,"sit" to NativeRuntime.BTN_SIT,
            "jump" to NativeRuntime.BTN_JUMP,"lie" to NativeRuntime.BTN_LIE,
            "context" to NativeRuntime.BTN_CONTEXT)
        for((name,view) in hudButtons) bits[name]?.let{ bindHoldButton(view,it) }
    }
    private fun applyResolution() {
        val pct = settings.resolutionPercent.coerceIn(50,100)
        surfaceView.post {
            val w = (surfaceView.width * pct / 100).coerceAtLeast(320)
            val h = (surfaceView.height * pct / 100).coerceAtLeast(180)
            if (pct >= 100) surfaceView.holder.setSizeFromLayout()
            else surfaceView.holder.setFixedSize(w,h)
        }
    }

    private fun iconButton(
        assetPath: String,
        label: String,
        onClick: () -> Unit,
    ): View {
        return try {
            val bitmap = assets.open(assetPath).use { BitmapFactory.decodeStream(it) }
                ?: throw IllegalStateException("no bitmap")
            ImageButton(this).apply {
                setImageBitmap(bitmap)
                scaleType = android.widget.ImageView.ScaleType.CENTER_INSIDE
                background = null
                stateListAnimator = null
                contentDescription = label
                setPadding(dp(7), dp(7), dp(7), dp(7))
                setOnClickListener { onClick() }
            }
        } catch (e: Exception) {
            overlayButton(label) { onClick() }
        }
    }

    /** Hold-to-press engine button: sets/clears its bit in [buttons]. */
    private fun bindHoldButton(button: View, bit: Int) {
        button.setOnTouchListener { view, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    if (hudEditMode) return@setOnTouchListener false
                    buttons = buttons or bit
                    view.isPressed = true
                    view.refreshDrawableState()
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    buttons = buttons and bit.inv()
                    view.isPressed = false
                    true
                }
                else -> false
            }
        }
    }

    private fun pillBackground(): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = dp(14).toFloat()
        setColor(Color.argb(0xB8, 0x1C, 0x1C, 0x1F))
        setStroke(dp(1), Color.rgb(0xC9, 0xC9, 0xD1))
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    private fun hideSystemBars() {
        // Never touch the window insets controller before
        // setContentView: on some OEM builds (Samsung M12) its getter
        // dereferences a null internal DecorView and throws NPE
        // inside the getter, so Kotlin's ?. cannot guard it. Only run
        // after the content view exists, post to the decor view so it
        // is attached, and fall back to legacy immersive flags on any
        // failure. Immersive mode is cosmetic; never crash gameplay.
        if (!contentViewSet) return
        val decor = try {
            window.decorView
        } catch (_: Exception) {
            return
        } ?: return
        decor.post {
            if (isFinishing || isDestroyed) return@post
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    val controller = decor.windowInsetsController
                    if (controller != null) {
                        controller.hide(
                            WindowInsets.Type.statusBars() or
                                WindowInsets.Type.navigationBars(),
                        )
                        controller.systemBarsBehavior =
                            WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                    } else {
                        applyLegacyImmersiveFlags(decor)
                    }
                } else {
                    applyLegacyImmersiveFlags(decor)
                }
            } catch (_: Exception) {
                applyLegacyImmersiveFlags(decor)
            }
        }
    }

    private fun applyLegacyImmersiveFlags(decor: View) {
        try {
            @Suppress("DEPRECATION")
            decor.systemUiVisibility =
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                    View.SYSTEM_UI_FLAG_FULLSCREEN or
                    View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                    View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                    View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
                    View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
        } catch (_: Exception) {
            // Cosmetic only; ignore.
        }
    }

    /** Floating joystick: reports -1..1 (Y up = forward), recenters. */
    private inner class JoystickView(
        context: Context,
        private val onMove: (Float, Float) -> Unit,
    ) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val baseBitmap = try {
            assets.open("hud/joystick.png").use { BitmapFactory.decodeStream(it) }
        } catch (e: Exception) { null }
        private var knobX = 0f
        private var knobY = 0f
        private var active = false

        override fun onDraw(canvas: Canvas) {
            val cx = width / 2f
            val cy = height / 2f
            val radius = minOf(width, height) / 2f - dp(6)
            if (baseBitmap != null) {
                val d = radius * 2
                canvas.drawBitmap(baseBitmap, null,
                    android.graphics.RectF(cx-radius, cy-radius, cx+radius, cy+radius), paint)
            }
            paint.style = Paint.Style.FILL
            paint.color = Color.argb(0xCC, 0xC9, 0xC9, 0xD1)
            canvas.drawCircle(
                cx + knobX * radius * 0.62f,
                cy - knobY * radius * 0.62f,
                radius * 0.34f,
                paint,
            )
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            val cx = width / 2f
            val cy = height / 2f
            val radius = (minOf(width, height) / 2f - dp(6)).coerceAtLeast(1f)
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                    active = true
                    var dx = (event.x - cx) / radius
                    var dy = (cy - event.y) / radius
                    val mag = hypot(dx, dy)
                    if (mag > 1f) {
                        dx /= mag
                        dy /= mag
                    }
                    knobX = dx
                    knobY = dy
                    onMove(dx, dy)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    active = false
                    knobX = 0f
                    knobY = 0f
                    onMove(0f, 0f)
                }
                else -> return super.onTouchEvent(event)
            }
            invalidate()
            return true
        }
    }

    companion object {
        private const val EXTRA_PACKAGE_PATH = "packagePath"
        private const val EXTRA_ENTRY_SCENE = "entryScene"
        private const val EXTRA_CHARACTER = "character"
        private const val EXTRA_TITLE = "title"
        private const val EXTRA_GAME_ID = "gameId"
        private const val EXTRA_LOBBY_ID = "lobbyId"
        private const val REQ_MIC = 7101
        private const val MAX_CHAT_LINES = 100
        private const val MOVE_INTERVAL_MS = 50L // 20 Hz, server moveHz
        private const val PING_INTERVAL_MS = 2_000L
        private const val HEARTBEAT_INTERVAL_MS = 5_000L // expiry is 15 s

        fun intent(
            context: Context,
            packagePath: String,
            entryScene: String,
            character: String,
            title: String,
            gameId: String = "",
            lobbyId: String = "",
        ): Intent = Intent(context, GameActivity::class.java).apply {
            putExtra(EXTRA_PACKAGE_PATH, packagePath)
            putExtra(EXTRA_ENTRY_SCENE, entryScene)
            putExtra(EXTRA_CHARACTER, character)
            putExtra(EXTRA_TITLE, title)
            putExtra(EXTRA_GAME_ID, gameId)
            putExtra(EXTRA_LOBBY_ID, lobbyId)
        }
    }
}
