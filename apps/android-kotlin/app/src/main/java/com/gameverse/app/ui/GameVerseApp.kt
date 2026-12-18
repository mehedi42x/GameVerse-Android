package com.gameverse.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gameverse.app.ui.components.AssetImage
import com.gameverse.app.ui.components.GvBackground
import com.gameverse.app.ui.components.GvButton
import com.gameverse.app.ui.components.GvCard
import com.gameverse.app.ui.components.GvBottomNavIcon
import com.gameverse.app.ui.components.GvIcon
import com.gameverse.app.ui.components.gvBottomNavLabelColor
import com.gameverse.app.ui.components.GvOutlineButton
import com.gameverse.app.ui.components.GvSmallButton
import com.gameverse.app.ui.components.GvTopBar
import com.gameverse.app.ui.components.SplashLoadBar
import com.gameverse.app.ui.components.SplashRing
import com.gameverse.app.ui.screens.AuthScreen
import com.gameverse.app.ui.screens.DiscoverScreen
import com.gameverse.app.ui.screens.FriendsScreen
import com.gameverse.app.ui.screens.GameDetailsScreen
import com.gameverse.app.ui.screens.GamesScreen
import com.gameverse.app.ui.screens.HomeScreen
import com.gameverse.app.ui.screens.InventoryScreen
import com.gameverse.app.ui.screens.NotificationsScreen
import com.gameverse.app.ui.screens.TransactionsScreen
import com.gameverse.app.ui.screens.ProfileScreen
import com.gameverse.app.ui.screens.SettingsScreen
import com.gameverse.app.data.download.DownloadProgress
import com.gameverse.app.ui.theme.GvColors

/** Bottom-nav icon assets, same generated set as the Capacitor app. */
private val Destination.iconName: String
    get() =
        when (this) {
            Destination.HOME -> "home"
            Destination.DISCOVER -> "compass"
            Destination.GAMES -> "controller"
            Destination.FRIENDS -> "friends"
            Destination.PROFILE -> "profile"
        }

/**
 * Native shell flow: splash only while a stored session is being
 * verified (no timed delay) -> Home when signed in, Welcome when
 * signed out -> login/register/guest -> screens with the bottom nav.
 */
@Composable
fun GameVerseApp(
    state: AppState,
    authViewModel: com.gameverse.app.ui.vm.AuthViewModel? = null,
    networkMonitor: com.gameverse.app.data.remote.NetworkMonitor? = null,
) {
    // MVVM: shell routing/message read the AuthViewModel StateFlow;
    // screens still receive the repository during migration.
    val authState =
        authViewModel?.uiState
            ?.collectAsStateWithLifecycle()?.value
    val isOnline =
        networkMonitor?.state
            ?.collectAsStateWithLifecycle()?.value?.isOnline ?: true
    val snackbarHostState = remember { SnackbarHostState() }
    var entered by rememberSaveable { mutableStateOf(false) }
    var authRegisterMode by rememberSaveable { mutableStateOf(false) }
    var wasSignedIn by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(authState?.message ?: state.message) {
        val message = (authState?.message ?: state.message) ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        state.clearMessage()
    }
    LaunchedEffect(state.isSignedIn) {
        if (state.isSignedIn) {
            wasSignedIn = true
            entered = true
        } else if (wasSignedIn) {
            // Logged out: back to welcome, like the Capacitor app.
            wasSignedIn = false
            entered = false
        }
    }

    GvBackground {
        Box(modifier = Modifier.fillMaxSize()) {
            if (!isOnline) {
                // Non-blocking: cached catalog/installed/favorites stay
                // browsable; only network actions will fail/retry.
                Snackbar(
                    modifier =
                        Modifier.align(Alignment.TopCenter)
                            .statusBarsPadding().padding(12.dp),
                    action = {
                        Text(
                            "Retry",
                            modifier =
                                Modifier.clickable { state.refreshGames() }
                                    .padding(8.dp),
                        )
                    },
                ) { Text("You're offline — showing saved games") }
            }
            when {
                // Route the moment session verification finishes.
                !state.sessionChecked -> SplashScreen()
                state.showAuth ->
                    AuthScreen(
                        state = state,
                        initialRegisterMode = authRegisterMode,
                        onGuest = {
                            state.closeAuth()
                            entered = true
                        },
                    )
                !entered && !state.isSignedIn ->
                    WelcomeScreen(
                        onGetStarted = {
                            authRegisterMode = true
                            state.openAuth()
                        },
                        onLogin = {
                            authRegisterMode = false
                            state.openAuth()
                        },
                        onGuest = { entered = true },
                    )
                else -> MainShell(state)
            }

            // Expandable download mini-player (tap to expand).
            state.downloadProgress?.let { progress ->
                DownloadMiniPlayer(
                    state = state,
                    progress = progress,
                    modifier =
                        Modifier
                            .align(Alignment.BottomCenter)
                            .navigationBarsPadding()
                            .padding(horizontal = 16.dp, vertical = 18.dp),
                )
            }

            SnackbarHost(
                hostState = snackbarHostState,
                modifier =
                    Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(bottom = 92.dp, start = 16.dp, end = 16.dp),
            ) { data ->
                Snackbar(
                    containerColor = GvColors.BgNav,
                    contentColor = GvColors.Text,
                    shape = RoundedCornerShape(16.dp),
                ) {
                    Text(data.visuals.message)
                }
            }
        }
    }
}

@Composable
private fun MainShell(state: AppState) {
    Column(modifier = Modifier.fillMaxSize()) {
        Box(
            modifier =
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .statusBarsPadding(),
        ) {
            val selectedGame = state.selectedGame
            when {
                state.showNotifications -> NotificationsScreen(state)
                state.showDeveloperStudio -> DeveloperStudioScreen(state)
                // GV Economy reuses the dedicated wallet/ledger screen.
                state.showEconomy || state.showTransactions ->
                    TransactionsScreen(state)
                state.showInventory -> InventoryScreen(state)
                state.showSettings -> SettingsScreen(state)
                selectedGame != null -> GameDetailsScreen(state, selectedGame)
                else ->
                    when (state.destination) {
                        Destination.HOME -> HomeScreen(state)
                        Destination.DISCOVER -> DiscoverScreen(state)
                        Destination.GAMES -> GamesScreen(state)
                        Destination.FRIENDS -> FriendsScreen(state)
                        Destination.PROFILE -> ProfileScreen(state)
                    }
            }
        }
        BottomNav(state)
    }
}

/** Bottom nav: 24dp filled/outlined vector icon, >=48dp touch target, neon pill/dot when active, muted outlined when inactive. */
@Composable
private fun BottomNav(state: AppState) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .background(GvColors.BgNav)
                .border(1.5.dp, GvColors.Line)
                .navigationBarsPadding()
                .padding(horizontal = 8.dp, vertical = 6.dp),
    ) {
        Destination.entries.forEach { destination ->
            val selected =
                state.destination == destination &&
                    state.selectedGame == null && !state.showSettings &&
                    !state.showNotifications && !state.showTransactions &&
                    !state.showInventory && !state.showEconomy &&
                    !state.showDeveloperStudio
            Column(
                modifier =
                    Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .semantics {
                            role = Role.Tab
                            this.selected = selected
                            contentDescription = destination.label
                        }
                        .clickable { state.navigate(destination) }
                        .padding(vertical = 2.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                GvBottomNavIcon(destination.iconName, selected = selected)
                Text(
                    text = destination.label,
                    color = gvBottomNavLabelColor(selected),
                    fontSize = 11.5.sp,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                )
                Spacer(Modifier.height(2.dp))
                Box(
                    modifier =
                        Modifier
                            .size(4.dp)
                            .clip(CircleShape)
                            .background(
                                if (selected) GvColors.Violet else Color.Transparent,
                            ),
                )
            }
        }
    }
}

@Composable
private fun SplashScreen() {
    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(horizontal = 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(88.dp))
        SplashRing()
        Text(
            text = "GAMEVERSE",
            color = GvColors.Text,
            fontSize = 40.sp,
            fontWeight = FontWeight.Black,
            letterSpacing = 2.sp,
            modifier = Modifier.padding(top = 26.dp),
        )
        Text(
            text = "YOUR WORLD. YOUR GAMES.",
            color = GvColors.Accent2,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 3.sp,
            modifier = Modifier.padding(top = 6.dp),
        )
        Spacer(Modifier.height(70.dp))
        SplashLoadBar()
        Text(
            text = "Loading GameVerse…",
            color = GvColors.Muted,
            fontSize = 14.sp,
            modifier = Modifier.padding(top = 12.dp),
        )
    }
}

@Composable
private fun WelcomeScreen(
    onGetStarted: () -> Unit,
    onLogin: () -> Unit,
    onGuest: () -> Unit,
) {
    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 18.dp, vertical = 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Responsive hero: 48% of the available height at any screen
        // size (no fixed 380dp that clipped on short screens); the
        // actions below take the remaining weight and scroll if the
        // screen is too short for them.
        AssetImage(
            path = "brand/logo.png",
            contentDescription = "GameVerse Boy and Girl characters",
            modifier =
                Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(0.48f)
                    .shadow(26.dp, RoundedCornerShape(30.dp), spotColor = GvColors.Purple)
                    .clip(RoundedCornerShape(30.dp))
                    .border(1.5.dp, GvColors.Violet, RoundedCornerShape(30.dp)),
            contentScale = ContentScale.Crop,
        )
        Column(
            modifier =
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Spacer(Modifier.height(22.dp))
            Text(
                text = "Welcome to\nGameVerse",
                color = GvColors.Text,
                fontSize = 28.sp,
                lineHeight = 34.sp,
                fontWeight = FontWeight.Black,
                textAlign = TextAlign.Center,
            )
            Text(
                text = "Discover thousands of games\nand play together!",
                color = GvColors.Muted,
                fontSize = 14.sp,
                lineHeight = 21.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 12.dp),
            )
            Text(
                text = "●○○",
                color = GvColors.Violet,
                letterSpacing = 8.sp,
                modifier = Modifier.padding(top = 22.dp, bottom = 4.dp),
            )
            GvButton("Get Started", onGetStarted)
            Spacer(Modifier.height(16.dp))
            GvOutlineButton("Login", onLogin)
            Text(
                text = "Play as guest",
                color = GvColors.Accent2,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                modifier =
                    Modifier
                        .clickable { onGuest() }
                        .padding(10.dp),
            )
            Spacer(Modifier.size(8.dp))
        }
    }
}

/**
 * Floating download bar / mini-player. Collapsed it shows title +
 * percent + progress; tapping expands it to size detail and actions.
 *
 * The download manager supports Cancel only — there is no pause/resume
 * API — so Pause is shown disabled as Coming Soon rather than faked.
 * Cancelling keeps the partial file; the next Play resumes it.
 */
@Composable
private fun DownloadMiniPlayer(
    state: AppState,
    progress: DownloadProgress,
    modifier: Modifier = Modifier,
) {
    var expanded by remember(progress.gameId) { mutableStateOf(false) }
    var cancelling by remember(progress.gameId) { mutableStateOf(false) }
    val title =
        state.games.firstOrNull { it.id == progress.gameId }?.title
            ?: "Resource loading"
    Column(
        modifier =
            modifier
                .widthIn(max = 520.dp)
                .fillMaxWidth()
                .shadow(24.dp, RoundedCornerShape(20.dp), ambientColor = Color.Black)
                .clip(RoundedCornerShape(20.dp))
                .background(GvColors.BgNav)
                .border(1.5.dp, GvColors.Violet, RoundedCornerShape(20.dp))
                .clickable { expanded = !expanded }
                .semantics {
                    contentDescription =
                        "$title download ${(progress.fraction * 100).toInt()} percent. " +
                        if (expanded) "Tap to collapse" else "Tap to expand"
                }
                .padding(horizontal = 18.dp, vertical = 15.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = if (cancelling) "Cancelling $title…" else title,
                color = GvColors.Text,
                fontSize = 14.5.sp,
                fontWeight = FontWeight.ExtraBold,
                modifier = Modifier.weight(1f),
            )
            Text(
                text =
                    "${(progress.fraction * 100).toInt()}% " +
                        if (expanded) "▾" else "▸",
                color = GvColors.Text,
                fontSize = 14.5.sp,
                fontWeight = FontWeight.ExtraBold,
            )
        }
        Spacer(Modifier.height(9.dp))
        LinearProgressIndicator(
            progress = { progress.fraction },
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(10.dp)
                    .clip(RoundedCornerShape(99.dp)),
            color = GvColors.Pink,
            trackColor = GvColors.Card2,
        )
        if (expanded) {
            Spacer(Modifier.height(10.dp))
            Text(
                text =
                    if (progress.totalBytes > 0) {
                        "${formatBytes(progress.bytesDownloaded)} of " +
                            formatBytes(progress.totalBytes)
                    } else {
                        "Preparing download…"
                    },
                color = GvColors.Muted,
                fontSize = 12.5.sp,
            )
            Text(
                text =
                    "Pause is coming soon. Cancelling keeps the " +
                        "partial download — the next Play resumes it.",
                color = GvColors.Muted,
                fontSize = 12.5.sp,
                modifier = Modifier.padding(top = 4.dp),
            )
            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(modifier = Modifier.weight(1f)) {
                    GvOutlineButton(
                        text = "Pause · Coming Soon",
                        onClick = {},
                        enabled = false,
                    )
                }
                Box(modifier = Modifier.weight(1f)) {
                    GvButton(
                        text = if (cancelling) "Cancelling…" else "Cancel",
                        onClick = {
                            cancelling = true
                            state.cancelDownload(progress.gameId)
                        },
                        enabled = !cancelling,
                    )
                }
            }
        }
    }
}

private fun formatBytes(bytes: Long): String =
    when {
        bytes >= 1_000_000 -> "%.1f MB".format(bytes / 1_000_000.0)
        bytes >= 1_000 -> "%.1f KB".format(bytes / 1_000.0)
        else -> "$bytes B"
    }

/**
 * Developer Studio destination. Studio itself lives on the website
 * (create/build/publish there); this dedicated in-app screen is the
 * honest landing for the Profile row — in-app Studio is Coming Soon
 * and its button stays disabled until it really exists.
 */
@Composable
private fun DeveloperStudioScreen(state: AppState) {
    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 6.dp),
    ) {
        GvTopBar(
            title = "Developer Studio",
            onBack = { state.closeDeveloperStudio() },
        )
        GvCard {
            GvIcon("controller", size = 48.dp)
            Text(
                text = "Create. Build. Publish.",
                color = GvColors.Text,
                fontSize = 20.sp,
                fontWeight = FontWeight.Black,
                modifier = Modifier.padding(top = 12.dp),
            )
            Text(
                text =
                    if (state.user?.developerEnabled == true) {
                        "Your developer account is enabled. Build and " +
                            "publish games from Developer Studio on the " +
                            "GameVerse website — published games then " +
                            "appear here in the app."
                    } else {
                        "Developer Studio lives on the GameVerse website. " +
                            "Enable your developer account there to build " +
                            "and publish games; published games then " +
                            "appear here in the app."
                    },
                color = GvColors.Muted,
                fontSize = 14.sp,
                lineHeight = 20.sp,
                modifier = Modifier.padding(top = 8.dp),
            )
            Spacer(Modifier.height(16.dp))
            GvButton(
                text = "Open Developer Studio (website)",
                onClick = { state.openDeveloperStudioWebsite() },
            )
            Spacer(Modifier.height(12.dp))
            GvOutlineButton(
                text = "In-app Studio · Coming Soon",
                onClick = {},
                enabled = false,
            )
        }
        Spacer(Modifier.height(16.dp))
        GvSmallButton(
            text = "Back to Profile",
            onClick = {
                state.closeDeveloperStudio()
                state.navigate(Destination.PROFILE)
            },
            outline = true,
        )
    }
}
