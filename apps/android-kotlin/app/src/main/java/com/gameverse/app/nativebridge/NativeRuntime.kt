package com.gameverse.app.nativebridge

import android.util.Log
import android.view.Surface

/**
 * JNI bridge to the native host (app/src/main/cpp/jni_bridge.cpp):
 * Vulkan renderer (vulkan_renderer.cpp), AAudio backend
 * (aaudio_backend.cpp, implementing gv::audio::IAudioBackend), input
 * state (input_state.hpp), .gvpkg structural verifier (gv/gvpkg.hpp).
 *
 * Scope: [launchGame] loads the downloaded package (v1 scene JSON
 * or .gvpkg v2) into the native session + runtime kernel (declared
 * variables/formulas/zones/events/input actions/quests/save) and
 * the frame loop ticks both from the engine HUD controls and
 * presents the textured Vulkan scene with the GPU/CPU-skinned
 * protected Boy/Girl character. Device verification is still
 * required before any gameplay claim; status strings from native
 * say exactly which path presented. Voice media transport
 * (WebRTC) is not bundled; join fails closed.
 *
 * Platform rules that must hold as this grows:
 * - exactly two protected default characters (Boy/Girl), movement/
 *   animation platform-controlled — games supply scenes, never
 *   character code;
 * - gameplay landscape, app shell portrait;
 * - server-authoritative multiplayer, proximity-only voice.
 */
object NativeRuntime {
    /** drawFrame result codes, mirrored from VulkanRenderer (C++). */
    const val DRAW_OK = 0
    const val DRAW_NOT_READY = 1
    const val DRAW_UNAVAILABLE = 2
    const val DRAW_ERROR = 3

    /** Logical gamepad axis indices, mirrored from PadAxis (C++). */
    const val AXIS_LEFT_X = 0
    const val AXIS_LEFT_Y = 1
    const val AXIS_RIGHT_X = 2
    const val AXIS_RIGHT_Y = 3
    const val AXIS_HAT_X = 4
    const val AXIS_HAT_Y = 5
    const val AXIS_TRIGGER_L = 6
    const val AXIS_TRIGGER_R = 7

    /** True only if libgv_runtime.so loaded. False in plain JVM/unit runs. */
    val isLibraryLoaded: Boolean =
        try {
            System.loadLibrary("gv_runtime")
            true
        } catch (e: UnsatisfiedLinkError) {
            // Never silent: a missing/ABI-mismatched .so otherwise looks
            // like every native call quietly returning false.
            Log.e(TAG, "libgv_runtime.so failed to load", e)
            false
        } catch (e: SecurityException) {
            Log.e(TAG, "libgv_runtime.so load blocked", e)
            false
        }

    private const val TAG = "NativeRuntime"

    /**
     * Arm native crash breadcrumbs + signal handler writing to
     * [path] (app-private file; see crash_capture.hpp). The next
     * launch shows the recorded stage/signal instead of a silent
     * close.
     */
    fun setCrashLogPath(path: String) {
        if (isLibraryLoaded) nativeSetCrashLogPath(path)
    }

    /**
     * Disk path (app cache dir) for the persisted VkPipelineCache
     * blob. Call before the game surface attaches; native validates
     * the blob header against the device/driver before using it and
     * rewrites it after pipeline creation, so shader-compile
     * stutter happens once per driver/app version, not per launch.
     */
    fun setPipelineCachePath(path: String) {
        if (isLibraryLoaded) nativeSetPipelineCachePath(path)
    }

    fun version(): String = if (isLibraryLoaded) nativeVersion() else "native runtime not bundled"

    /**
     * Loads a downloaded package into the native session + kernel
     * (character must be boy/girl). Returns false when the package
     * cannot be loaded — the caller must not open the host or claim
     * the game started. Empty [packagePath] is the Settings
     * native-host test entry (no session, MVP scene).
     */
    fun launchGame(
        packagePath: String,
        entryScene: String,
        characterType: String
    ): Boolean = isLibraryLoaded && nativeLaunchGame(packagePath, entryScene, characterType)

    /**
     * Structural verification of a native .gvpkg v2 container in C++
     * (gv/gvpkg.hpp): magic, bounds, section table, asset index. Hash
     * verification against the server manifest happens in the download
     * client before this is ever called.
     */
    fun verifyNativePackage(packagePath: String): Boolean = isLibraryLoaded && nativeVerifyPackage(packagePath)

    /**
     * True when libvulkan is present and reports an instance version.
     * Probed via dlopen so the answer reflects the device; the
     * renderer additionally fails honestly at attach time when no
     * usable device/queue exists. Never assume Vulkan from API level.
     */
    fun vulkanAvailable(): Boolean = isLibraryLoaded && nativeVulkanAvailable()

    // ---- surface / rendering (GameActivity + GameSurfaceView) ----

    /** Attach the renderer to a Surface. True only if Vulkan is ready. */
    fun attachSurface(surface: Surface): Boolean = isLibraryLoaded && nativeAttachSurface(surface)

    fun detachSurface() {
        if (isLibraryLoaded) nativeDetachSurface()
    }

    fun surfaceChanged(
        width: Int,
        height: Int
    ) {
        if (isLibraryLoaded) nativeSurfaceChanged(width, height)
    }

    /** Render+present one frame. Returns a DRAW_* code. */
    fun renderFrame(dtSeconds: Float): Int = if (isLibraryLoaded) nativeRenderFrame(dtSeconds) else DRAW_UNAVAILABLE

    fun rendererStatus(): String = if (isLibraryLoaded) nativeRendererStatus() else "native runtime not bundled"

    // ---- input (forwarded by GameSurfaceView / GameActivity) ----

    /** x/y normalised 0..1. Action = MotionEvent masked action. */
    fun onTouch(
        action: Int,
        pointerId: Int,
        x: Float,
        y: Float,
        pressure: Float,
        eventTimeMs: Long
    ) {
        if (isLibraryLoaded) nativeOnTouch(action, pointerId, x, y, pressure, eventTimeMs)
    }

    /** True when the keycode mapped to a logical gamepad button. */
    fun onKey(
        keyCode: Int,
        action: Int,
        repeatCount: Int
    ): Boolean = isLibraryLoaded && nativeOnKey(keyCode, action, repeatCount)

    /** axisIndex is one of the AXIS_* constants. */
    fun onAxis(
        axisIndex: Int,
        value: Float
    ) {
        if (isLibraryLoaded) nativeOnAxis(axisIndex, value)
    }

    fun inputStatus(): String = if (isLibraryLoaded) nativeInputStatus() else "input: native runtime not bundled"

    // ---- audio (AAudio; unavailable before API 26) ----

    fun audioStart(): Boolean = isLibraryLoaded && nativeAudioStart()

    fun audioStop() {
        if (isLibraryLoaded) nativeAudioStop()
    }

    fun audioStatus(): String = if (isLibraryLoaded) nativeAudioStatus() else "audio: native runtime not bundled"

    /** Sine test tone mixed over game audio; false if stream closed. */
    fun playTone(
        frequencyHz: Float,
        durationMs: Int,
        gain: Float
    ): Boolean = isLibraryLoaded && nativePlayTone(frequencyHz, durationMs, gain)

    // ---- game session / HUD / voice ----

    /** Engine control button bits for [setControls], mirrored in C++. */
    const val BTN_JUMP = 1
    const val BTN_RUN = 2
    const val BTN_SIT = 4
    const val BTN_LIE = 8
    const val BTN_CONTEXT = 16

    /** Quality tiers for [setSettings]: 0 Low, 1 Medium, 2 High, 3 Ultra. */
    const val QUALITY_LOW = 0
    const val QUALITY_MEDIUM = 1
    const val QUALITY_HIGH = 2
    const val QUALITY_ULTRA = 3

    /**
     * Engine HUD controls -> native session. Joystick -1..1 (Y up =
     * forward); camera deltas are normalised drag accumulated until
     * the next frame tick; [buttons] is a BTN_* bitmask (level state,
     * native derives press edges + Run/Sit/Lie rules).
     */
    fun setControls(
        joystickX: Float,
        joystickY: Float,
        cameraDX: Float,
        cameraDY: Float,
        buttons: Int,
    ) {
        if (isLibraryLoaded) {
            nativeSetControls(joystickX, joystickY, cameraDX, cameraDY, buttons)
        }
    }

    /** Platform settings (never game-declared) -> native session. */
    fun setSettings(
        qualityTier: Int,
        cameraPercent: Float,
        sensitivity: Float,
        follow: Boolean,
        voiceEnabled: Boolean,
        invertCamera: Boolean = false,
    ) {
        if (isLibraryLoaded) {
            nativeSetSettings(qualityTier, cameraPercent, sensitivity, follow, voiceEnabled, invertCamera)
        }
    }

    fun sessionStatus(): String = if (isLibraryLoaded) nativeSessionStatus() else "session: native runtime not bundled"

    /**
     * Declared HUD elements with host-resolved values as a JSON array
     * string: [{id,kind,label,anchor,value,max}]. Empty array when no
     * session or the game declares no HUD.
     */
    fun hudJson(): String = if (isLibraryLoaded) nativeHudJson() else "[]"

    /** Extra developer-declared HUD button press (default buttons never use this). */
    fun pressHudButton(id: String) {
        if (isLibraryLoaded) nativePressHudButton(id)
    }

    fun playerPosition(): Triple<Double, Double, Double> {
        val pose = playerPose()
        return Triple(pose[0], pose[1], pose[2])
    }

    /** Player pose for room replication: [x, y, z, facingYaw]. */
    fun playerPose(): DoubleArray {
        val out = DoubleArray(4)
        playerPoseInto(out)
        return out
    }

    /**
     * [playerPose] into a caller-owned buffer (no result allocation).
     * The native side still returns a "x,y,z,yaw" string (changing
     * that needs a JNI signature change in cpp), but it is parsed
     * in place below: at 20 Hz the old split(",") + substring +
     * toDoubleOrNull path allocated a list, 4 substrings and boxed
     * doubles every tick.
     */
    fun playerPoseInto(out: DoubleArray) {
        require(out.size >= 4) { "playerPoseInto needs room for 4 doubles" }
        out[0] = 0.0
        out[1] = 0.0
        out[2] = 0.0
        out[3] = 0.0
        if (!isLibraryLoaded) return
        val text = nativePlayerPosition()
        var field = 0
        var i = 0
        val n = text.length
        while (field < 4 && i < n) {
            // Parse one signed decimal (native snprintf "%.3f" form;
            // exponent tolerated, nan/inf parse as 0).
            var sign = 1.0
            if (text[i] == '-') {
                sign = -1.0
                i++
            } else if (text[i] == '+') {
                i++
            }
            var value = 0.0
            var digits = 0
            while (i < n && text[i] in '0'..'9') {
                value = value * 10.0 + (text[i] - '0')
                i++
                digits++
            }
            if (i < n && text[i] == '.') {
                i++
                var place = 0.1
                while (i < n && text[i] in '0'..'9') {
                    value += (text[i] - '0') * place
                    place /= 10.0
                    i++
                    digits++
                }
            }
            if (digits > 0 && i < n && (text[i] == 'e' || text[i] == 'E')) {
                var j = i + 1
                var expSign = 1
                if (j < n && text[j] == '-') {
                    expSign = -1
                    j++
                } else if (j < n && text[j] == '+') {
                    j++
                }
                var exp = 0
                var expDigits = 0
                while (j < n && text[j] in '0'..'9') {
                    exp = exp * 10 + (text[j] - '0')
                    j++
                    expDigits++
                }
                if (expDigits > 0) {
                    value *= Math.pow(10.0, (expSign * exp).toDouble())
                    i = j
                }
            }
            out[field++] = if (digits > 0) sign * value else 0.0
            // Skip to just past the next comma.
            while (i < n && text[i] != ',') i++
            if (i < n) i++
        }
    }

    /** Floats per remote player in [setRemotePlayers]: slot,x,y,z,yaw,state. */
    const val REMOTE_STRIDE = 6

    /**
     * Remote players from room snapshots -> native scene. [packed]
     * is stride-[REMOTE_STRIDE] floats per player:
     * slot, x, y, z, yaw (facing, radians), state (RoomProtocol
     * STATE_* byte: 0 idle, 1 move, 2 sprint, 3 airborne, 4 sit,
     * 5 lie). Replaces the native set wholesale — pass an empty
     * array to clear (room leave/disconnect). Native renders each
     * entry as a CPU-skinned copy of the protected Boy/Girl mesh
     * posed by state; the local player must not be included.
     */
    fun setRemotePlayers(packed: FloatArray) {
        if (packed.size % REMOTE_STRIDE != 0) {
            // Malformed stride would shift every later player's
            // fields; drop the update, keep the previous set.
            Log.w(
                TAG,
                "setRemotePlayers: length ${packed.size} not a " +
                    "multiple of $REMOTE_STRIDE, dropping",
            )
            return
        }
        if (isLibraryLoaded) nativeSetRemotePlayers(packed)
    }

    /** Game-declared context-action label, or "" when none declared. */
    fun contextLabel(): String = if (isLibraryLoaded) nativeContextLabel() else ""

    /**
     * Bundled protected Boy/Girl asset bytes (APK assets, never from
     * a game package). True when parsed + pose-sampled natively.
     */
    fun loadCharacter(bytes: ByteArray): Boolean = isLibraryLoaded && nativeLoadCharacter(bytes)

    /**
     * Decoded Boy/Girl atlas texture (RGBA8, row-major) from the
     * bundled boy/girl-rigged.webp. Without it the character renders
     * with a neutral fallback atlas and native status says so.
     */
    fun loadCharacterTexture(
        rgba: ByteArray,
        width: Int,
        height: Int
    ): Boolean {
        if (width <= 0 || height <= 0) {
            Log.w(TAG, "loadCharacterTexture: bad size ${width}x$height")
            return false
        }
        // Long math: width*height*4 overflows Int for large atlases
        // and a wrapped size could pass a short buffer to native.
        val expected = width.toLong() * height.toLong() * 4L
        if (rgba.size.toLong() != expected) {
            Log.w(
                TAG,
                "loadCharacterTexture: ${rgba.size} bytes, expected " +
                    "$expected for ${width}x$height RGBA8",
            )
            return false
        }
        return isLibraryLoaded && nativeLoadCharacterTexture(rgba, width, height)
    }

    /**
     * Join proximity voice for exactly this game+lobby. Fails closed
     * without mic permission or a bundled media transport (none yet):
     * false means voice is NOT live, whatever the HUD shows.
     */
    fun voiceJoin(
        gameId: String,
        lobbyId: String,
        micPermission: Boolean
    ): Boolean = isLibraryLoaded && nativeVoiceJoin(gameId, lobbyId, micPermission)

    fun voiceLeave() {
        if (isLibraryLoaded) nativeVoiceLeave()
    }

    /** True only when joined and the mute state was applied. */
    fun voiceSetMuted(muted: Boolean): Boolean = isLibraryLoaded && nativeVoiceSetMuted(muted)

    fun voiceSetSpeakerMuted(muted: Boolean) {
        if (isLibraryLoaded) nativeVoiceSetSpeakerMuted(muted)
    }

    fun voiceStatus(): String = if (isLibraryLoaded) nativeVoiceStatus() else "voice: native runtime not bundled"

    // ---- lifecycle ----

    fun onPause() {
        if (isLibraryLoaded) nativeOnPause()
    }

    fun onResume() {
        if (isLibraryLoaded) nativeOnResume()
    }

    /** Full native teardown. GameActivity calls this when finishing. */
    fun onDestroy() {
        if (isLibraryLoaded) nativeOnDestroy()
    }

    @JvmStatic
    private external fun nativeSetCrashLogPath(path: String)

    private external fun nativeSetPipelineCachePath(path: String)

    @JvmStatic
    private external fun nativeVersion(): String

    @JvmStatic
    private external fun nativeLaunchGame(
        packagePath: String,
        entryScene: String,
        characterType: String,
    ): Boolean

    @JvmStatic
    private external fun nativeVerifyPackage(packagePath: String): Boolean

    @JvmStatic
    private external fun nativeVulkanAvailable(): Boolean

    @JvmStatic
    private external fun nativeAttachSurface(surface: Surface): Boolean

    @JvmStatic
    private external fun nativeDetachSurface()

    @JvmStatic
    private external fun nativeSurfaceChanged(
        width: Int,
        height: Int
    )

    @JvmStatic
    private external fun nativeRenderFrame(dtSeconds: Float): Int

    @JvmStatic
    private external fun nativeRendererStatus(): String

    @JvmStatic
    private external fun nativeOnTouch(
        action: Int,
        pointerId: Int,
        x: Float,
        y: Float,
        pressure: Float,
        eventTimeMs: Long,
    )

    @JvmStatic
    private external fun nativeOnKey(
        keyCode: Int,
        action: Int,
        repeatCount: Int
    ): Boolean

    @JvmStatic
    private external fun nativeOnAxis(
        axisIndex: Int,
        value: Float
    )

    @JvmStatic
    private external fun nativeInputStatus(): String

    @JvmStatic
    private external fun nativeAudioStart(): Boolean

    @JvmStatic
    private external fun nativeAudioStop()

    @JvmStatic
    private external fun nativeAudioStatus(): String

    @JvmStatic
    private external fun nativePlayTone(
        frequencyHz: Float,
        durationMs: Int,
        gain: Float
    ): Boolean

    @JvmStatic
    private external fun nativeSetControls(
        joystickX: Float,
        joystickY: Float,
        cameraDX: Float,
        cameraDY: Float,
        buttons: Int,
    )

    @JvmStatic
    private external fun nativeSetSettings(
        qualityTier: Int,
        cameraPercent: Float,
        sensitivity: Float,
        follow: Boolean,
        voiceEnabled: Boolean,
        invertCamera: Boolean,
    )

    @JvmStatic
    private external fun nativeSessionStatus(): String

    @JvmStatic
    private external fun nativeHudJson(): String

    private external fun nativePressHudButton(id: String)

    @JvmStatic
    private external fun nativePlayerPosition(): String

    @JvmStatic
    private external fun nativeSetRemotePlayers(packed: FloatArray)

    @JvmStatic
    private external fun nativeContextLabel(): String

    @JvmStatic
    private external fun nativeLoadCharacter(bytes: ByteArray): Boolean

    @JvmStatic
    private external fun nativeLoadCharacterTexture(
        rgba: ByteArray,
        width: Int,
        height: Int,
    ): Boolean

    @JvmStatic
    private external fun nativeVoiceJoin(
        gameId: String,
        lobbyId: String,
        micPermission: Boolean,
    ): Boolean

    @JvmStatic
    private external fun nativeVoiceLeave()

    @JvmStatic
    private external fun nativeVoiceSetMuted(muted: Boolean): Boolean

    @JvmStatic
    private external fun nativeVoiceSetSpeakerMuted(muted: Boolean)

    @JvmStatic
    private external fun nativeVoiceStatus(): String

    @JvmStatic
    private external fun nativeOnPause()

    @JvmStatic
    private external fun nativeOnResume()

    @JvmStatic
    private external fun nativeOnDestroy()
}
