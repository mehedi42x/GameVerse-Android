package com.gameverse.app.ui.screens

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gameverse.app.data.model.Game
import com.gameverse.app.data.model.InstalledGame
import com.gameverse.app.ui.AppState
import com.gameverse.app.ui.Destination
import com.gameverse.app.ui.components.AssetImage
import com.gameverse.app.ui.components.EmptyState
import com.gameverse.app.ui.components.GameCard
import com.gameverse.app.ui.components.GameHero
import com.gameverse.app.ui.components.GameThumb
import com.gameverse.app.ui.components.GvAvatar
import com.gameverse.app.ui.components.GvBalancePill
import com.gameverse.app.ui.components.GvButton
import com.gameverse.app.ui.components.GvCard
import com.gameverse.app.ui.components.GvChip
import com.gameverse.app.ui.components.GvIcon
import com.gameverse.app.ui.components.GvIconButton
import com.gameverse.app.ui.components.GvOutlineButton
import com.gameverse.app.ui.components.GvSmallButton
import com.gameverse.app.ui.components.GvSwitch
import com.gameverse.app.ui.components.GvTopBar
import com.gameverse.app.ui.components.LoadingRow
import com.gameverse.app.ui.components.SectionTitle
import com.gameverse.app.ui.components.gvFieldColors
import com.gameverse.app.ui.theme.GvColors
import java.util.Calendar
import java.util.Locale

/**
 * Home / Discover / My Games.
 *
 * Honesty rules for data the backend does not expose yet (checked
 * against Models.kt / AppState.kt): [Game] has no package size, no
 * live online-player count, no publish/update date and no
 * voice/controller/custom-HUD flags, and there is no batch-update or
 * clear-cache API. Those surfaces are shown as unavailable / coming
 * soon below instead of being faked. Package size is real only for
 * installed games ([InstalledGame.packageSize]).
 */

private const val MB_BYTES = 1024L * 1024L

private fun formatBytes(bytes: Long?): String {
    if (bytes == null || bytes <= 0L) return "Size unknown"
    return when {
        bytes < 1024L -> "$bytes B"
        bytes < MB_BYTES -> String.format(Locale.US, "%.0f KB", bytes / 1024.0)
        bytes < 1024L * MB_BYTES ->
            String.format(Locale.US, "%.1f MB", bytes / MB_BYTES.toDouble())
        else -> String.format(Locale.US, "%.2f GB", bytes / (1024.0 * MB_BYTES))
    }
}

private fun ratingText(game: Game): String {
    val avg = game.ratingAvg
    return if (avg != null && game.ratingCount > 0) {
        "★ " + String.format(Locale.US, "%.1f", avg) + " (${game.ratingCount})"
    } else {
        "No ratings yet"
    }
}

/** Notifications icon with unread count badge (real unreadNotifications). */
@Composable
private fun NotificationButton(state: AppState) {
    Box {
        GvIconButton("chat", "Notifications") { state.openNotifications() }
        val unread = state.unreadNotifications
        if (unread > 0 && !state.notificationsUnavailable) {
            Box(
                modifier =
                    Modifier
                        .align(Alignment.TopEnd)
                        .clip(CircleShape)
                        .background(GvColors.Purple)
                        .border(1.5.dp, GvColors.Bg, CircleShape)
                        .padding(horizontal = 5.dp, vertical = 1.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (unread > 99) "99+" else unread.toString(),
                    color = Color.White,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Black,
                )
            }
        }
    }
}

/** Compact full-width pill button used inside cards (Play/Install/Join). */
@Composable
private fun CardActionButton(
    text: String,
    play: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Box(
        modifier =
            modifier
                .clip(RoundedCornerShape(999.dp))
                .background(
                    if (play) {
                        GvColors.PlayGradient
                    } else {
                        Brush.horizontalGradient(listOf(GvColors.Card2, GvColors.Card2))
                    },
                )
                .then(
                    if (play) {
                        Modifier
                    } else {
                        Modifier.border(1.5.dp, GvColors.Outline, RoundedCornerShape(999.dp))
                    },
                )
                .clickable { onClick() }
                .padding(horizontal = 16.dp, vertical = 9.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            color = if (play) GvColors.PlayText else GvColors.Text,
            fontSize = 13.5.sp,
            fontWeight = FontWeight.ExtraBold,
            maxLines = 1,
        )
    }
}

@Composable
private fun OfflineBadge(game: Game) {
    val offline = game.offlineSupported
    Box(
        modifier =
            Modifier
                .clip(RoundedCornerShape(999.dp))
                .background(if (offline) GvColors.PlayStart else GvColors.Card2)
                .padding(horizontal = 9.dp, vertical = 3.dp),
    ) {
        Text(
            if (offline) "Offline" else "Online only",
            color = if (offline) GvColors.PlayText else GvColors.Muted,
            fontSize = 11.sp,
            fontWeight = FontWeight.ExtraBold,
        )
    }
}

/** Compact Boy/Girl quick-switch pill (protected default characters). */
@Composable
private fun CharacterQuickSwitch(state: AppState) {
    val selected = if (state.user?.characterType == "girl") "girl" else "boy"
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(999.dp))
                .background(GvColors.Card)
                .border(1.5.dp, GvColors.Line, RoundedCornerShape(999.dp))
                .padding(5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Text(
            "Character",
            color = GvColors.Muted,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(start = 10.dp, end = 4.dp),
        )
        listOf("boy" to "Boy", "girl" to "Girl").forEach { (value, label) ->
            val isSelected = selected == value
            Row(
                modifier =
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(999.dp))
                        .background(
                            if (isSelected) {
                                GvColors.PrimaryGradient
                            } else {
                                Brush.horizontalGradient(listOf(GvColors.Card2, GvColors.Card2))
                            },
                        )
                        .clickable {
                            if (state.isSignedIn) state.setCharacter(value) else state.openAuth()
                        }
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                AssetImage(
                    path = "$value.webp",
                    contentDescription = "$label character",
                    modifier =
                        Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .border(1.dp, GvColors.Line, CircleShape),
                    contentScale = ContentScale.Crop,
                )
                Spacer(Modifier.width(7.dp))
                Text(
                    label,
                    color = if (isSelected) Color.White else GvColors.ChipText,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.ExtraBold,
                )
            }
        }
    }
}

@Composable
fun HomeScreen(state: AppState) {
    val greeting =
        remember {
            when (Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) {
                in 5..11 -> "Good morning"
                in 12..16 -> "Good afternoon"
                in 17..20 -> "Good evening"
                else -> "Good night"
            }
        }
    val displayName =
        state.user?.displayName?.takeIf { it.isNotBlank() }
            ?: state.user?.username
    // Highlighted hero: most-played published game (no editorial flag in API).
    val featured = remember(state.games) { state.games.maxByOrNull { it.playCount } }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, bottom = 24.dp),
    ) {
        item {
            // Top: avatar + greeting, logo, notifications with unread badge.
            // (No duplicate Discover compass icon here — bottom nav and the
            // search bar below already lead to Discover.)
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp, bottom = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(11.dp),
            ) {
                GvAvatar(
                    initial = state.user?.username ?: "P",
                    size = 46.dp,
                    onClick = { state.navigate(Destination.PROFILE) },
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        greeting,
                        color = GvColors.Muted,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        displayName ?: "Player",
                        color = GvColors.Text,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Black,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                AssetImage(
                    path = "brand/logo.png",
                    contentDescription = "GameVerse logo",
                    modifier =
                        Modifier
                            .size(38.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .border(1.dp, GvColors.Outline, RoundedCornerShape(12.dp)),
                )
                NotificationButton(state)
            }
            // Search entry — opens Discover where the real search lives.
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(999.dp))
                        .background(GvColors.Card)
                        .border(1.5.dp, GvColors.Line, RoundedCornerShape(999.dp))
                        .clickable { state.navigate(Destination.DISCOVER) }
                        .padding(horizontal = 16.dp, vertical = 13.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                GvIcon("compass", size = 24.dp)
                Text(
                    "Search games or developers…",
                    color = GvColors.Muted,
                    fontSize = 14.5.sp,
                )
            }
            Spacer(Modifier.height(12.dp))
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                GvBalancePill(state.gvBalance ?: 0) { state.openTransactions() }
            }
            Spacer(Modifier.height(12.dp))
            CharacterQuickSwitch(state)
            Spacer(Modifier.height(16.dp))
            // Hero: highlighted cover + gradient + Play Now (GameHero),
            // tapping the cover opens the game details.
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .then(
                            if (featured != null) {
                                Modifier.clickable { state.openGame(featured) }
                            } else {
                                Modifier
                            },
                        ),
            ) {
                GameHero(featured) {
                    if (featured != null) state.playGame(featured)
                }
                if (featured != null) {
                    Box(
                        modifier =
                            Modifier
                                .align(Alignment.TopStart)
                                .padding(14.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(GvColors.Card.copy(alpha = 0.85f))
                                .border(1.dp, GvColors.Outline, RoundedCornerShape(999.dp))
                                .padding(horizontal = 11.dp, vertical = 4.dp),
                    ) {
                        Text(
                            "★ Featured",
                            color = GvColors.Text,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.ExtraBold,
                        )
                    }
                }
            }
        }

        // Continue Playing: horizontal slider, direct Play per game.
        item { SectionTitle("Continue Playing") }
        if (!state.isSignedIn) {
            item {
                GvCard(padding = 0.dp) {
                    EmptyState(
                        text = "Sign in to continue your games.",
                        icon = "controller",
                        subText = "Installed games and updates will show here.",
                    )
                }
            }
        } else if (state.installedGames.isEmpty()) {
            item {
                GvCard(padding = 0.dp) {
                    EmptyState(
                        text = "No games installed yet.",
                        icon = "controller",
                        subText = "Tap Play on any game and it will appear here.",
                    )
                }
            }
        } else {
            item {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    contentPadding = PaddingValues(horizontal = 2.dp, vertical = 2.dp),
                ) {
                    items(state.installedGames, key = { "continue-${it.gameId}" }) { installed ->
                        val game = state.games.firstOrNull { it.id == installed.gameId }
                        GvCard(modifier = Modifier.width(224.dp), padding = 13.dp) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(11.dp),
                            ) {
                                if (game != null) {
                                    GameThumb(
                                        game,
                                        modifier =
                                            Modifier
                                                .size(52.dp)
                                                .clip(RoundedCornerShape(14.dp)),
                                        iconSize = 34.dp,
                                    )
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        installed.title,
                                        color = GvColors.Text,
                                        fontWeight = FontWeight.ExtraBold,
                                        fontSize = 14.5.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                                    ) {
                                        if (installed.updateAvailable) {
                                            Box(
                                                modifier =
                                                    Modifier
                                                        .size(8.dp)
                                                        .clip(CircleShape)
                                                        .background(GvColors.Gold),
                                            )
                                        }
                                        Text(
                                            text =
                                                if (installed.updateAvailable) {
                                                    "v${installed.version} → v${installed.currentVersion}"
                                                } else {
                                                    "v${installed.version}"
                                                },
                                            color =
                                                if (installed.updateAvailable) {
                                                    GvColors.Gold
                                                } else {
                                                    GvColors.Muted
                                                },
                                            fontSize = 12.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                            Spacer(Modifier.height(11.dp))
                            if (game != null) {
                                CardActionButton(
                                    text = if (installed.updateAvailable) "Update" else "▶ Play",
                                    play = !installed.updateAvailable,
                                    modifier = Modifier.fillMaxWidth(),
                                ) { state.playGame(game) }
                            } else {
                                Text(
                                    "Not in the published list anymore.",
                                    color = GvColors.Muted,
                                    fontSize = 12.sp,
                                )
                            }
                        }
                    }
                }
            }
        }

        item { SectionTitle("Trending Games", icon = "trophy") }
        if (state.loading && state.games.isEmpty()) {
            item { LoadingRow() }
        } else if (state.games.isEmpty()) {
            item {
                Text(
                    "No games published yet — developers deploy games from the website.",
                    color = GvColors.Muted,
                    fontSize = 14.sp,
                )
            }
        } else {
            item {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    contentPadding = PaddingValues(horizontal = 2.dp, vertical = 2.dp),
                ) {
                    items(
                        state.games.sortedByDescending { it.playCount },
                        key = { "popular-${it.id}" },
                    ) { game ->
                        GameCard(
                            game = game,
                            onClick = { state.openGame(game) },
                            modifier = Modifier.width(158.dp),
                        )
                    }
                }
            }
        }

        item {
            SectionTitle("Friends Playing Now")
            val playing =
                state.friends?.friends?.filter { it.inGameTitle != null }
                    .orEmpty()
            GvCard(padding = 0.dp) {
                when {
                    !state.isSignedIn ->
                        EmptyState(
                            text = "Sign in to see friends playing.",
                            icon = "friends",
                        )
                    state.friends == null ->
                        EmptyState(
                            text = "Friends list not loaded yet.",
                            icon = "friends",
                            subText = "Open the Friends tab to load it.",
                        )
                    playing.isEmpty() ->
                        EmptyState(
                            text = "No friends playing yet.",
                            icon = "friends",
                            subText = "When a friend starts a game, they will show here.",
                        )
                    else ->
                        Column(modifier = Modifier.padding(16.dp)) {
                            playing.forEach { friend ->
                                // FriendEntry carries only the game title (no game
                                // id / room), so Join launches that same game;
                                // direct room join is not in the API yet.
                                val game =
                                    state.games.firstOrNull {
                                        it.title.equals(friend.inGameTitle, ignoreCase = true)
                                    }
                                Row(
                                    modifier = Modifier.padding(vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(11.dp),
                                ) {
                                    Box {
                                        GvAvatar(initial = friend.username, size = 42.dp)
                                        Box(
                                            modifier =
                                                Modifier
                                                    .align(Alignment.BottomEnd)
                                                    .size(11.dp)
                                                    .clip(CircleShape)
                                                    .background(GvColors.PlayStart)
                                                    .border(2.dp, GvColors.Card, CircleShape),
                                        )
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            friend.username,
                                            color = GvColors.Text,
                                            fontWeight = FontWeight.ExtraBold,
                                            fontSize = 14.5.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            "Playing ${friend.inGameTitle}",
                                            color = GvColors.Muted,
                                            fontSize = 12.5.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    if (game != null) {
                                        CardActionButton("Join", play = true) {
                                            state.playGame(game)
                                        }
                                    } else {
                                        CardActionButton("View", play = false) {
                                            state.navigate(Destination.FRIENDS)
                                        }
                                    }
                                }
                            }
                            Text(
                                "Join launches the same game — joining a friend's " +
                                    "exact room is coming soon.",
                                color = GvColors.Muted,
                                fontSize = 11.5.sp,
                                modifier = Modifier.padding(top = 6.dp),
                            )
                        }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------
// Discover
// ---------------------------------------------------------------------

private enum class SortOption(val label: String, val available: Boolean, val note: String?) {
    TRENDING("Trending", true, "By total plays until a trending feed exists"),
    MOST_PLAYED("Most Played", true, null),
    TOP_RATED("Top Rated", true, null),
    NEWEST("Newest", false, "Coming soon — publish dates are not in the API yet"),
    SMALLEST("Smallest", true, "Known sizes first; size is known after install"),
}

private data class DiscoverFilters(
    val sort: SortOption = SortOption.TRENDING,
    val offlineOnly: Boolean = false,
    val multiplayerOnly: Boolean = false,
    /** Null = any size; otherwise only known sizes at or under this. */
    val sizeLimitBytes: Long? = null,
) {
    val activeCount: Int
        get() =
            listOf(offlineOnly, multiplayerOnly, sizeLimitBytes != null)
                .count { it } + if (sort != SortOption.TRENDING) 1 else 0
}

// Recent searches: device-local only (no backend search-history API).
private const val DISCOVER_PREFS = "gv_discover"
private const val KEY_RECENT_SEARCHES = "recent_searches"

private fun loadRecentSearches(context: Context): List<String> =
    context.getSharedPreferences(DISCOVER_PREFS, Context.MODE_PRIVATE)
        .getString(KEY_RECENT_SEARCHES, null)
        ?.split('\n')
        ?.filter { it.isNotBlank() }
        ?: emptyList()

private fun saveRecentSearches(
    context: Context,
    searches: List<String>
) {
    context.getSharedPreferences(DISCOVER_PREFS, Context.MODE_PRIVATE)
        .edit()
        .putString(KEY_RECENT_SEARCHES, searches.joinToString("\n"))
        .apply()
}

/** Rich Discover card: cover, rating, size, favorite, install/play. */
@Composable
private fun RichGameCard(
    state: AppState,
    game: Game,
    sizeBytes: Long?,
    modifier: Modifier = Modifier,
) {
    val installed = state.installedGames.firstOrNull { it.gameId == game.id }
    val favorite = state.isFavorite(game.id)
    Column(
        modifier =
            modifier
                .clip(RoundedCornerShape(20.dp))
                .background(GvColors.Card)
                .border(1.5.dp, GvColors.Line, RoundedCornerShape(20.dp))
                .clickable { state.openGame(game) },
    ) {
        Box {
            GameThumb(
                game,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(96.dp),
                iconSize = 52.dp,
            )
            if (game.offlineSupported) {
                Box(modifier = Modifier.align(Alignment.TopStart).padding(8.dp)) {
                    OfflineBadge(game)
                }
            }
            Box(
                modifier =
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp)
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(GvColors.Card.copy(alpha = 0.88f))
                        .border(1.dp, GvColors.Outline, CircleShape)
                        .clickable { state.toggleFavorite(game) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    if (favorite) "★" else "☆",
                    color = if (favorite) GvColors.Gold else GvColors.Muted,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Black,
                )
            }
        }
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Text(
                game.title,
                color = GvColors.Text,
                fontSize = 15.sp,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                "by ${game.developerUsername}",
                color = GvColors.Muted,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(5.dp))
            Text(
                ratingText(game) + " · " + formatBytes(sizeBytes),
                color = GvColors.Muted,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                // No live online-player count in the API; show real
                // play count and lobby capacity instead.
                "▶ ${game.playCount} plays · up to ${game.maxPlayers} players",
                color = GvColors.Muted,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(9.dp))
            CardActionButton(
                text =
                    when {
                        installed?.updateAvailable == true -> "Update"
                        installed != null -> "▶ Play"
                        else -> "Install"
                    },
                play = installed != null && !installed.updateAvailable,
                modifier = Modifier.fillMaxWidth(),
            ) { state.playGame(game) }
        }
    }
}

@Composable
private fun CuratedRow(
    state: AppState,
    title: String,
    subtitle: String,
    games: List<Game>,
    sizeByGameId: Map<String, Long?>,
    emptyText: String,
) {
    SectionTitle(title)
    Text(
        subtitle,
        color = GvColors.Muted,
        fontSize = 12.5.sp,
        modifier = Modifier.padding(bottom = 10.dp),
    )
    if (games.isEmpty()) {
        GvCard(padding = 14.dp) {
            Text(emptyText, color = GvColors.Muted, fontSize = 13.sp)
        }
    } else {
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            contentPadding = PaddingValues(horizontal = 2.dp, vertical = 2.dp),
        ) {
            items(games, key = { "curated-$title-${it.id}" }) { game ->
                RichGameCard(
                    state = state,
                    game = game,
                    sizeBytes = sizeByGameId[game.id],
                    modifier = Modifier.width(168.dp),
                )
            }
        }
    }
}

@Composable
private fun FilterToggleRow(
    label: String,
    note: String?,
    checked: Boolean,
    enabled: Boolean,
    onChecked: (Boolean) -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .alpha(if (enabled) 1f else 0.45f)
                .padding(vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(11.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                label,
                color = GvColors.Text,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
            )
            if (note != null) {
                Text(note, color = GvColors.Muted, fontSize = 11.5.sp)
            }
        }
        GvSwitch(checked = checked, enabled = enabled, onCheckedChange = onChecked)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FilterSortSheet(
    filters: DiscoverFilters,
    onChange: (DiscoverFilters) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = GvColors.Card,
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(start = 20.dp, end = 20.dp, bottom = 28.dp),
        ) {
            Text(
                "Filter & Sort",
                color = GvColors.Text,
                fontSize = 20.sp,
                fontWeight = FontWeight.Black,
            )
            Spacer(Modifier.height(14.dp))
            Text(
                "SORT BY",
                color = GvColors.Muted,
                fontSize = 12.sp,
                fontWeight = FontWeight.ExtraBold,
            )
            SortOption.entries.forEach { option ->
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .alpha(if (option.available) 1f else 0.45f)
                            .clickable(enabled = option.available) {
                                onChange(filters.copy(sort = option))
                            }
                            .padding(vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(11.dp),
                ) {
                    Text(
                        if (filters.sort == option) "●" else "○",
                        color =
                            if (filters.sort == option) {
                                GvColors.Violet
                            } else {
                                GvColors.Muted
                            },
                        fontSize = 17.sp,
                    )
                    Column {
                        Text(
                            option.label,
                            color = GvColors.Text,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        if (option.note != null) {
                            Text(option.note, color = GvColors.Muted, fontSize = 11.5.sp)
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            Text(
                "FILTERS",
                color = GvColors.Muted,
                fontSize = 12.sp,
                fontWeight = FontWeight.ExtraBold,
            )

            FilterToggleRow("Offline", null, filters.offlineOnly, true) {
                onChange(filters.copy(offlineOnly = it))
            }
            FilterToggleRow("Multiplayer", null, filters.multiplayerOnly, true) {
                onChange(filters.copy(multiplayerOnly = it))
            }
            // No voice / controller / custom-HUD flags on Game yet.
            FilterToggleRow("Voice chat", "Coming soon — not in the API yet", false, false) {}
            FilterToggleRow(
                "Controller / Custom HUD",
                "Coming soon — not in the API yet",
                false,
                false,
            ) {}

            Spacer(Modifier.height(8.dp))
            Text(
                "SIZE",
                color = GvColors.Muted,
                fontSize = 12.sp,
                fontWeight = FontWeight.ExtraBold,
            )
            Spacer(Modifier.height(9.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                GvChip(
                    "Any size",
                    selected = filters.sizeLimitBytes == null,
                    onClick = { onChange(filters.copy(sizeLimitBytes = null)) },
                )
                GvChip(
                    "Under 50 MB",
                    selected = filters.sizeLimitBytes == 50L * MB_BYTES,
                    onClick = { onChange(filters.copy(sizeLimitBytes = 50L * MB_BYTES)) },
                )
                GvChip(
                    "Under 200 MB",
                    selected = filters.sizeLimitBytes == 200L * MB_BYTES,
                    onClick = { onChange(filters.copy(sizeLimitBytes = 200L * MB_BYTES)) },
                )
            }
            Text(
                "Size is known only for installed games, so games with " +
                    "unknown size are hidden while a size filter is on.",
                color = GvColors.Muted,
                fontSize = 11.5.sp,
                modifier = Modifier.padding(top = 8.dp),
            )
            Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GvOutlineButton(
                    "Clear all",
                    onClick = { onChange(DiscoverFilters()) },
                    modifier = Modifier.weight(1f),
                    fillWidth = false,
                )
                GvButton(
                    "Show results",
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f),
                    fillWidth = false,
                )
            }
        }
    }
}

@Composable
// detekt: Declarative Compose screen; branches are UI states.
@Suppress("CyclomaticComplexMethod")
fun DiscoverScreen(state: AppState) {
    val context = LocalContext.current
    var query by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("All") }
    var filters by remember { mutableStateOf(DiscoverFilters()) }
    var showSheet by remember { mutableStateOf(false) }
    var recentSearches by remember { mutableStateOf(loadRecentSearches(context)) }

    fun recordSearch(raw: String) {
        val term = raw.trim()
        if (term.isEmpty()) return
        recentSearches =
            (
                listOf(term) +
                    recentSearches.filter {
                        !it.equals(term, ignoreCase = true)
                    }
            ).take(8)
        saveRecentSearches(context, recentSearches)
    }

    val sizeByGameId =
        remember(state.installedGames) {
            state.installedGames.associate { it.gameId to it.packageSize }
        }
    val categories =
        remember(state.games) {
            listOf("All") +
                state.games
                    .map { it.category.replaceFirstChar { c -> c.uppercase() } }
                    .distinct()
                    .sorted()
        }
    // Live suggestions: matching game titles and developer names.
    val suggestions =
        remember(state.games, query) {
            if (query.isBlank()) {
                emptyList()
            } else {
                val q = query.trim()
                val titles =
                    state.games
                        .filter { it.title.contains(q, ignoreCase = true) }
                        .map { it.title }
                val developers =
                    state.games
                        .filter { it.developerUsername.contains(q, ignoreCase = true) }
                        .map { it.developerUsername }
                (titles + developers).distinct().take(6)
            }
        }
    val visible =
        remember(state.games, query, category, filters, sizeByGameId) {
            val q = query.trim()
            val filtered =
                state.games.filter { game ->
                    (
                        q.isEmpty() ||
                            game.title.contains(q, ignoreCase = true) ||
                            game.developerUsername.contains(q, ignoreCase = true) ||
                            game.description.contains(q, ignoreCase = true)
                    ) &&
                        (category == "All" || game.category.equals(category, ignoreCase = true)) &&
                        (!filters.offlineOnly || game.offlineSupported) &&
                        (!filters.multiplayerOnly || game.maxPlayers > 1) &&
                        (
                            filters.sizeLimitBytes == null ||
                                (
                                    sizeByGameId[game.id]?.let { it in 1..filters.sizeLimitBytes!! }
                                        ?: false
                                )
                        )
                }
            when (filters.sort) {
                SortOption.TRENDING, SortOption.MOST_PLAYED ->
                    filtered.sortedByDescending { it.playCount }
                SortOption.TOP_RATED ->
                    filtered.sortedWith(
                        compareByDescending<Game> { it.ratingAvg ?: -1.0 }
                            .thenByDescending { it.ratingCount }
                            .thenByDescending { it.playCount },
                    )
                SortOption.SMALLEST ->
                    filtered.sortedWith(
                        compareBy<Game> { sizeByGameId[it.id] ?: Long.MAX_VALUE }
                            .thenByDescending { it.playCount },
                    )
                // Unavailable in the sheet; fall back to most played.
                SortOption.NEWEST -> filtered.sortedByDescending { it.playCount }
            }
        }
    val browsing = query.isBlank() && category == "All" && filters.activeCount == 0
    val editorsChoice =
        remember(state.games) {
            val rated = state.games.filter { it.ratingAvg != null && it.ratingCount > 0 }
            if (rated.isNotEmpty()) {
                rated.sortedWith(
                    compareByDescending<Game> { it.ratingAvg ?: -1.0 }
                        .thenByDescending { it.playCount },
                ).take(8)
            } else {
                state.games.sortedByDescending { it.playCount }.take(8)
            }
        }
    val lightweight =
        remember(state.games, sizeByGameId) {
            state.games
                .filter { (sizeByGameId[it.id] ?: Long.MAX_VALUE) in 1..(50L * MB_BYTES) }
                .sortedBy { sizeByGameId[it.id] }
                .take(8)
        }
    val bestWithFriends =
        remember(state.games) {
            state.games.filter { it.maxPlayers > 1 }
                .sortedByDescending { it.playCount }
                .take(8)
        }
    val recentlyUpdated =
        remember(state.games, state.installedGames) {
            val updateIds =
                state.installedGames.filter { it.updateAvailable }
                    .map { it.gameId }
                    .toSet()
            state.games.filter { it.id in updateIds }
        }

    if (showSheet) {
        FilterSortSheet(
            filters = filters,
            onChange = { filters = it },
            onDismiss = { showSheet = false },
        )
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, bottom = 24.dp),
    ) {
        item {
            GvTopBar {
                NotificationButton(state)
                GvAvatar(
                    initial = state.user?.username ?: "P",
                    onClick = { state.navigate(Destination.PROFILE) },
                )
            }
            // Search: clear X, voice (coming soon — no speech API wired).
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Search games or developers…", color = GvColors.Muted) },
                singleLine = true,
                shape = RoundedCornerShape(999.dp),
                colors = gvFieldColors(),
                modifier = Modifier.fillMaxWidth(),
                leadingIcon = { GvIcon("compass", size = 28.dp) },
                trailingIcon = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        if (query.isNotEmpty()) {
                            Box(
                                modifier =
                                    Modifier
                                        .size(34.dp)
                                        .clip(CircleShape)
                                        .clickable { query = "" },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    "×",
                                    color = GvColors.Muted,
                                    fontSize = 22.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                        Box(
                            modifier =
                                Modifier
                                    .size(38.dp)
                                    .clip(CircleShape)
                                    .clickable {
                                        state.showMessage("Voice search is coming soon.")
                                    },
                            contentAlignment = Alignment.Center,
                        ) {
                            AssetImage(
                                path = "hud/mic.png",
                                contentDescription = "Voice search (coming soon)",
                                modifier = Modifier.size(24.dp).alpha(0.55f),
                                contentScale = ContentScale.Fit,
                            )
                        }
                    }
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { recordSearch(query) }),
            )
            // Recent searches (device-local) when not typing.
            if (query.isBlank() && recentSearches.isNotEmpty()) {
                Row(
                    modifier = Modifier.padding(top = 14.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "Recent searches",
                        color = GvColors.Text,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        "Clear",
                        color = GvColors.Violet,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        modifier =
                            Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable {
                                    recentSearches = emptyList()
                                    saveRecentSearches(context, emptyList())
                                }
                                .padding(horizontal = 6.dp, vertical = 3.dp),
                    )
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(recentSearches, key = { "recent-$it" }) { term ->
                        GvChip(term, selected = false, onClick = { query = term })
                    }
                }
            }
            // Live suggestions while typing.
            if (query.isNotBlank() && suggestions.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                GvCard(padding = 6.dp) {
                    suggestions.forEach { suggestion ->
                        Row(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable {
                                        query = suggestion
                                        recordSearch(suggestion)
                                    }
                                    .padding(horizontal = 10.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            GvIcon("compass", size = 20.dp)
                            Text(
                                suggestion,
                                color = GvColors.Text,
                                fontSize = 14.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
            // Category chips + filter/sort entry.
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(9.dp),
                contentPadding = PaddingValues(vertical = 14.dp),
            ) {
                item(key = "filter-button") {
                    GvChip(
                        text =
                            if (filters.activeCount > 0) {
                                "Filter · ${filters.activeCount}"
                            } else {
                                "Filter"
                            },
                        selected = filters.activeCount > 0,
                        onClick = { showSheet = true },
                    )
                }
                items(categories, key = { "chip-$it" }) { chip ->
                    GvChip(chip, selected = category == chip, onClick = { category = chip })
                }
            }
        }

        if (state.loading && state.games.isEmpty()) {
            item { LoadingRow() }
        } else if (visible.isEmpty()) {
            item {
                GvCard(padding = 0.dp) {
                    EmptyState(
                        text =
                            if (state.games.isEmpty()) {
                                "No games could be loaded."
                            } else {
                                "No games match your search."
                            },
                        icon = "controller",
                        subText = "Try clearing filters, or pick a popular game below.",
                    )
                }
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    GvOutlineButton(
                        "Clear filters",
                        onClick = {
                            query = ""
                            category = "All"
                            filters = DiscoverFilters()
                        },
                        modifier = Modifier.weight(1f),
                        fillWidth = false,
                    )
                    GvButton(
                        "Retry loading",
                        // navigate() re-runs refreshGames() for Discover.
                        onClick = { state.navigate(Destination.DISCOVER) },
                        modifier = Modifier.weight(1f),
                        fillWidth = false,
                    )
                }
                val popular = state.games.sortedByDescending { it.playCount }.take(6)
                if (popular.isNotEmpty()) {
                    SectionTitle("Popular right now")
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(popular, key = { "popular-suggest-${it.id}" }) { game ->
                            GvChip(
                                game.title,
                                selected = false,
                                onClick = {
                                    query = game.title
                                    recordSearch(game.title)
                                },
                            )
                        }
                    }
                }
            }
        } else {
            if (browsing) {
                item {
                    CuratedRow(
                        state = state,
                        title = "Editor's Choice",
                        subtitle =
                            if (editorsChoice.any { it.ratingCount > 0 }) {
                                "Highest rated by players"
                            } else {
                                "Most played right now — ratings will refine this row"
                            },
                        games = editorsChoice,
                        sizeByGameId = sizeByGameId,
                        emptyText = "No games published yet.",
                    )
                    CuratedRow(
                        state = state,
                        title = "Lightweight",
                        subtitle = "Under 50 MB, from known installed sizes",
                        games = lightweight,
                        sizeByGameId = sizeByGameId,
                        emptyText =
                            "No known sizes yet — a game's size appears " +
                                "here after it is installed on this device.",
                    )
                    CuratedRow(
                        state = state,
                        title = "Best with Friends",
                        subtitle = "Multiplayer games, most played first",
                        games = bestWithFriends,
                        sizeByGameId = sizeByGameId,
                        emptyText = "No multiplayer games published yet.",
                    )
                    CuratedRow(
                        state = state,
                        title = "Recently Updated",
                        subtitle = "Updates waiting for your installed games",
                        games = recentlyUpdated,
                        sizeByGameId = sizeByGameId,
                        emptyText =
                            "No updates waiting. Publish dates are not " +
                                "in the API yet, so this row tracks real updates only.",
                    )
                }
            }
            item {
                SectionTitle(
                    if (browsing) "All Games" else "Results (${visible.size})",
                )
            }
            // Two-column rich-card grid (chunked rows inside the column).
            items(
                visible.chunked(2),
                key = { row -> "grid-" + row.joinToString("-") { it.id } },
            ) { rowGames ->
                Row(
                    modifier = Modifier.padding(bottom = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    rowGames.forEach { game ->
                        RichGameCard(
                            state = state,
                            game = game,
                            sizeBytes = sizeByGameId[game.id],
                            modifier = Modifier.weight(1f),
                        )
                    }
                    if (rowGames.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

// ---------------------------------------------------------------------
// My Games
// ---------------------------------------------------------------------

private val storageSegmentColors =
    listOf(
        Color(0xFF7657FF),
        Color(0xFF35C8FF),
        Color(0xFF22E584),
        Color(0xFFFFB020),
        Color(0xFFFF5C8A),
        Color(0xFF9AA3B5),
    )

/** 3-dot menu: favorites (real), uninstall (real), clear cache (no API). */
@Composable
private fun GameOverflowMenu(
    state: AppState,
    game: Game?,
    installed: InstalledGame?,
    onUninstall: (InstalledGame) -> Unit,
) {
    var expanded by remember(game?.id, installed?.gameId) { mutableStateOf(false) }
    Box {
        Box(
            modifier =
                Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(GvColors.Card2)
                    .border(1.dp, GvColors.Line, CircleShape)
                    .clickable { expanded = true },
            contentAlignment = Alignment.Center,
        ) {
            Text(
                "⋮",
                color = GvColors.Text,
                fontSize = 20.sp,
                fontWeight = FontWeight.Black,
            )
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            containerColor = GvColors.Card,
        ) {
            if (game != null) {
                val favorite = state.isFavorite(game.id)
                DropdownMenuItem(
                    text = {
                        Text(
                            if (favorite) {
                                "Remove from Favorites"
                            } else {
                                "Add to Favorites"
                            },
                            color = GvColors.Text,
                        )
                    },
                    onClick = {
                        expanded = false
                        state.toggleFavorite(game)
                    },
                )
            } else {
                DropdownMenuItem(
                    text = { Text("Favorites unavailable", color = GvColors.Muted) },
                    onClick = {},
                    enabled = false,
                )
            }
            // No clear-cache API exists (only full uninstall), so this
            // stays honestly disabled instead of pretending to clear.
            DropdownMenuItem(
                text = { Text("Clear Cache · Coming Soon", color = GvColors.Muted) },
                onClick = {},
                enabled = false,
            )
            if (installed != null) {
                DropdownMenuItem(
                    text = { Text("Uninstall", color = GvColors.ErrorText) },
                    onClick = {
                        expanded = false
                        onUninstall(installed)
                    },
                )
            }
        }
    }
}

@Composable
private fun InstalledRow(
    state: AppState,
    installed: InstalledGame,
    game: Game?,
    onUninstall: (InstalledGame) -> Unit,
) {
    GvCard(modifier = Modifier.padding(top = 14.dp), padding = 14.dp) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(13.dp),
        ) {
            if (game != null) {
                GameThumb(
                    game,
                    modifier =
                        Modifier
                            .size(62.dp)
                            .clip(RoundedCornerShape(16.dp)),
                    iconSize = 38.dp,
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        installed.title,
                        color = GvColors.Text,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 15.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (installed.updateAvailable) {
                        Box(
                            modifier =
                                Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(GvColors.Gold),
                        )
                    }
                }
                Text(
                    text =
                        buildString {
                            append("v${installed.version}")
                            if (installed.updateAvailable) {
                                append(" → v${installed.currentVersion}")
                            }
                            append(" · ")
                            append(formatBytes(installed.packageSize))
                            if (state.localVersion(installed.gameId) == null) {
                                append("\nNot downloaded on this device")
                            }
                        },
                    color = GvColors.Muted,
                    fontSize = 12.5.sp,
                    lineHeight = 17.sp,
                )
                if (game != null) {
                    Spacer(Modifier.height(6.dp))
                    OfflineBadge(game)
                }
            }
            GameOverflowMenu(state, game, installed, onUninstall)
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (game != null) {
                CardActionButton(
                    text = if (installed.updateAvailable) "Update" else "▶ Play",
                    play = !installed.updateAvailable,
                    modifier = Modifier.weight(1f),
                ) { state.playGame(game) }
            }
            CardActionButton(
                text = "Uninstall",
                play = false,
                modifier = Modifier.weight(1f),
            ) { onUninstall(installed) }
        }
    }
}

/** Color-coded segmented storage bar from real installed package sizes. */
@Composable
private fun StorageCard(state: AppState) {
    val sized = state.installedGames.filter { (it.packageSize ?: 0L) > 0L }
    val totalKnown = sized.sumOf { it.packageSize ?: 0L }
    val unknownCount = state.installedGames.size - sized.size
    GvCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "Storage Used",
                color = GvColors.Text,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 16.sp,
                modifier = Modifier.weight(1f),
            )
            Text(
                if (totalKnown > 0L) formatBytes(totalKnown) else "—",
                color = GvColors.Text,
                fontWeight = FontWeight.Black,
                fontSize = 16.sp,
            )
        }
        Text(
            "${state.installedGames.size} installed game(s)" +
                if (unknownCount > 0) {
                    " · size unknown for $unknownCount"
                } else {
                    ""
                },
            color = GvColors.Muted,
            fontSize = 12.5.sp,
            modifier = Modifier.padding(top = 3.dp),
        )
        Spacer(Modifier.height(12.dp))
        if (totalKnown > 0L) {
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(13.dp)
                        .clip(RoundedCornerShape(99.dp))
                        .background(GvColors.Card2),
            ) {
                sized.forEachIndexed { index, installed ->
                    val fraction =
                        (installed.packageSize ?: 0L).toFloat() / totalKnown.toFloat()
                    if (fraction > 0f) {
                        Box(
                            modifier =
                                Modifier
                                    .weight(fraction)
                                    .height(13.dp)
                                    .background(
                                        storageSegmentColors[
                                            index % storageSegmentColors.size
                                        ],
                                    ),
                        )
                    }
                }
            }
            Spacer(Modifier.height(11.dp))
            sized
                .sortedByDescending { it.packageSize ?: 0L }
                .take(6)
                .forEach { installed ->
                    val index = sized.indexOf(installed)
                    val percent = ((installed.packageSize ?: 0L) * 100L / totalKnown)
                    Row(
                        modifier = Modifier.padding(vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(
                            modifier =
                                Modifier
                                    .size(10.dp)
                                    .clip(CircleShape)
                                    .background(
                                        storageSegmentColors[
                                            index % storageSegmentColors.size
                                        ],
                                    ),
                        )
                        Text(
                            installed.title,
                            color = GvColors.Text,
                            fontSize = 13.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            "${formatBytes(installed.packageSize)} · $percent%",
                            color = GvColors.Muted,
                            fontSize = 12.5.sp,
                        )
                    }
                }
            Text(
                "Share of downloaded game storage on this device.",
                color = GvColors.Muted,
                fontSize = 11.5.sp,
                modifier = Modifier.padding(top = 7.dp),
            )
        } else {
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(13.dp)
                        .clip(RoundedCornerShape(99.dp))
                        .background(GvColors.Card2),
            )
            Text(
                if (state.installedGames.isEmpty()) {
                    "Downloaded games will show their storage here."
                } else {
                    "Package sizes are not available from the server yet."
                },
                color = GvColors.Muted,
                fontSize = 12.5.sp,
                modifier = Modifier.padding(top = 10.dp),
            )
        }
        Spacer(Modifier.height(12.dp))
        GvOutlineButton(
            "Discover games",
            onClick = { state.navigate(Destination.DISCOVER) },
        )
    }
}

/** "My Games": Installed / Favorites / Updates tabs + storage card. */
@Composable
fun GamesScreen(state: AppState) {
    var tab by remember { mutableStateOf("Installed") }
    var uninstallTarget by remember { mutableStateOf<InstalledGame?>(null) }
    val favoriteGames = state.games.filter { state.isFavorite(it.id) }
    val updates = state.installedGames.filter { it.updateAvailable }
    val tabs =
        listOf(
            "Installed" to state.installedGames.size,
            "Favorites" to favoriteGames.size,
            "Updates" to updates.size,
        )

    uninstallTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { uninstallTarget = null },
            containerColor = GvColors.Card,
            title = {
                Text("Uninstall ${target.title}?", color = GvColors.Text)
            },
            text = {
                Text(
                    "The downloaded package (${formatBytes(target.packageSize)}) " +
                        "will be removed from this device. Your cloud save stays.",
                    color = GvColors.Muted,
                )
            },
            confirmButton = {
                GvSmallButton(
                    "Uninstall",
                    onClick = {
                        state.deleteInstalled(target.gameId)
                        uninstallTarget = null
                    },
                )
            },
            dismissButton = {
                GvSmallButton(
                    "Cancel",
                    onClick = { uninstallTarget = null },
                    outline = true,
                )
            },
        )
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, bottom = 24.dp),
    ) {
        item {
            GvTopBar(
                title = "My Games",
                onBack = { state.navigate(Destination.HOME) },
            ) {
                NotificationButton(state)
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(9.dp),
                modifier = Modifier.padding(vertical = 6.dp),
            ) {
                tabs.forEach { (name, count) ->
                    GvChip(
                        text = if (count > 0) "$name · $count" else name,
                        selected = tab == name,
                        onClick = { tab = name },
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            StorageCard(state)
        }

        when (tab) {
            "Favorites" -> {
                if (favoriteGames.isEmpty()) {
                    item {
                        GvCard(modifier = Modifier.padding(top = 14.dp), padding = 0.dp) {
                            EmptyState(
                                text = "No favorites yet.",
                                icon = "trophy",
                                subText = "Tap the star on a game in Discover to add it here.",
                            )
                        }
                    }
                } else {
                    items(favoriteGames, key = { "favorite-${it.id}" }) { game ->
                        val installed =
                            state.installedGames
                                .firstOrNull { it.gameId == game.id }
                        GvCard(modifier = Modifier.padding(top = 14.dp), padding = 14.dp) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(13.dp),
                            ) {
                                GameThumb(
                                    game,
                                    modifier =
                                        Modifier
                                            .size(62.dp)
                                            .clip(RoundedCornerShape(16.dp)),
                                    iconSize = 38.dp,
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        game.title,
                                        color = GvColors.Text,
                                        fontWeight = FontWeight.ExtraBold,
                                        fontSize = 15.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        "★ Favorite" +
                                            (game.currentVersion?.let { " · v$it" } ?: "") +
                                            " · " + formatBytes(installed?.packageSize),
                                        color = GvColors.Gold,
                                        fontSize = 12.5.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Spacer(Modifier.height(6.dp))
                                    OfflineBadge(game)
                                }
                                GameOverflowMenu(
                                    state,
                                    game,
                                    installed,
                                ) { uninstallTarget = it }
                            }
                            Spacer(Modifier.height(12.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                CardActionButton(
                                    text =
                                        when {
                                            installed?.updateAvailable == true -> "Update"
                                            installed != null -> "▶ Play"
                                            else -> "Install"
                                        },
                                    play =
                                        installed != null &&
                                            !installed.updateAvailable,
                                    modifier = Modifier.weight(1f),
                                ) { state.playGame(game) }
                                CardActionButton(
                                    text = "Remove",
                                    play = false,
                                    modifier = Modifier.weight(1f),
                                ) { state.toggleFavorite(game) }
                            }
                        }
                    }
                }
            }
            else -> {
                if (!state.isSignedIn) {
                    item {
                        GvCard(modifier = Modifier.padding(top = 14.dp), padding = 0.dp) {
                            EmptyState(
                                text = "Sign in to see your installed games.",
                                icon = "controller",
                            )
                        }
                        Spacer(Modifier.height(16.dp))
                        GvButton("Sign in", onClick = { state.openAuth() })
                    }
                } else {
                    val entries = if (tab == "Updates") updates else state.installedGames
                    if (tab == "Updates" && updates.size >= 2) {
                        item {
                            Spacer(Modifier.height(14.dp))
                            // No batch-update API: playGame downloads and
                            // launches one game, so a real "update all"
                            // cannot be faked by firing it repeatedly.
                            GvOutlineButton(
                                "Update All (${updates.size}) · Coming Soon",
                                onClick = {},
                                enabled = false,
                            )
                            Text(
                                "Batch updating is coming soon — update each " +
                                    "game below for now.",
                                color = GvColors.Muted,
                                fontSize = 12.sp,
                                modifier = Modifier.padding(top = 7.dp),
                            )
                        }
                    }
                    if (entries.isEmpty()) {
                        item {
                            GvCard(modifier = Modifier.padding(top = 14.dp), padding = 0.dp) {
                                EmptyState(
                                    text =
                                        if (tab == "Updates") {
                                            "Everything is up to date."
                                        } else {
                                            "No games installed yet — tap Play on a " +
                                                "game to download it."
                                        },
                                    icon = "controller",
                                )
                            }
                        }
                    } else {
                        items(entries, key = { "mygames-${it.gameId}" }) { installed ->
                            InstalledRow(
                                state = state,
                                installed = installed,
                                game =
                                    state.games
                                        .firstOrNull { it.id == installed.gameId },
                                onUninstall = { uninstallTarget = it },
                            )
                        }
                    }
                }
            }
        }
    }
}
