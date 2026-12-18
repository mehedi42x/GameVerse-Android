package com.gameverse.app

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.core.splashscreen.SplashScreen
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.lifecycleScope
import android.app.AlertDialog
import com.gameverse.app.core.AppConfig
import com.gameverse.app.core.CrashCapture
import com.gameverse.app.data.auth.TokenStore
import com.gameverse.app.data.remote.NetworkMonitor
import com.gameverse.app.di.appModule
import com.gameverse.app.ui.vm.AuthViewModel
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.GlobalContext
import org.koin.core.context.startKoin
import com.gameverse.app.game.GameActivity
import com.gameverse.app.ui.AppState
import com.gameverse.app.ui.GameVerseApp
import com.gameverse.app.ui.theme.GameVerseTheme
import com.gameverse.app.ui.theme.GvThemeMode
import kotlinx.coroutines.launch

/**
 * Portrait app shell; gameplay opens landscape in GameActivity
 * (native Vulkan host). DI via Koin (di/AppModule.kt); feature ViewModels in ui/vm.
 *
 * Lifecycle: AppState.start() loads the stored session + catalog
 * (after the token cache is warmed off the main thread, see below);
 * onDestroy cancels in-flight shell work. Native pause/resume is
 * owned by GameActivity alone — forwarding it from here raced the
 * game loop when GameActivity launched over this shell. Downloads
 * keep their .part file, so an interrupted download resumes via
 * HTTP Range on the next Play.
 */
class MainActivity : ComponentActivity() {
    private lateinit var state: AppState

    /** Held so onDestroy can dismiss it (no WindowLeaked). */
    private var crashDialog: AlertDialog? = null

    /** AppState.start() runs once the token cache is warmed. */
    private var stateStarted = false
    private var pendingDeepLinkGameId: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        // Android 12+ SplashScreen API (compat below 12). Must run
        // before super.onCreate()/setContent so the starting-window
        // theme (Theme.GameVerse.Splash) hands off cleanly; the
        // keep-on-screen condition is armed below once AppState
        // exists. No fixed splash delay anywhere in this activity:
        // the splash leaves as soon as the initial session/catalog
        // load settles (see armSplashKeepCondition).
        val splashScreen = installSplashScreen()
        super.onCreate(savedInstanceState)
        // Read the previous run's crash record before arming the
        // capture for this run (arming/breadcrumbs reuse the file).
        val lastCrash = CrashCapture.consumeLastCrash(this)
        CrashCapture.install(this)
        if (GlobalContext.getOrNull() == null) {
            startKoin {
                androidContext(applicationContext)
                modules(appModule)
            }
        }
        val koin = GlobalContext.get()
        val tokenStore = koin.get<TokenStore>()
        state = koin.get()
        val authViewModel = koin.get<AuthViewModel>()
        val networkMonitor = koin.get<NetworkMonitor>().also { it.start() }
        state.onLaunchGame = { packagePath, entryScene, character, title, gameId ->
            startActivity(
                GameActivity.intent(
                    this, packagePath, entryScene, character, title, gameId,
                ),
            )
        }
        // Real Android share sheet; the deep link opens the game in-app.
        state.onShareGame = { game ->
            val share =
                Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_SUBJECT, game.title)
                    putExtra(
                        Intent.EXTRA_TEXT,
                        "Play ${game.title} on GameVerse!\n" +
                            "gameverse://game/${game.id}\n" +
                            AppConfig.WEBSITE_BASE_URL,
                    )
                }
            try {
                startActivity(Intent.createChooser(share, "Share ${game.title}"))
            } catch (e: ActivityNotFoundException) {
                state.showMessage("No app available to share with")
            }
        }
        // Developer Studio lives on the website; open it in the browser.
        state.onOpenStudio = {
            try {
                startActivity(
                    Intent(Intent.ACTION_VIEW, Uri.parse(AppConfig.STUDIO_URL)),
                )
            } catch (e: ActivityNotFoundException) {
                state.showMessage("No browser available to open Developer Studio")
            }
        }
        pendingDeepLinkGameId = deepLinkGameId(intent)
        armSplashKeepCondition(splashScreen)
        setContent {
            GameVerseTheme(mode = if (state.settings.darkMode) GvThemeMode.DARK else GvThemeMode.LIGHT) {
                GameVerseApp(state, authViewModel, networkMonitor)
            }
        }
        // Warm the token cache off the main thread (KeyStore/Cipher
        // work), then start the session load. Until start() runs,
        // sessionChecked stays false, so the splash holds — no
        // fixed delay, it leaves when verification settles.
        lifecycleScope.launch {
            tokenStore.loadAsync()
            if (!stateStarted && !isDestroyed) {
                stateStarted = true
                state.start(pendingDeepLinkGameId)
                pendingDeepLinkGameId = null
            }
        }
        // If the previous run crashed (Java or native), show the
        // recorded reason instead of pretending nothing happened.
        lastCrash?.let { reason ->
            crashDialog =
                AlertDialog.Builder(this)
                    .setTitle("Last launch crashed")
                    .setMessage(reason)
                    .setPositiveButton("OK", null)
                    .show()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        deepLinkGameId(intent)?.let { gameId ->
            if (!stateStarted) {
                // Token warm-up still running; start() picks this up.
                pendingDeepLinkGameId = gameId
                return@let
            }
            // Reuse the catalog if the game is already loaded; AppState
            // fetches details otherwise via start()-style lookup.
            val known = state.games.firstOrNull { it.id == gameId }
            if (known != null) state.openGame(known) else state.start(gameId)
        }
    }

    // No onPause/onResume native forwarding here: GameActivity owns
    // the native lifecycle (its onPause/onResume stop/start the
    // frame loop + audio). Forwarding from the shell paused/resumed
    // the native host underneath a launching game.

    override fun onDestroy() {
        // Native host teardown is owned by GameActivity (it holds the
        // surface/audio); destroying it here would kill a running game
        // if the shell activity is recreated underneath it.
        crashDialog?.dismiss()
        crashDialog = null
        if (::state.isInitialized) {
            // Drop callbacks capturing this activity so a retained
            // AppState cannot call into a destroyed shell.
            state.onLaunchGame = null
            state.onShareGame = null
            state.onOpenStudio = null
            state.close()
        }
        super.onDestroy()
    }

    /**
     * Keep system splash only while stored token/session verification
     * runs ([AppState.sessionChecked]); release immediately after.
     * No hardcoded duration. Failsafe cap prevents dead network trap;
     * AppState itself bounds verification and routes to Welcome.
     */
    private fun armSplashKeepCondition(splashScreen: SplashScreen) {
        val deadline = SystemClock.elapsedRealtime() + SPLASH_KEEP_MAX_MS
        splashScreen.setKeepOnScreenCondition {
            !state.sessionChecked && SystemClock.elapsedRealtime() < deadline
        }
    }

    private companion object {
        /** Failsafe cap for the splash keep condition; see above. */
        const val SPLASH_KEEP_MAX_MS = 8_000L
    }

    /** gameverse://game/<id> or https://gameverse-website.pages.dev/game/<id>. */
    private fun deepLinkGameId(intent: Intent?): String? {
        val data = intent?.data ?: return null
        val custom = data.scheme == AppConfig.DEEP_LINK_SCHEME && data.host == "game"
        val https =
            data.scheme == "https" &&
                data.host == "gameverse-website.pages.dev" &&
                data.pathSegments.firstOrNull() == "game"
        if (!custom && !https) return null
        val id =
            if (custom) {
                data.pathSegments.firstOrNull()
            } else {
                data.pathSegments.getOrNull(1)
            }
        return id?.ifEmpty { null }
    }
}
