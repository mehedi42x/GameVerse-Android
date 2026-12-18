package com.gameverse.app.data.settings

import android.content.Context
import org.json.JSONArray

enum class GraphicsQuality { LOW, HIGH, ULTRA }

/** In-game HUD layout preset (applied by the game host, not app-front). */
enum class HudPreset { DEFAULT, COMPACT, LARGE }

/** How the microphone is gated in a lobby. */
enum class VoiceMode { PUSH_TO_TALK, OPEN_MIC, MUTED }

/** Who can see the player's profile. Local preference until a backend
 * endpoint exists; never presented as server-enforced. */
enum class ProfileVisibility { PUBLIC, FRIENDS_ONLY, PRIVATE }

/** Who may send this player lobby/game invites. Local preference, as above. */
enum class InvitePermission { EVERYONE, FRIENDS_ONLY, NOBODY }

/**
 * Local-only app/gameplay settings (not account data; never sent to the
 * backend). Defaults mirror the Capacitor app: High quality kept (no
 * auto-Low), camera distance 100% (= 5 units), smooth follow off.
 *
 * App-front Appearance exposes Dark mode only; the gameplay fields here
 * (graphics, sensitivity, invert, HUD, volumes…) belong to the in-game
 * settings panel and must not be moved to the app front.
 *
 * New fields are appended after [darkMode] so existing positional
 * construction keeps compiling. Fields with no consumer yet (language,
 * haptics, reduced motion, target FPS, download limits…) are persisted
 * preferences only — they do not claim an effect until wired.
 */
data class AppSettings(
    val graphicsQuality: GraphicsQuality = GraphicsQuality.HIGH,
    val cameraDistancePercent: Int = 100,
    val smoothCameraFollow: Boolean = false,
    val musicEnabled: Boolean = true,
    val soundEffectsEnabled: Boolean = true,
    val voiceEnabled: Boolean = true,
    val notificationsEnabled: Boolean = true,
    // Restored Capacitor gameSettings (same defaults/ranges):
    val cameraSensitivityPercent: Int = 100, // 20..300 step 5
    val volumePercent: Int = 80, // 0..100
    val showFps: Boolean = true,
    val invertCamera: Boolean = false,
    val showOnlineStatus: Boolean = true,
    val resolutionPercent: Int = 100, // 50..100
    val darkMode: Boolean = true, // brand theme: dark (light-black) / light (light grey)
    // Downloads (preference only; the download manager runs one package
    // at a time and does not yet gate on network type or this limit):
    val wifiOnlyDownloads: Boolean = false,
    val autoUpdateGames: Boolean = true,
    val concurrentDownloadLimit: Int = 2, // 1..5
    // Display / gameplay:
    val targetFps: Int = 60, // 30..120
    val hudPreset: HudPreset = HudPreset.DEFAULT,
    // Privacy / invites (local preference; no backend endpoint yet):
    val profileVisibility: ProfileVisibility = ProfileVisibility.PUBLIC,
    val invitePermission: InvitePermission = InvitePermission.EVERYONE,
    val allowFriendRequests: Boolean = true,
    // Voice:
    val voiceMode: VoiceMode = VoiceMode.PUSH_TO_TALK,
    val voiceVolumePercent: Int = 80, // 0..100, other players' voices
    val microphoneVolumePercent: Int = 80, // 0..100, own mic level
    // Notification categories (master switch is notificationsEnabled):
    val notifyFriendRequests: Boolean = true,
    val notifyGameUpdates: Boolean = true,
    val notifyEconomy: Boolean = true,
    val notifySystem: Boolean = true,
    // App:
    /** BCP-47-ish code ("en", "bn") or "system" to follow the device. */
    val languageCode: String = "system",
    val hapticsEnabled: Boolean = true,
    val reducedMotion: Boolean = false,
    // Performance (both opt-in, default OFF: owner quality rule is
    // High/Ultra unchanged and never auto-Low unless the player
    // explicitly enables these in the in-game settings panel):
    /** Frame-time-driven render scale 0.65x..1.0x of resolutionPercent. */
    val dynamicResolution: Boolean = false,
    /** Pick the graphics tier from the device profile instead of
     * the manual Low/High/Ultra selection. */
    val autoGraphics: Boolean = false,
) {
    /** Graphics preset is the existing quality tier, not a second field. */
    val graphicsPreset: GraphicsQuality get() = graphicsQuality

    /** Sensitivity is the existing camera sensitivity, not a second field. */
    val sensitivityPercent: Int get() = cameraSensitivityPercent

    /** Clamp every ranged field; applied on load and on save. */
    fun normalized(): AppSettings =
        copy(
            cameraDistancePercent = cameraDistancePercent.coerceIn(33, 133),
            cameraSensitivityPercent = cameraSensitivityPercent.coerceIn(20, 300),
            volumePercent = volumePercent.coerceIn(0, 100),
            resolutionPercent = resolutionPercent.coerceIn(50, 100),
            concurrentDownloadLimit = concurrentDownloadLimit.coerceIn(1, 5),
            targetFps = targetFps.coerceIn(30, 120),
            voiceVolumePercent = voiceVolumePercent.coerceIn(0, 100),
            microphoneVolumePercent = microphoneVolumePercent.coerceIn(0, 100),
            languageCode = languageCode.trim().ifEmpty { "system" },
        )
}

interface SettingsStore {
    fun load(): AppSettings

    fun save(settings: AppSettings)

    /**
     * Recent search queries, most recent first, device-local only.
     * Default no-ops keep other implementations (tests/fakes) compiling.
     */
    fun loadRecentSearches(): List<String> = emptyList()

    fun saveRecentSearches(searches: List<String>) {}

    /**
     * Notifications the user deleted on this device. There is no backend
     * delete endpoint, so deletion is a local hide-list; entries are
     * opaque strings owned by AppState's encoding.
     */
    fun loadHiddenNotifications(): Set<String> = emptySet()

    fun saveHiddenNotifications(entries: Set<String>) {}
}

class SharedPrefsSettingsStore(context: Context) : SettingsStore {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    override fun load(): AppSettings =
        AppSettings(
            graphicsQuality = enumPref("quality", GraphicsQuality.HIGH),
            cameraDistancePercent = prefs.getInt("camera_percent", 100),
            smoothCameraFollow = prefs.getBoolean("smooth_follow", false),
            musicEnabled = prefs.getBoolean("music", true),
            soundEffectsEnabled = prefs.getBoolean("sfx", true),
            voiceEnabled = prefs.getBoolean("voice", true),
            notificationsEnabled = prefs.getBoolean("notifications", true),
            cameraSensitivityPercent = prefs.getInt("sens_percent", 100),
            volumePercent = prefs.getInt("volume_percent", 80),
            showFps = prefs.getBoolean("show_fps", true),
            invertCamera = prefs.getBoolean("invert_camera", false),
            showOnlineStatus = prefs.getBoolean("online_status", true),
            resolutionPercent = prefs.getInt("resolution_percent", 100),
            darkMode = prefs.getBoolean("dark_mode", true),
            wifiOnlyDownloads = prefs.getBoolean("wifi_only_downloads", false),
            autoUpdateGames = prefs.getBoolean("auto_update_games", true),
            concurrentDownloadLimit = prefs.getInt("concurrent_download_limit", 2),
            targetFps = prefs.getInt("target_fps", 60),
            hudPreset = enumPref("hud_preset", HudPreset.DEFAULT),
            profileVisibility = enumPref("profile_visibility", ProfileVisibility.PUBLIC),
            invitePermission = enumPref("invite_permission", InvitePermission.EVERYONE),
            allowFriendRequests = prefs.getBoolean("allow_friend_requests", true),
            voiceMode = enumPref("voice_mode", VoiceMode.PUSH_TO_TALK),
            voiceVolumePercent = prefs.getInt("voice_volume_percent", 80),
            microphoneVolumePercent = prefs.getInt("mic_volume_percent", 80),
            notifyFriendRequests = prefs.getBoolean("notify_friend_requests", true),
            notifyGameUpdates = prefs.getBoolean("notify_game_updates", true),
            notifyEconomy = prefs.getBoolean("notify_economy", true),
            notifySystem = prefs.getBoolean("notify_system", true),
            languageCode = prefs.getString("language_code", "system") ?: "system",
            hapticsEnabled = prefs.getBoolean("haptics", true),
            reducedMotion = prefs.getBoolean("reduced_motion", false),
            dynamicResolution = prefs.getBoolean("dynamic_resolution", false),
            autoGraphics = prefs.getBoolean("auto_graphics", false),
        ).normalized()

    override fun save(settings: AppSettings) {
        val s = settings.normalized()
        prefs.edit()
            .putString("quality", s.graphicsQuality.name)
            .putInt("camera_percent", s.cameraDistancePercent)
            .putBoolean("smooth_follow", s.smoothCameraFollow)
            .putBoolean("music", s.musicEnabled)
            .putBoolean("sfx", s.soundEffectsEnabled)
            .putBoolean("voice", s.voiceEnabled)
            .putBoolean("notifications", s.notificationsEnabled)
            .putInt("sens_percent", s.cameraSensitivityPercent)
            .putInt("volume_percent", s.volumePercent)
            .putBoolean("show_fps", s.showFps)
            .putBoolean("invert_camera", s.invertCamera)
            .putBoolean("online_status", s.showOnlineStatus)
            .putInt("resolution_percent", s.resolutionPercent)
            .putBoolean("dark_mode", s.darkMode)
            .putBoolean("wifi_only_downloads", s.wifiOnlyDownloads)
            .putBoolean("auto_update_games", s.autoUpdateGames)
            .putInt("concurrent_download_limit", s.concurrentDownloadLimit)
            .putInt("target_fps", s.targetFps)
            .putString("hud_preset", s.hudPreset.name)
            .putString("profile_visibility", s.profileVisibility.name)
            .putString("invite_permission", s.invitePermission.name)
            .putBoolean("allow_friend_requests", s.allowFriendRequests)
            .putString("voice_mode", s.voiceMode.name)
            .putInt("voice_volume_percent", s.voiceVolumePercent)
            .putInt("mic_volume_percent", s.microphoneVolumePercent)
            .putBoolean("notify_friend_requests", s.notifyFriendRequests)
            .putBoolean("notify_game_updates", s.notifyGameUpdates)
            .putBoolean("notify_economy", s.notifyEconomy)
            .putBoolean("notify_system", s.notifySystem)
            .putString("language_code", s.languageCode)
            .putBoolean("haptics", s.hapticsEnabled)
            .putBoolean("reduced_motion", s.reducedMotion)
            .putBoolean("dynamic_resolution", s.dynamicResolution)
            .putBoolean("auto_graphics", s.autoGraphics)
            .apply()
    }

    override fun loadRecentSearches(): List<String> {
        val raw = prefs.getString(KEY_RECENT_SEARCHES, null) ?: return emptyList()
        // Stored as a JSON array so order (most recent first) survives;
        // a StringSet would not.
        return runCatching {
            val array = JSONArray(raw)
            List(array.length()) { array.optString(it) }.filter { it.isNotBlank() }
        }.getOrDefault(emptyList())
    }

    override fun saveRecentSearches(searches: List<String>) {
        prefs.edit()
            .putString(KEY_RECENT_SEARCHES, JSONArray(searches).toString())
            .apply()
    }

    override fun loadHiddenNotifications(): Set<String> = prefs.getStringSet(KEY_HIDDEN_NOTIFICATIONS, emptySet())?.toSet() ?: emptySet()

    override fun saveHiddenNotifications(entries: Set<String>) {
        // Copy: SharedPreferences must not retain the caller's set.
        prefs.edit().putStringSet(KEY_HIDDEN_NOTIFICATIONS, HashSet(entries)).apply()
    }

    private inline fun <reified T : Enum<T>> enumPref(
        key: String,
        fallback: T
    ): T =
        runCatching {
            enumValueOf<T>(prefs.getString(key, null) ?: fallback.name)
        }.getOrDefault(fallback)

    private companion object {
        const val PREFS = "gv_settings"
        const val KEY_RECENT_SEARCHES = "recent_searches"
        const val KEY_HIDDEN_NOTIFICATIONS = "hidden_notifications"
    }
}
