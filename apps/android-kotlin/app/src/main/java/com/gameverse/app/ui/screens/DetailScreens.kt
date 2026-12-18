package com.gameverse.app.ui.screens

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.provider.Settings as AndroidSettings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.gameverse.app.BuildConfig
import com.gameverse.app.core.AppConfig
import com.gameverse.app.core.CrashCapture
import com.gameverse.app.data.model.Game
import com.gameverse.app.data.settings.GraphicsQuality
import com.gameverse.app.nativebridge.NativeRuntime
import com.gameverse.app.ui.AppState
import com.gameverse.app.ui.Destination
import com.gameverse.app.ui.components.GameChips
import com.gameverse.app.ui.components.GameHeroArt
import com.gameverse.app.ui.components.GvButton
import com.gameverse.app.ui.components.GvCard
import com.gameverse.app.ui.components.GvChip
import com.gameverse.app.ui.components.GvIcon
import com.gameverse.app.ui.components.GvOutlineButton
import com.gameverse.app.ui.components.GvPlayButton
import com.gameverse.app.ui.components.GvRow
import com.gameverse.app.ui.components.GvSwitch
import com.gameverse.app.ui.components.GvTextField
import com.gameverse.app.ui.components.GvTopBar
import com.gameverse.app.ui.components.LogoImage
import com.gameverse.app.ui.components.SectionTitle
import com.gameverse.app.ui.components.gameGradient
import com.gameverse.app.ui.theme.GvColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Login / Register / Game details / Settings.
 *
 * Honesty rules kept here: the [Game] model carries no trailer,
 * screenshots, package size, minimum RAM, changelog or review-list
 * fields, and there is no password-change / account-delete / 2FA /
 * linked-device API, so those surfaces show real data only, an honest
 * placeholder, or a disabled "Coming soon" row — never invented data
 * or a fake backend call. Payment and email verification stay
 * disabled. App-front Appearance is the Dark mode toggle (plus the
 * local language/haptics/reduced-motion preferences); full in-game
 * settings stay in GameActivity, this screen only sets defaults.
 */
@Composable
fun AuthScreen(
    state: AppState,
    initialRegisterMode: Boolean = false,
    onGuest: () -> Unit = {},
) {
    var registerMode by remember(initialRegisterMode) { mutableStateOf(initialRegisterMode) }
    var email by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var mfaCode by remember { mutableStateOf("") }

    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(if (registerMode) 28.dp else 44.dp))
        LogoImage(size = 92.dp, corner = 26.dp)
        Text(
            text = "GAMEVERSE",
            color = GvColors.Text,
            fontSize = 30.sp,
            fontWeight = FontWeight.Black,
            letterSpacing = 2.sp,
            modifier = Modifier.padding(top = 18.dp),
        )
        Text(
            text =
                if (registerMode) {
                    "ONE ACCOUNT · PLAYER + DEVELOPER"
                } else {
                    "YOUR WORLD. YOUR GAMES."
                },
            color = GvColors.Accent2,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 3.sp,
            modifier = Modifier.padding(top = 6.dp, bottom = 8.dp),
        )
        GvTextField(
            label = "Email",
            value = email,
            onValueChange = { email = it },
            placeholder = "you@example.com",
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
        )
        if (registerMode) {
            GvTextField(
                label = "Username",
                value = username,
                onValueChange = { username = it },
                placeholder = "3-20 letters, numbers, _",
            )
        }
        GvTextField(
            label = "Password",
            value = password,
            onValueChange = { password = it },
            placeholder = if (registerMode) "At least 8 characters" else "Your password",
            password = true,
        )
        if (!registerMode) {
            GvTextField(
                label = "Authenticator code (if enabled)",
                value = mfaCode,
                onValueChange = { input -> mfaCode = input.filter { it.isDigit() }.take(8) },
                placeholder = "6-digit code",
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
            )
        }
        Spacer(Modifier.height(16.dp))
        GvButton(
            text = if (registerMode) "Sign up" else "Log in",
            onClick = {
                if (registerMode) {
                    state.register(email, username, password)
                } else {
                    state.login(email, password, mfaCode.ifBlank { null })
                }
            },
            enabled =
                !state.loading && email.isNotBlank() && password.isNotBlank() &&
                    (!registerMode || username.isNotBlank()),
        )
        Spacer(Modifier.height(16.dp))
        if (registerMode) {
            Text(
                text = "Already have an account? Log in",
                color = GvColors.Accent2,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                modifier =
                    Modifier
                        .clickable { registerMode = false }
                        .padding(10.dp),
            )
        } else {
            GvOutlineButton("Create account", onClick = { registerMode = true })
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
        }
    }
}

@Composable
// detekt: Declarative Compose screen; branches are UI states.
@Suppress("CyclomaticComplexMethod")
fun GameDetailsScreen(state: AppState, game: Game) {
    var privateRoom by remember(game.id) { mutableStateOf(false) }
    // Persisted local favorite (survives restart; see FavoritesStore).
    val favorite = state.isFavorite(game.id)
    var showRating by remember(game.id) { mutableStateOf(false) }
    var pickedStars by remember(game.id) { mutableStateOf(0) }
    var showHeaderZoom by remember(game.id) { mutableStateOf(false) }
    var aboutExpanded by remember(game.id) { mutableStateOf(false) }
    val localVersion = state.localVersion(game.id)
    // Real package size only when this game is in the installed list.
    val installedSize =
        state.installedGames
            .firstOrNull { it.gameId == game.id }?.packageSize
    val updateAvailable =
        localVersion != null &&
            game.currentVersion != null && localVersion != game.currentVersion

    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            // Bottom room for the sticky CTA bar.
            contentPadding = PaddingValues(bottom = 168.dp),
        ) {
            item {
                // Full-bleed header: published thumbnail when present,
                // else bundled fallback art (GameHeroArt) — never blank.
                // No trailer field exists in the model, so no trailer
                // is faked; tapping opens the preview fullscreen/zoom.
                Box(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .height(264.dp)
                            .background(gameGradient(game))
                            .clickable { showHeaderZoom = true },
                ) {
                    GameHeroArt(game, Modifier.fillMaxSize())
                    Box(
                        modifier =
                            Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.verticalGradient(
                                        listOf(
                                            Color.Black.copy(alpha = 0.35f),
                                            Color.Transparent,
                                            GvColors.Bg.copy(alpha = 0.85f),
                                        ),
                                    ),
                                ),
                    )
                    Row(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 18.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OverlayAction("‹", "Back") { state.closeGame() }
                        Spacer(Modifier.weight(1f))
                        OverlayAction(
                            text = if (favorite) "♥" else "♡",
                            description =
                                if (favorite) {
                                    "Remove from favorites"
                                } else {
                                    "Add to favorites"
                                },
                            active = favorite,
                        ) { state.toggleFavorite(game) }
                        Spacer(Modifier.size(10.dp))
                        OverlayAction("⤴", "Share") { state.shareGame(game) }
                    }
                    Text(
                        text = "Tap to zoom",
                        color = Color.White.copy(alpha = 0.85f),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        modifier =
                            Modifier
                                .align(Alignment.BottomEnd)
                                .padding(end = 18.dp, bottom = 12.dp),
                    )
                }
            }
            item {
                Column(modifier = Modifier.padding(horizontal = 18.dp)) {
                    Row(
                        modifier = Modifier.padding(top = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = game.title,
                            color = GvColors.Text,
                            fontSize = 28.sp,
                            lineHeight = 34.sp,
                            fontWeight = FontWeight.Black,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        Text(
                            text = " ✔",
                            color = GvColors.Sky,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Black,
                        )
                    }
                    Text(
                        text = "By ${game.developerUsername}",
                        color = GvColors.Muted,
                        fontSize = 14.sp,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                    GameChips(game)

                    // Stats row: real fields only; unknown size / RAM
                    // show "—" instead of an invented number.
                    Row(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .padding(top = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        StatChip(
                            label = "Rating",
                            value =
                                if (game.ratingAvg != null && game.ratingCount > 0) {
                                    "★ ${"%.1f".format(game.ratingAvg)}"
                                } else {
                                    "—"
                                },
                            modifier = Modifier.weight(1f),
                        ) { showRating = true }
                        StatChip(
                            label = "Plays",
                            value = formatCount(game.playCount),
                            modifier = Modifier.weight(1f),
                        )
                        StatChip(
                            label = "Size",
                            value = installedSize?.let { formatBytes(it) } ?: "—",
                            modifier = Modifier.weight(1f),
                        )
                        StatChip(
                            label = "Min RAM",
                            value = "—",
                            modifier = Modifier.weight(1f),
                        )
                    }

                    SectionTitle("Screenshots")
                    // The model/API has no screenshots field yet, so
                    // this stays an honest placeholder (the old fake
                    // logo "screenshots" are gone). When screenshot
                    // URLs land in the model, render a carousel here
                    // opening FullscreenZoomDialog per shot.
                    GvCard {
                        Text(
                            "No screenshots published yet",
                            color = GvColors.Text,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            "The developer hasn't added screenshots for " +
                                "${game.title}. The header preview above " +
                                "is the game's published thumbnail.",
                            color = GvColors.Muted,
                            fontSize = 13.5.sp,
                            lineHeight = 20.sp,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                    }

                    SectionTitle("About game")
                    val description = game.description.ifBlank { "No description yet." }
                    Text(
                        text = description,
                        color = GvColors.Muted,
                        fontSize = 14.sp,
                        lineHeight = 21.sp,
                        maxLines = if (aboutExpanded) Int.MAX_VALUE else 4,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (description.length > 220) {
                        Text(
                            text = if (aboutExpanded) "Show less" else "Read more",
                            color = GvColors.Accent2,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            modifier =
                                Modifier
                                    .clickable { aboutExpanded = !aboutExpanded }
                                    .padding(vertical = 8.dp),
                        )
                    }

                    SectionTitle("What's New")
                    GvCard {
                        Text(
                            text =
                                when {
                                    updateAvailable ->
                                        "Update available: v$localVersion → " +
                                            "v${game.currentVersion}"
                                    game.currentVersion != null ->
                                        "Current version v${game.currentVersion}" +
                                            (localVersion?.let { " · installed v$it" } ?: "")
                                    else -> "Version not published yet"
                                },
                            color = GvColors.Text,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            "Release notes aren't published for this " +
                                "game yet.",
                            color = GvColors.Muted,
                            fontSize = 13.5.sp,
                            lineHeight = 20.sp,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                    }

                    SectionTitle("Player Reviews")
                    GvCard {
                        Text(
                            text =
                                if (game.ratingAvg != null && game.ratingCount > 0) {
                                    "★ ${"%.1f".format(game.ratingAvg)} from " +
                                        "${game.ratingCount} rating" +
                                        if (game.ratingCount == 1) "" else "s"
                                } else {
                                    "No ratings yet"
                                },
                            color = GvColors.Text,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.ExtraBold,
                        )
                        Text(
                            // No review-list API exists; only the
                            // aggregate rating above is real.
                            "Written reviews aren't available yet — " +
                                "ratings are shown as the average above.",
                            color = GvColors.Muted,
                            fontSize = 13.5.sp,
                            lineHeight = 20.sp,
                            modifier = Modifier.padding(top = 6.dp, bottom = 14.dp),
                        )
                        GvOutlineButton(
                            "Rate this game",
                            onClick = { showRating = true },
                        )
                    }
                }
            }
        }

        // Sticky bottom CTA: Play / Update & Play, plus Play with
        // Friend + Private toggle for multiplayer games. Play logic
        // is unchanged (state.playGame); privateRoom is kept as the
        // existing local toggle state.
        Column(
            modifier =
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(GvColors.Card)
                    .border(1.dp, GvColors.Line)
                    .padding(horizontal = 18.dp, vertical = 14.dp),
        ) {
            GvPlayButton(
                text =
                    when {
                        !state.isSignedIn -> "▶ Play"
                        localVersion != null && localVersion == game.currentVersion -> "▶ Play"
                        localVersion != null -> "▶ Update & Play"
                        else -> "▶ Play"
                    },
                onClick = { state.playGame(game) },
            )
            if (game.maxPlayers > 1) {
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(top = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        modifier =
                            Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(999.dp))
                                .background(GvColors.Card2)
                                .border(1.5.dp, GvColors.Outline, RoundedCornerShape(999.dp))
                                .clickable { state.navigate(Destination.FRIENDS) }
                                .padding(horizontal = 18.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        GvIcon("friends", size = 22.dp)
                        Spacer(Modifier.size(8.dp))
                        Text(
                            "Play with Friend",
                            color = GvColors.Text,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.ExtraBold,
                            maxLines = 1,
                        )
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            "Private",
                            color = GvColors.Text,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            if (privateRoom) "On · invited only" else "Off · public fill",
                            color = GvColors.Muted,
                            fontSize = 10.5.sp,
                        )
                    }
                    GvSwitch(privateRoom, onCheckedChange = { privateRoom = it })
                }
            }
        }
    }

    if (showRating) {
        AlertDialog(
            onDismissRequest = { showRating = false },
            containerColor = GvColors.Card,
            title = {
                Text(
                    "Rate ${game.title}",
                    color = GvColors.Text,
                    fontWeight = FontWeight.ExtraBold,
                )
            },
            text = {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        "Tap a star — 5 is best.",
                        color = GvColors.Muted,
                        fontSize = 14.sp,
                    )
                    Row(
                        modifier = Modifier.padding(vertical = 14.dp),
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        (1..5).forEach { stars ->
                            Text(
                                text = "★",
                                color =
                                    if (stars <= pickedStars) {
                                        GvColors.Gold
                                    } else {
                                        GvColors.Line
                                    },
                                fontSize = 40.sp,
                                modifier =
                                    Modifier
                                        .clickable { pickedStars = stars }
                                        .padding(horizontal = 4.dp),
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = pickedStars > 0,
                    onClick = {
                        state.rateGame(game, pickedStars)
                        showRating = false
                    },
                ) { Text("Submit rating", color = GvColors.Accent2) }
            },
            dismissButton = {
                TextButton(onClick = { showRating = false }) {
                    Text("Cancel", color = GvColors.Muted)
                }
            },
        )
    }

    if (showHeaderZoom) {
        FullscreenZoomDialog(onDismiss = { showHeaderZoom = false }) {
            GameHeroArt(game, Modifier.fillMaxSize())
        }
    }
}

/** Fullscreen pinch-zoom viewer (header preview / future screenshots). */
@Composable
private fun FullscreenZoomDialog(
    onDismiss: () -> Unit,
    content: @Composable () -> Unit,
) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .background(Color.Black)
                    .clickable { onDismiss() },
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(320.dp)
                        .graphicsLayer(
                            scaleX = scale,
                            scaleY = scale,
                            translationX = offset.x,
                            translationY = offset.y,
                        )
                        .pointerInput(Unit) {
                            detectTransformGestures { _, pan, zoom, _ ->
                                scale = (scale * zoom).coerceIn(1f, 5f)
                                offset = if (scale > 1f) offset + pan else Offset.Zero
                            }
                        },
            ) { content() }
            Text(
                "Pinch to zoom · tap outside to close",
                color = Color.White.copy(alpha = 0.8f),
                fontSize = 12.sp,
                modifier =
                    Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 28.dp),
            )
        }
    }
}

@Composable
private fun OverlayAction(
    text: String,
    description: String,
    active: Boolean = false,
    onClick: () -> Unit,
) {
    Box(
        modifier =
            Modifier
                .size(44.dp)
                .shadow(8.dp, CircleShape, spotColor = Color.Black)
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.45f))
                .border(
                    1.5.dp,
                    if (active) GvColors.Pink else Color.White.copy(alpha = 0.5f),
                    CircleShape,
                )
                .clickable(onClickLabel = description) { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            color = if (active) GvColors.Pink else Color.White,
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
private fun StatChip(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
) {
    Column(
        modifier =
            modifier
                .clip(RoundedCornerShape(16.dp))
                .background(GvColors.Card2)
                .border(1.5.dp, GvColors.Line, RoundedCornerShape(16.dp))
                .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier)
                .padding(horizontal = 6.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            value,
            color = GvColors.Text,
            fontSize = 15.sp,
            fontWeight = FontWeight.ExtraBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(label, color = GvColors.Muted, fontSize = 11.sp, maxLines = 1)
    }
}

private fun formatCount(value: Long): String =
    when {
        value >= 1_000_000 -> "${"%.1f".format(value / 1_000_000.0)}M"
        value >= 1_000 -> "${"%.1f".format(value / 1_000.0)}K"
        else -> value.toString()
    }

private fun formatBytes(bytes: Long): String =
    when {
        bytes >= 1_073_741_824L -> "${"%.1f".format(bytes / 1_073_741_824.0)} GB"
        bytes >= 1_048_576L -> "${"%.1f".format(bytes / 1_048_576.0)} MB"
        bytes >= 1_024L -> "${"%.0f".format(bytes / 1_024.0)} KB"
        else -> "$bytes B"
    }

/**
 * Local-only preferences for settings that have no field in
 * [com.gameverse.app.data.settings.AppSettings] yet (download, voice,
 * notification, language and accessibility choices). Stored on-device
 * only; nothing here is sent to the backend or faked as synced.
 */
private class DetailPrefs(context: Context) {
    private val prefs = context.getSharedPreferences("gv_detail_prefs", Context.MODE_PRIVATE)

    fun bool(
        key: String,
        default: Boolean
    ): Boolean = prefs.getBoolean(key, default)

    fun putBool(
        key: String,
        value: Boolean
    ) = prefs.edit().putBoolean(key, value).apply()

    fun int(
        key: String,
        default: Int
    ): Int = prefs.getInt(key, default)

    fun putInt(
        key: String,
        value: Int
    ) = prefs.edit().putInt(key, value).apply()

    fun string(
        key: String,
        default: String
    ): String = prefs.getString(key, null) ?: default

    fun putString(
        key: String,
        value: String
    ) = prefs.edit().putString(key, value).apply()
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit,
) {
    GvRow(
        icon = null,
        title = title,
        subtitle = subtitle,
        trailing = { GvSwitch(checked, enabled = enabled, onCheckedChange = onCheckedChange) },
    )
}

/** Disabled row for features with no backend/API yet. */
@Composable
private fun ComingSoonRow(
    title: String,
    subtitle: String
) {
    GvRow(
        icon = null,
        title = title,
        subtitle = subtitle,
        trailing = {
            Text(
                "Coming soon",
                color = GvColors.Muted,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
            )
        },
    )
}

@Composable
private fun ChipChoiceRow(
    title: String,
    subtitle: String,
    options: List<String>,
    selected: String,
    onSelect: (String) -> Unit,
) {
    Column(modifier = Modifier.padding(vertical = 12.dp)) {
        Text(title, color = GvColors.Text, fontSize = 15.5.sp, fontWeight = FontWeight.Bold)
        Text(subtitle, color = GvColors.Muted, fontSize = 12.5.sp)
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            options.forEach { option ->
                GvChip(
                    text = option,
                    selected = option == selected,
                    onClick = { onSelect(option) },
                    modifier = Modifier.weight(1f),
                    fontSize = 13.sp,
                    horizontalPadding = 4.dp,
                    verticalPadding = 9.dp,
                )
            }
        }
    }
}

@Composable
private fun SliderRow(
    title: String,
    valueLabel: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    steps: Int = 0,
    onValueChange: (Float) -> Unit,
) {
    Column(modifier = Modifier.padding(vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                title,
                color = GvColors.Text,
                fontSize = 15.5.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
            )
            Text(valueLabel, color = GvColors.Muted, fontSize = 13.sp)
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = valueRange,
            steps = steps,
            colors =
                SliderDefaults.colors(
                    thumbColor = GvColors.Violet,
                    activeTrackColor = GvColors.Violet,
                    inactiveTrackColor = GvColors.Line,
                ),
        )
    }
}

@Composable
private fun SettingsCard(content: @Composable () -> Unit) {
    GvCard(padding = 0.dp) {
        Column(modifier = Modifier.padding(horizontal = 18.dp)) { content() }
    }
}

@Composable
// detekt: Declarative Compose screen; branches are setting rows.
@Suppress("CyclomaticComplexMethod")
fun SettingsScreen(state: AppState) {
    val settings = state.settings
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val prefs = remember { DetailPrefs(context) }
    // Bump to re-read local prefs / cache size after a change.
    var tick by remember { mutableIntStateOf(0) }

    var showLogoutConfirm by remember { mutableStateOf(false) }
    var deleteStep by remember { mutableIntStateOf(0) } // 0 hidden, 1/2 confirms
    var showClearCacheConfirm by remember { mutableStateOf(false) }
    var editProfileOpen by remember { mutableStateOf(false) }
    var displayName by remember(state.user?.id) {
        mutableStateOf(state.user?.displayName ?: "")
    }
    var bio by remember(state.user?.id) { mutableStateOf(state.user?.bio ?: "") }
    var bugReport by remember { mutableStateOf("") }
    var attachLog by remember { mutableStateOf(prefs.bool("attach_log", false)) }
    var openInfo by remember { mutableStateOf<String?>(null) }

    val cacheBytes =
        remember(tick) {
            runCatching {
                context.cacheDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
            }.getOrDefault(0L)
        }
    val installedTotalBytes = state.installedGames.sumOf { it.packageSize ?: 0L }
    // Per-game storage rows need the real installed list.
    LaunchedEffect(state.isSignedIn) {
        if (state.isSignedIn) state.refreshInstalled()
    }
    val notificationsAllowed =
        remember(tick) {
            runCatching {
                val manager =
                    context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                manager.areNotificationsEnabled()
            }.getOrDefault(false)
        }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, bottom = 24.dp),
    ) {
        item { GvTopBar(title = "Settings", onBack = { state.closeSettings() }) }

        // ---- Account & Security ------------------------------------
        item {
            SectionTitle("Account & Security")
            SettingsCard {
                if (!state.isSignedIn) {
                    GvRow(
                        icon = null,
                        title = "Guest account",
                        subtitle = "Log in to manage your account",
                        onClick = { state.openAuth() },
                    )
                } else {
                    GvRow(
                        icon = null,
                        title = "Edit Profile",
                        subtitle = "${state.user?.username ?: ""} · ${state.user?.email ?: ""}",
                        onClick = { editProfileOpen = !editProfileOpen },
                    )
                    if (editProfileOpen) {
                        Column(modifier = Modifier.padding(bottom = 14.dp)) {
                            GvTextField(
                                label = "Display name",
                                value = displayName,
                                onValueChange = { displayName = it },
                                placeholder = "Shown on your profile",
                            )
                            GvTextField(
                                label = "Bio",
                                value = bio,
                                onValueChange = { bio = it },
                                placeholder = "A short line about you",
                            )
                            Spacer(Modifier.height(12.dp))
                            GvButton(
                                "Save profile",
                                onClick = { state.saveProfile(displayName, bio) },
                            )
                        }
                    }
                }
                HorizontalDivider(color = GvColors.Line)
                // No password-change API exists yet.
                ComingSoonRow("Change Password", "Password change isn't available in the app yet")
                HorizontalDivider(color = GvColors.Line)
                // Email verification is disabled (owner rule): show the
                // honest status, never claim the email is verified.
                GvRow(
                    icon = null,
                    title = "Email Verification",
                    subtitle = "Not available yet — email verification is disabled",
                    trailing = {
                        Text(
                            "Disabled",
                            color = GvColors.Muted,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    },
                )
                HorizontalDivider(color = GvColors.Line)
                ComingSoonRow(
                    "Two-Factor Authentication (2FA)",
                    "Authenticator codes are accepted at sign-in; " +
                        "setup isn't available in the app yet",
                )
                HorizontalDivider(color = GvColors.Line)
                ComingSoonRow("Linked Devices", "Device management isn't available yet")
                if (state.isSignedIn) {
                    HorizontalDivider(color = GvColors.Line)
                    GvRow(
                        icon = null,
                        title = "Log Out",
                        subtitle = "Sign out on this device",
                        onClick = { showLogoutConfirm = true },
                    )
                    HorizontalDivider(color = GvColors.Line)
                    GvRow(
                        icon = null,
                        title = "Delete Account",
                        subtitle = "Permanently delete your GameVerse account",
                        onClick = { deleteStep = 1 },
                    )
                }
            }
        }

        // ---- Downloads & Storage -----------------------------------
        item {
            SectionTitle("Downloads & Storage")
            SettingsCard {
                ToggleRow(
                    title = "Wi-Fi only downloads",
                    subtitle = "Wait for Wi-Fi before downloading game packages",
                    checked = prefs.bool("wifi_only", false),
                ) {
                    prefs.putBool("wifi_only", it)
                    tick++
                }
                HorizontalDivider(color = GvColors.Line)
                ToggleRow(
                    title = "Auto-update games",
                    subtitle = "Download game updates automatically",
                    checked = prefs.bool("auto_update", true),
                ) {
                    prefs.putBool("auto_update", it)
                    tick++
                }
                HorizontalDivider(color = GvColors.Line)
                ChipChoiceRow(
                    title = "Concurrent downloads",
                    subtitle = "How many games can download at the same time",
                    options = listOf("1", "2", "3"),
                    selected = prefs.int("concurrent_downloads", 1).toString(),
                ) {
                    prefs.putInt("concurrent_downloads", it.toInt())
                    tick++
                }
                HorizontalDivider(color = GvColors.Line)
                GvRow(
                    icon = null,
                    title = "Downloaded games",
                    subtitle =
                        if (state.installedGames.isEmpty()) {
                            "No games downloaded on this device"
                        } else {
                            "${state.installedGames.size} game(s) · " +
                                formatBytes(installedTotalBytes) + " total"
                        },
                    trailing = {},
                )
                state.installedGames.forEach { installed ->
                    HorizontalDivider(color = GvColors.Line)
                    GvRow(
                        icon = null,
                        title = installed.title,
                        subtitle =
                            "v${installed.version}" +
                                (
                                    state.localVersion(installed.gameId)
                                        ?.let { " · on device v$it" } ?: " · not on device"
                                ) +
                                if (installed.updateAvailable) " · update available" else "",
                        trailing = {
                            Text(
                                installed.packageSize?.let { formatBytes(it) } ?: "—",
                                color = GvColors.Muted,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        },
                    )
                }
                HorizontalDivider(color = GvColors.Line)
                GvRow(
                    icon = null,
                    title = "App cache",
                    subtitle =
                        "${formatBytes(cacheBytes)} of temporary files " +
                            "(downloaded games are not deleted)",
                    trailing = {
                        Text(
                            "Clear",
                            color = GvColors.Accent2,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    },
                    onClick = { showClearCacheConfirm = true },
                )
            }
        }

        // ---- Graphics & Gameplay Defaults --------------------------
        // Defaults only: the full in-game panel (zoom, FPS display,
        // resolution, Custom HUD dragging…) stays in GameActivity.
        item {
            SectionTitle("Graphics & Gameplay Defaults")
            SettingsCard {
                Text(
                    "Defaults for new games — you can still change " +
                        "these inside each game.",
                    color = GvColors.Muted,
                    fontSize = 12.5.sp,
                    modifier = Modifier.padding(top = 14.dp),
                )
                val preset =
                    prefs.string(
                        "graphics_preset",
                        when (settings.graphicsQuality) {
                            GraphicsQuality.LOW -> "Low"
                            GraphicsQuality.HIGH -> "High"
                            GraphicsQuality.ULTRA -> "Ultra"
                        },
                    )
                ChipChoiceRow(
                    title = "Graphics preset",
                    subtitle = "Auto lets the game pick for your device",
                    options = listOf("Auto", "Low", "High", "Ultra"),
                    selected = preset,
                ) { choice ->
                    prefs.putString("graphics_preset", choice)
                    when (choice) {
                        "Low" ->
                            state.updateSettings(
                                settings.copy(graphicsQuality = GraphicsQuality.LOW),
                            )
                        "High" ->
                            state.updateSettings(
                                settings.copy(graphicsQuality = GraphicsQuality.HIGH),
                            )
                        "Ultra" ->
                            state.updateSettings(
                                settings.copy(graphicsQuality = GraphicsQuality.ULTRA),
                            )
                        // Auto is a local default only; quality is
                        // left untouched until the game applies it.
                    }
                    tick++
                }
                HorizontalDivider(color = GvColors.Line)
                ChipChoiceRow(
                    title = "Target FPS",
                    subtitle = "Frame-rate target for gameplay",
                    options = listOf("30", "60"),
                    selected = prefs.int("target_fps", 60).toString(),
                ) {
                    prefs.putInt("target_fps", it.toInt())
                    tick++
                }
                HorizontalDivider(color = GvColors.Line)
                SliderRow(
                    title = "Camera sensitivity",
                    valueLabel = "${settings.cameraSensitivityPercent}%",
                    value = settings.cameraSensitivityPercent.toFloat(),
                    valueRange = 20f..300f,
                    steps = 55,
                ) {
                    state.updateSettings(
                        settings.copy(cameraSensitivityPercent = it.toInt()),
                    )
                }
                HorizontalDivider(color = GvColors.Line)
                ToggleRow(
                    title = "Invert camera",
                    subtitle = "Reverse vertical camera movement by default",
                    checked = settings.invertCamera,
                ) { state.updateSettings(settings.copy(invertCamera = it)) }
                HorizontalDivider(color = GvColors.Line)
                ChipChoiceRow(
                    title = "Custom HUD preset",
                    subtitle = "Button layout preset — drag/resize inside the game",
                    options = listOf("Default", "Compact", "Large"),
                    selected = prefs.string("hud_preset", "Default"),
                ) {
                    prefs.putString("hud_preset", it)
                    tick++
                }
            }
        }

        // ---- Voice, Audio & Privacy --------------------------------
        item {
            SectionTitle("Voice, Audio & Privacy")
            SettingsCard {
                ToggleRow(
                    title = "Show online status",
                    subtitle = "Friends can see when you play",
                    checked = settings.showOnlineStatus,
                ) { state.updateSettings(settings.copy(showOnlineStatus = it)) }
                HorizontalDivider(color = GvColors.Line)
                ChipChoiceRow(
                    title = "Who can invite you",
                    subtitle = "Game invitations from other players",
                    options = listOf("Everyone", "Friends", "Nobody"),
                    selected = prefs.string("who_can_invite", "Everyone"),
                ) {
                    prefs.putString("who_can_invite", it)
                    tick++
                }
                HorizontalDivider(color = GvColors.Line)
                ToggleRow(
                    title = "Proximity voice",
                    subtitle = "Hear and talk to nearby players in your lobby",
                    checked = settings.voiceEnabled,
                ) { state.updateSettings(settings.copy(voiceEnabled = it)) }
                HorizontalDivider(color = GvColors.Line)
                ChipChoiceRow(
                    title = "Microphone mode",
                    subtitle = "Push-to-talk or always-open mic in voice chat",
                    options = listOf("Push-to-talk", "Open mic"),
                    selected = prefs.string("voice_mode", "Open mic"),
                ) {
                    prefs.putString("voice_mode", it)
                    tick++
                }
                HorizontalDivider(color = GvColors.Line)
                SliderRow(
                    title = "Game volume",
                    valueLabel = "${settings.volumePercent}%",
                    value = settings.volumePercent.toFloat(),
                    valueRange = 0f..100f,
                ) {
                    state.updateSettings(settings.copy(volumePercent = it.toInt()))
                }
                HorizontalDivider(color = GvColors.Line)
                SliderRow(
                    title = "Voice volume",
                    valueLabel = "${prefs.int("voice_volume", 80)}%",
                    value = prefs.int("voice_volume", 80).toFloat(),
                    valueRange = 0f..100f,
                ) {
                    prefs.putInt("voice_volume", it.toInt())
                    tick++
                }
                HorizontalDivider(color = GvColors.Line)
                ToggleRow(
                    title = "Music",
                    subtitle = "Background music in games",
                    checked = settings.musicEnabled,
                ) { state.updateSettings(settings.copy(musicEnabled = it)) }
                HorizontalDivider(color = GvColors.Line)
                ToggleRow(
                    title = "Sound effects",
                    subtitle = "In-game sound effects",
                    checked = settings.soundEffectsEnabled,
                ) { state.updateSettings(settings.copy(soundEffectsEnabled = it)) }
                HorizontalDivider(color = GvColors.Line)
                TestMicRow()
            }
        }

        // ---- Notifications -----------------------------------------
        item {
            SectionTitle("Notifications")
            SettingsCard {
                GvRow(
                    icon = null,
                    title = "Push notifications",
                    subtitle =
                        if (notificationsAllowed) {
                            "Allowed by Android — no push provider is " +
                                "connected yet, alerts appear in-app"
                        } else {
                            "Blocked by Android — no push provider is " +
                                "connected yet, alerts appear in-app"
                        },
                    trailing = {
                        Text(
                            if (notificationsAllowed) "Allowed" else "Blocked",
                            color = GvColors.Muted,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    },
                )
                HorizontalDivider(color = GvColors.Line)
                GvRow(
                    icon = null,
                    title = "Android notification settings",
                    subtitle = "Open system settings for GameVerse alerts",
                    onClick = {
                        runCatching {
                            context.startActivity(
                                Intent(AndroidSettings.ACTION_APP_NOTIFICATION_SETTINGS)
                                    .putExtra(
                                        AndroidSettings.EXTRA_APP_PACKAGE,
                                        context.packageName,
                                    ),
                            )
                        }.onFailure {
                            runCatching {
                                context.startActivity(
                                    Intent(
                                        AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                        Uri.parse("package:${context.packageName}"),
                                    ),
                                )
                            }
                        }
                    },
                )
                HorizontalDivider(color = GvColors.Line)
                ToggleRow(
                    title = "Friend invitations",
                    subtitle = "In-app alerts for game invitations",
                    checked = prefs.bool("notif_invites", true),
                ) {
                    prefs.putBool("notif_invites", it)
                    tick++
                }
                HorizontalDivider(color = GvColors.Line)
                ToggleRow(
                    title = "Game updates",
                    subtitle = "In-app alerts when your games update",
                    checked = prefs.bool("notif_updates", true),
                ) {
                    prefs.putBool("notif_updates", it)
                    tick++
                }
                HorizontalDivider(color = GvColors.Line)
                ToggleRow(
                    title = "Offers & events",
                    subtitle = "In-app offers and special events",
                    checked = settings.notificationsEnabled,
                ) { state.updateSettings(settings.copy(notificationsEnabled = it)) }
            }
        }

        // ---- Appearance & Accessibility ----------------------------
        // Owner rule: app-front Appearance is the Dark mode toggle
        // (no Dark/Light/System picker); language, haptics and
        // reduced motion are local preferences below it.
        item {
            SectionTitle("Appearance & Accessibility")
            SettingsCard {
                ToggleRow(
                    title = "Dark mode",
                    subtitle =
                        if (settings.darkMode) {
                            "Dark grey / light black"
                        } else {
                            "Light grey"
                        },
                    checked = settings.darkMode,
                ) { state.updateSettings(settings.copy(darkMode = it)) }
                HorizontalDivider(color = GvColors.Line)
                ChipChoiceRow(
                    title = "Language",
                    subtitle = "Saved on this device",
                    options = listOf("English", "বাংলা"),
                    selected = prefs.string("language", "English"),
                ) {
                    prefs.putString("language", it)
                    tick++
                }
                HorizontalDivider(color = GvColors.Line)
                ToggleRow(
                    title = "Haptics",
                    subtitle = "Vibration feedback for taps",
                    checked = prefs.bool("haptics", true),
                ) { enabled ->
                    prefs.putBool("haptics", enabled)
                    if (enabled) {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    }
                    tick++
                }
                HorizontalDivider(color = GvColors.Line)
                ToggleRow(
                    title = "Reduced motion",
                    subtitle = "Reduce animations in the app",
                    checked = prefs.bool("reduced_motion", false),
                ) {
                    prefs.putBool("reduced_motion", it)
                    tick++
                }
            }
        }

        // ---- Support & About ---------------------------------------
        item {
            SectionTitle("Support & About")
            SettingsCard {
                GvRow(
                    icon = null,
                    title = "FAQ",
                    subtitle = "Common questions about GameVerse",
                    onClick = { openInfo = if (openInfo == "faq") null else "faq" },
                )
                if (openInfo == "faq") {
                    InfoText(
                        "• Games are published by developer accounts — " +
                            "the app has no built-in games.\n" +
                            "• Play downloads the game's published " +
                            "package, then opens it in the native host.\n" +
                            "• One account works for both player and " +
                            "developer (Studio is on the website).\n" +
                            "• Payments and email verification are not " +
                            "available yet.",
                    )
                }
                HorizontalDivider(color = GvColors.Line)
                GvRow(
                    icon = null,
                    title = "Report a Bug",
                    subtitle = "Describe the problem and share the report",
                    onClick = { openInfo = if (openInfo == "bug") null else "bug" },
                )
                if (openInfo == "bug") {
                    Column(modifier = Modifier.padding(bottom = 14.dp)) {
                        GvTextField(
                            label = "What happened?",
                            value = bugReport,
                            onValueChange = { bugReport = it },
                            placeholder = "Steps to reproduce the problem",
                        )
                        ToggleRow(
                            title = "Attach device log",
                            subtitle = "Include the last crash log, if any",
                            checked = attachLog,
                        ) {
                            attachLog = it
                            prefs.putBool("attach_log", it)
                        }
                        GvButton(
                            "Share bug report",
                            enabled = bugReport.isNotBlank(),
                            onClick = {
                                val logText =
                                    if (attachLog) {
                                        runCatching {
                                            CrashCapture.file(context)
                                                .takeIf { it.exists() }
                                                ?.readText()?.take(4000)
                                        }.getOrNull()
                                    } else {
                                        null
                                    }
                                val body =
                                    buildString {
                                        append(bugReport)
                                        append("\n\nApp version: ${BuildConfig.VERSION_NAME}")
                                        append("\nDevice: ${Build.MANUFACTURER} ${Build.MODEL}")
                                        append("\nAndroid: ${Build.VERSION.RELEASE}")
                                        if (logText != null) {
                                            append("\n\n--- device log ---\n")
                                            append(logText)
                                        }
                                    }
                                runCatching {
                                    context.startActivity(
                                        Intent.createChooser(
                                            Intent(Intent.ACTION_SEND).apply {
                                                type = "text/plain"
                                                putExtra(
                                                    Intent.EXTRA_SUBJECT,
                                                    "GameVerse bug report",
                                                )
                                                putExtra(Intent.EXTRA_TEXT, body)
                                            },
                                            "Share bug report",
                                        ),
                                    )
                                }.onFailure {
                                    state.showMessage("No app available to share the report")
                                }
                            },
                        )
                    }
                }
                HorizontalDivider(color = GvColors.Line)
                GvRow(
                    icon = null,
                    title = "Privacy Policy",
                    subtitle = "How GameVerse handles your data",
                    onClick = {
                        openInfo = if (openInfo == "privacy") null else "privacy"
                    },
                )
                if (openInfo == "privacy") {
                    InfoText(
                        "Your account, friends, installed games and " +
                            "cloud saves are stored on the GameVerse " +
                            "backend so they follow your account. " +
                            "Settings on this screen are stored only " +
                            "on this device unless noted. Full policy " +
                            "is on the GameVerse website.",
                    )
                }
                HorizontalDivider(color = GvColors.Line)
                GvRow(
                    icon = null,
                    title = "Terms of Service",
                    subtitle = "Rules for using GameVerse",
                    onClick = { openInfo = if (openInfo == "terms") null else "terms" },
                )
                if (openInfo == "terms") {
                    InfoText(
                        "Games on GameVerse are published by their " +
                            "developers. Don't cheat, harass other " +
                            "players, or publish content you don't own. " +
                            "Full terms are on the GameVerse website.",
                    )
                }
                HorizontalDivider(color = GvColors.Line)
                GvRow(
                    icon = null,
                    title = "Open GameVerse website",
                    subtitle = AppConfig.WEBSITE_BASE_URL,
                    onClick = {
                        runCatching {
                            context.startActivity(
                                Intent(
                                    Intent.ACTION_VIEW,
                                    Uri.parse(AppConfig.WEBSITE_BASE_URL),
                                ),
                            )
                        }
                    },
                )
                HorizontalDivider(color = GvColors.Line)
                GvRow(
                    icon = null,
                    title = "Open Source Licenses",
                    subtitle = "Libraries used by this app",
                    onClick = { openInfo = if (openInfo == "oss") null else "oss" },
                )
                if (openInfo == "oss") {
                    InfoText(
                        "AndroidX / Jetpack Compose — Apache 2.0\n" +
                            "Kotlin & kotlinx.coroutines — Apache 2.0\n" +
                            "OkHttp / Okio — Apache 2.0\n" +
                            "WebRTC — BSD 3-Clause",
                    )
                }
                HorizontalDivider(color = GvColors.Line)
                GvRow(
                    icon = null,
                    title = "About GameVerse",
                    subtitle = "Your World. Your Games.",
                    trailing = {
                        Text(
                            "v${BuildConfig.VERSION_NAME}",
                            color = GvColors.Muted,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    },
                )
            }
        }

        // Native host test is a debug-only surface.
        if (BuildConfig.DEBUG) {
            item {
                SectionTitle("Native host (debug)")
                GvCard {
                    Text(
                        text =
                            "Vulkan available: ${NativeRuntime.vulkanAvailable()}\n" +
                                "Renderer: ${NativeRuntime.rendererStatus()}\n" +
                                "Audio: ${NativeRuntime.audioStatus()}",
                        color = GvColors.Muted,
                        fontSize = 12.5.sp,
                        lineHeight = 18.sp,
                    )
                    Spacer(Modifier.height(12.dp))
                    GvOutlineButton(
                        "Open native host test",
                        onClick = { state.openNativeHostTest() },
                    )
                }
            }
        }

        item {
            Text(
                text = "GameVerse ${BuildConfig.VERSION_NAME} · ${NativeRuntime.version()}",
                color = GvColors.Muted,
                fontSize = 12.sp,
                textAlign = TextAlign.Center,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(top = 18.dp),
            )
        }
    }

    if (showLogoutConfirm) {
        AlertDialog(
            onDismissRequest = { showLogoutConfirm = false },
            containerColor = GvColors.Card,
            title = { Text("Log out?", color = GvColors.Text, fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "You'll need to log in again to play your games.",
                    color = GvColors.Muted,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showLogoutConfirm = false
                    state.logout()
                }) { Text("Log out", color = GvColors.Accent2) }
            },
            dismissButton = {
                TextButton(onClick = { showLogoutConfirm = false }) {
                    Text("Cancel", color = GvColors.Muted)
                }
            },
        )
    }

    // Dual-confirm delete flow. There is no account-delete API yet,
    // so the final step is honestly disabled instead of faking a
    // deletion.
    if (deleteStep == 1) {
        AlertDialog(
            onDismissRequest = { deleteStep = 0 },
            containerColor = GvColors.Card,
            title = {
                Text("Delete account?", color = GvColors.Text, fontWeight = FontWeight.Bold)
            },
            text = {
                Text(
                    "This would permanently delete your account, " +
                        "games and cloud saves. This cannot be undone.",
                    color = GvColors.Muted,
                )
            },
            confirmButton = {
                TextButton(onClick = { deleteStep = 2 }) {
                    Text("Continue", color = GvColors.Pink)
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteStep = 0 }) {
                    Text("Cancel", color = GvColors.Muted)
                }
            },
        )
    }
    if (deleteStep == 2) {
        AlertDialog(
            onDismissRequest = { deleteStep = 0 },
            containerColor = GvColors.Card,
            title = {
                Text("Are you sure?", color = GvColors.Text, fontWeight = FontWeight.Bold)
            },
            text = {
                Text(
                    "Account deletion isn't available in the app yet, " +
                        "so nothing will be deleted now. This step is " +
                        "ready for when deletion launches.",
                    color = GvColors.Muted,
                )
            },
            confirmButton = {
                TextButton(enabled = false, onClick = {}) {
                    Text("Delete account — coming soon", color = GvColors.Muted)
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteStep = 0 }) {
                    Text("Keep my account", color = GvColors.Accent2)
                }
            },
        )
    }

    if (showClearCacheConfirm) {
        AlertDialog(
            onDismissRequest = { showClearCacheConfirm = false },
            containerColor = GvColors.Card,
            title = {
                Text("Clear cache?", color = GvColors.Text, fontWeight = FontWeight.Bold)
            },
            text = {
                Text(
                    "This removes ${formatBytes(cacheBytes)} of " +
                        "temporary files. Downloaded games and saves " +
                        "are not touched.",
                    color = GvColors.Muted,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val freed =
                        runCatching {
                            context.cacheDir.listFiles()?.forEach { it.deleteRecursively() }
                            cacheBytes
                        }.getOrDefault(0L)
                    showClearCacheConfirm = false
                    tick++
                    state.showMessage("Cache cleared (${formatBytes(freed)})")
                }) { Text("Clear cache", color = GvColors.Accent2) }
            },
            dismissButton = {
                TextButton(onClick = { showClearCacheConfirm = false }) {
                    Text("Cancel", color = GvColors.Muted)
                }
            },
        )
    }
}

@Composable
private fun InfoText(text: String) {
    Text(
        text = text,
        color = GvColors.Muted,
        fontSize = 13.5.sp,
        lineHeight = 20.sp,
        modifier = Modifier.padding(bottom = 14.dp),
    )
}

/**
 * Real microphone check: requests RECORD_AUDIO if needed, samples
 * ~3 seconds and reports the peak level. Nothing is recorded to
 * disk or sent anywhere.
 */
@Composable
private fun TestMicRow() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf<String?>(null) }
    var testing by remember { mutableStateOf(false) }

    fun runTest() {
        if (testing) return
        testing = true
        status = "Listening… speak now"
        scope.launch(Dispatchers.IO) {
            val result =
                runCatching {
                    val sampleRate = 16_000
                    val minBuffer =
                        AudioRecord.getMinBufferSize(
                            sampleRate,
                            AudioFormat.CHANNEL_IN_MONO,
                            AudioFormat.ENCODING_PCM_16BIT,
                        )
                    check(minBuffer > 0) { "Microphone not available on this device" }
                    val recorder =
                        AudioRecord(
                            MediaRecorder.AudioSource.MIC,
                            sampleRate,
                            AudioFormat.CHANNEL_IN_MONO,
                            AudioFormat.ENCODING_PCM_16BIT,
                            minBuffer * 2,
                        )
                    try {
                        check(recorder.state == AudioRecord.STATE_INITIALIZED) {
                            "Microphone could not be opened"
                        }
                        val buffer = ShortArray(minBuffer)
                        var peak = 0
                        recorder.startRecording()
                        val deadline = System.currentTimeMillis() + 3_000
                        while (System.currentTimeMillis() < deadline) {
                            val read = recorder.read(buffer, 0, buffer.size)
                            for (i in 0 until read.coerceAtLeast(0)) {
                                val level = kotlin.math.abs(buffer[i].toInt())
                                if (level > peak) peak = level
                            }
                        }
                        recorder.stop()
                        val percent = (peak * 100 / 32_767).coerceIn(0, 100)
                        if (percent <= 1) {
                            "Microphone works, but it was very quiet — " +
                                "check it isn't muted or covered."
                        } else {
                            "Microphone works — peak level $percent%."
                        }
                    } finally {
                        recorder.release()
                    }
                }.getOrElse { "Mic test failed: ${it.message ?: "unknown error"}" }
            withContext(Dispatchers.Main) {
                status = result
                testing = false
            }
        }
    }

    val permissionLauncher =
        rememberLauncherForActivityResult(
            ActivityResultContracts.RequestPermission(),
        ) { granted ->
            if (granted) {
                runTest()
            } else {
                status = "Microphone permission denied — allow it to test your mic."
            }
        }

    Column(modifier = Modifier.padding(vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "Test microphone",
                    color = GvColors.Text,
                    fontSize = 15.5.sp,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    status ?: "Check your mic before joining voice chat",
                    color = GvColors.Muted,
                    fontSize = 12.5.sp,
                    lineHeight = 18.sp,
                )
            }
            Text(
                if (testing) "Testing…" else "Test Mic",
                color = if (testing) GvColors.Muted else GvColors.Accent2,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                modifier =
                    Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .border(1.5.dp, GvColors.Outline, RoundedCornerShape(999.dp))
                        .clickable(enabled = !testing) {
                            if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
                                PackageManager.PERMISSION_GRANTED
                            ) {
                                runTest()
                            } else {
                                permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            }
                        }
                        .padding(horizontal = 16.dp, vertical = 9.dp),
            )
        }
    }
}
