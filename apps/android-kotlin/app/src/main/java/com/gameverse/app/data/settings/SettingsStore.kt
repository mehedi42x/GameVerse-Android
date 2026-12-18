package com.gameverse.app.data.settings

import android.content.Context

enum class GraphicsQuality { LOW, HIGH, ULTRA }

/**
 * Local-only app/gameplay settings (not account data; never sent to the
 * backend). Defaults mirror the Capacitor app: High quality kept (no
 * auto-Low), camera distance 100% (= 5 units), smooth follow off.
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
    val showFps: Boolean = false,
    val invertCamera: Boolean = false,
    val showOnlineStatus: Boolean = true,
    val resolutionPercent: Int = 100, // 50..100
    val darkMode: Boolean = true, // brand theme: dark (light-black) / light (light grey)
)

interface SettingsStore {
    fun load(): AppSettings
    fun save(settings: AppSettings)
}

class SharedPrefsSettingsStore(context: Context) : SettingsStore {

    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    override fun load(): AppSettings = AppSettings(
        graphicsQuality = runCatching {
            GraphicsQuality.valueOf(prefs.getString("quality", null) ?: "HIGH")
        }.getOrDefault(GraphicsQuality.HIGH),
        cameraDistancePercent = prefs.getInt("camera_percent", 100).coerceIn(33, 133),
        smoothCameraFollow = prefs.getBoolean("smooth_follow", false),
        musicEnabled = prefs.getBoolean("music", true),
        soundEffectsEnabled = prefs.getBoolean("sfx", true),
        voiceEnabled = prefs.getBoolean("voice", true),
        notificationsEnabled = prefs.getBoolean("notifications", true),
        cameraSensitivityPercent = prefs.getInt("sens_percent", 100).coerceIn(20, 300),
        volumePercent = prefs.getInt("volume_percent", 80).coerceIn(0, 100),
        showFps = prefs.getBoolean("show_fps", false),
        invertCamera = prefs.getBoolean("invert_camera", false),
        showOnlineStatus = prefs.getBoolean("online_status", true),
        resolutionPercent = prefs.getInt("resolution_percent", 100).coerceIn(50, 100),
        darkMode = prefs.getBoolean("dark_mode", true),
    )

    override fun save(settings: AppSettings) {
        prefs.edit()
            .putString("quality", settings.graphicsQuality.name)
            .putInt("camera_percent", settings.cameraDistancePercent.coerceIn(33, 133))
            .putBoolean("smooth_follow", settings.smoothCameraFollow)
            .putBoolean("music", settings.musicEnabled)
            .putBoolean("sfx", settings.soundEffectsEnabled)
            .putBoolean("voice", settings.voiceEnabled)
            .putBoolean("notifications", settings.notificationsEnabled)
            .putInt("sens_percent", settings.cameraSensitivityPercent.coerceIn(20, 300))
            .putInt("volume_percent", settings.volumePercent.coerceIn(0, 100))
            .putBoolean("show_fps", settings.showFps)
            .putBoolean("invert_camera", settings.invertCamera)
            .putBoolean("online_status", settings.showOnlineStatus)
            .putInt("resolution_percent", settings.resolutionPercent.coerceIn(50, 100))
            .putBoolean("dark_mode", settings.darkMode)
            .apply()
    }

    private companion object {
        const val PREFS = "gv_settings"
    }
}
