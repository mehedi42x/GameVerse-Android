package com.gameverse.app.ui.screens

import android.content.Intent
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gameverse.app.data.model.FriendEntry
import com.gameverse.app.ui.AppState
import com.gameverse.app.ui.Destination
import com.gameverse.app.ui.components.AssetImage
import com.gameverse.app.ui.components.CharacterCard
import com.gameverse.app.ui.components.EmptyState
import com.gameverse.app.ui.components.GvAvatar
import com.gameverse.app.ui.components.GvButton
import com.gameverse.app.ui.components.GvCard
import com.gameverse.app.ui.components.GvChip
import com.gameverse.app.ui.components.GvIconButton
import com.gameverse.app.ui.components.GvOutlineButton
import com.gameverse.app.ui.components.GvRow
import com.gameverse.app.ui.components.GvSearchField
import com.gameverse.app.ui.components.GvSmallButton
import com.gameverse.app.ui.components.GvTextField
import com.gameverse.app.ui.components.GvTopBar
import com.gameverse.app.ui.components.SectionTitle
import com.gameverse.app.ui.theme.GvColors
import kotlinx.coroutines.launch

/**
 * Friends / Profile.
 *
 * Honesty rules: only existing AppState APIs are wired. There is no
 * backend yet for invite, direct chat, block or report, so those are
 * shown disabled as "Coming soon" — never as dead taps. "Join" opens
 * the real game page for the title the friend is playing (the friends
 * API reports only the title, no lobby id, so a direct lobby join is
 * not possible yet). Achievements has no destination yet and is a
 * disabled Coming-soon row. GV Economy and Developer Studio both have
 * real destinations (wallet screen / website Studio) and are wired.
 */

private enum class FriendStatus { PLAYING, ONLINE, OFFLINE }

private fun FriendEntry.status(): FriendStatus =
    when {
        inGameTitle != null -> FriendStatus.PLAYING
        online -> FriendStatus.ONLINE
        else -> FriendStatus.OFFLINE
    }

private fun FriendStatus.dotColor(): Color =
    when (this) {
        FriendStatus.PLAYING -> GvColors.Accent2 // cyan
        FriendStatus.ONLINE -> GvColors.PlayStart // green
        FriendStatus.OFFLINE -> GvColors.Muted // gray
    }

@Composable
private fun FriendAvatarWithStatus(entry: FriendEntry) {
    Box {
        GvAvatar(entry.username)
        Box(
            modifier =
                Modifier
                    .align(Alignment.BottomEnd)
                    .size(13.dp)
                    .clip(CircleShape)
                    .background(entry.status().dotColor())
                    .border(2.dp, GvColors.Card, CircleShape)
                    .semantics {
                        contentDescription =
                            when (entry.status()) {
                                FriendStatus.PLAYING -> "Playing"
                                FriendStatus.ONLINE -> "Online"
                                FriendStatus.OFFLINE -> "Offline"
                            }
                    },
        )
    }
}

/** Small pill action; disabled state is visibly muted, not a dead tap. */
@Composable
private fun FriendActionButton(
    text: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier =
            Modifier
                .clip(RoundedCornerShape(999.dp))
                .background(
                    if (enabled) {
                        GvColors.PlayGradient
                    } else {
                        androidx.compose.ui.graphics.Brush.horizontalGradient(
                            listOf(GvColors.Card2, GvColors.Card2),
                        )
                    },
                )
                .then(
                    if (enabled) {
                        Modifier
                    } else {
                        Modifier.border(1.5.dp, GvColors.Line, RoundedCornerShape(999.dp))
                    },
                )
                .clickable(enabled = enabled) { onClick() }
                .padding(horizontal = 20.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = if (enabled) GvColors.PlayText else GvColors.Muted,
            fontSize = 14.sp,
            fontWeight = FontWeight.ExtraBold,
        )
    }
}

@Composable
private fun FriendRow(
    state: AppState,
    entry: FriendEntry
) {
    var menuOpen by remember(entry.id) { mutableStateOf(false) }
    val status = entry.status()
    // The friends API gives only the game title; Join opens that
    // game's real page when it is in the catalogue.
    val playingGame =
        entry.inGameTitle?.let { title ->
            state.games.firstOrNull { it.title.equals(title, ignoreCase = true) }
        }

    GvCard(modifier = Modifier.padding(top = 14.dp), padding = 14.dp) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            FriendAvatarWithStatus(entry)
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    entry.username,
                    color = GvColors.Text,
                    fontWeight = FontWeight.ExtraBold,
                )
                Text(
                    text =
                        when (status) {
                            FriendStatus.PLAYING -> "Playing ${entry.inGameTitle}"
                            FriendStatus.ONLINE -> "Online"
                            FriendStatus.OFFLINE -> "Offline"
                        },
                    color = status.dotColor(),
                    fontSize = 12.5.sp,
                )
            }
            Box {
                Box(
                    modifier =
                        Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .clickable { menuOpen = true }
                            .semantics {
                                contentDescription = "More actions for ${entry.username}"
                            },
                    contentAlignment = Alignment.Center,
                ) {
                    Text("⋮", color = GvColors.Muted, fontSize = 22.sp)
                }
                DropdownMenu(
                    expanded = menuOpen,
                    onDismissRequest = { menuOpen = false },
                ) {
                    DropdownMenuItem(
                        text = { Text("Remove friend") },
                        onClick = {
                            menuOpen = false
                            state.removeFriend(entry.id)
                        },
                    )
                    // No block/report backend exists yet.
                    DropdownMenuItem(
                        text = { Text("Block · Coming soon") },
                        onClick = {},
                        enabled = false,
                    )
                    DropdownMenuItem(
                        text = { Text("Report · Coming soon") },
                        onClick = {},
                        enabled = false,
                    )
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (status == FriendStatus.PLAYING) {
                FriendActionButton(
                    text = "Join",
                    enabled = playingGame != null,
                    onClick = { playingGame?.let { state.openGame(it) } },
                )
            } else {
                // No invite backend exists yet.
                FriendActionButton(
                    text = "Invite · Soon",
                    enabled = false,
                    onClick = {},
                )
            }
            // No direct-chat backend exists yet.
            FriendActionButton(
                text = "Chat · Soon",
                enabled = false,
                onClick = {},
            )
        }
    }
}

@Composable
fun FriendsScreen(state: AppState) {
    var query by remember { mutableStateOf("") }
    var tab by remember { mutableStateOf("Friends") }
    val friends = state.friends
    // Online first: playing, then online, then offline; A–Z inside
    // each group. The search box also filters this list locally.
    val visibleFriends =
        remember(friends, query) {
            val all = friends?.friends ?: emptyList()
            val filtered =
                if (query.isBlank()) {
                    all
                } else {
                    all.filter { it.username.contains(query.trim(), ignoreCase = true) }
                }
            filtered.sortedWith(
                compareBy<FriendEntry> { it.status().ordinal }
                    .thenBy { it.username.lowercase() },
            )
        }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, bottom = 24.dp),
    ) {
        item {
            Text(
                "Friends",
                color = GvColors.Text,
                fontSize = 28.sp,
                fontWeight = FontWeight.Black,
                modifier = Modifier.padding(top = 6.dp),
            )
            if (friends != null && friends.friends.isNotEmpty()) {
                val playing =
                    friends.friends.count {
                        it.status() == FriendStatus.PLAYING
                    }
                val online =
                    friends.friends.count {
                        it.status() == FriendStatus.ONLINE
                    }
                Text(
                    "$playing playing · $online online · " +
                        "${friends.friends.size} friends",
                    color = GvColors.Muted,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            Spacer(Modifier.height(16.dp))
            GvSearchField(query, { query = it }, "Search friends…")
            if (query.trim().length >= 2) {
                Spacer(Modifier.height(10.dp))
                GvSmallButton("Search players", onClick = { state.searchUsers(query) })
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(9.dp),
                modifier = Modifier.padding(top = 16.dp, bottom = 6.dp),
            ) {
                val friendCount = friends?.friends?.size ?: 0
                val requestCount = friends?.incoming?.size ?: 0
                GvChip(
                    "Friends ($friendCount)",
                    selected = tab == "Friends",
                    onClick = { tab = "Friends" },
                )
                GvChip(
                    "Requests ($requestCount)",
                    selected = tab == "Requests",
                    onClick = { tab = "Requests" },
                )
            }
        }
        if (!state.isSignedIn) {
            item {
                GvCard(modifier = Modifier.padding(top = 14.dp), padding = 0.dp) {
                    EmptyState(
                        text = "Sign in to see your friends.",
                        icon = "friends",
                    )
                }
                Spacer(Modifier.height(16.dp))
                GvButton("Sign in", onClick = { state.openAuth() })
            }
        } else {
            items(state.searchResults, key = { "search-${it.id}" }) { result ->
                GvCard(modifier = Modifier.padding(top = 14.dp), padding = 14.dp) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        GvAvatar(result.username)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                result.username,
                                color = GvColors.Text,
                                fontWeight = FontWeight.ExtraBold,
                            )
                            Text(
                                result.relation,
                                color = GvColors.Muted,
                                fontSize = 12.5.sp,
                            )
                        }
                        if (result.relation == "none") {
                            GvSmallButton(
                                "Add friend",
                                onClick = { state.sendFriendRequest(result.id) },
                            )
                        }
                    }
                }
            }
            if (friends == null) {
                item {
                    GvCard(modifier = Modifier.padding(top = 14.dp), padding = 0.dp) {
                        EmptyState(text = "Loading friends…", icon = "friends")
                    }
                }
            } else if (tab == "Requests") {
                if (friends.incoming.isEmpty() && friends.outgoing.isEmpty()) {
                    item {
                        GvCard(modifier = Modifier.padding(top = 14.dp), padding = 0.dp) {
                            EmptyState(text = "No friend requests.", icon = "friends")
                        }
                    }
                }
                items(friends.incoming, key = { "in-${it.id}" }) { entry ->
                    GvCard(modifier = Modifier.padding(top = 14.dp), padding = 14.dp) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            FriendAvatarWithStatus(entry)
                            Text(
                                entry.username,
                                color = GvColors.Text,
                                fontWeight = FontWeight.ExtraBold,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            GvSmallButton(
                                "Accept",
                                onClick = { state.respondFriendRequest(entry.id, true) },
                            )
                            GvSmallButton(
                                "Decline",
                                onClick = { state.respondFriendRequest(entry.id, false) },
                                outline = true,
                            )
                        }
                    }
                }
                if (friends.outgoing.isNotEmpty()) {
                    item { SectionTitle("Sent requests") }
                    items(friends.outgoing, key = { "out-${it.id}" }) { entry ->
                        GvCard(modifier = Modifier.padding(bottom = 14.dp), padding = 14.dp) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(14.dp),
                            ) {
                                FriendAvatarWithStatus(entry)
                                Column {
                                    Text(
                                        entry.username,
                                        color = GvColors.Text,
                                        fontWeight = FontWeight.ExtraBold,
                                    )
                                    Text(
                                        "Request sent",
                                        color = GvColors.Muted,
                                        fontSize = 12.5.sp,
                                    )
                                }
                            }
                        }
                    }
                }
            } else {
                if (friends.friends.isEmpty()) {
                    item {
                        GvCard(modifier = Modifier.padding(top = 14.dp), padding = 0.dp) {
                            EmptyState(
                                text = "No friends yet.",
                                icon = "friends",
                                subText = "Search for a player above.",
                            )
                        }
                    }
                } else if (visibleFriends.isEmpty()) {
                    item {
                        GvCard(modifier = Modifier.padding(top = 14.dp), padding = 0.dp) {
                            EmptyState(
                                text = "No friends match “${query.trim()}”.",
                                icon = "friends",
                                subText = "Use “Search players” to find new players.",
                            )
                        }
                    }
                } else {
                    items(visibleFriends, key = { "friend-${it.id}" }) { entry ->
                        FriendRow(state, entry)
                    }
                }
            }
            item {
                Spacer(Modifier.height(16.dp))
                GvOutlineButton(
                    "＋ Add Friend",
                    onClick = {
                        if (query.trim().length >= 2) {
                            state.searchUsers(query)
                        } else {
                            state.showMessage("Type a username above to search")
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun ComingSoonBadge() {
    Box(
        modifier =
            Modifier
                .clip(RoundedCornerShape(999.dp))
                .background(GvColors.Card2)
                .border(1.dp, GvColors.Line, RoundedCornerShape(999.dp))
                .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        Text(
            "Coming soon",
            color = GvColors.Muted,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
private fun ProfileMenuGroup(
    title: String,
    content: @Composable () -> Unit
) {
    SectionTitle(title)
    GvCard(padding = 0.dp) {
        Column(modifier = Modifier.padding(horizontal = 18.dp)) {
            content()
        }
    }
}

@Composable
private fun ProfileStatCard(
    value: String,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    GvCard(
        modifier = modifier.clickable { onClick() },
        padding = 14.dp,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                value,
                color = GvColors.Text,
                fontSize = 21.sp,
                fontWeight = FontWeight.ExtraBold,
            )
            Text(label, color = GvColors.Muted, fontSize = 12.5.sp)
            Text("›", color = GvColors.Muted, fontSize = 16.sp)
        }
    }
}

@Composable
fun ProfileScreen(state: AppState) {
    val user = state.user
    val context = LocalContext.current
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var displayName by remember(user?.id) {
        mutableStateOf(user?.displayName ?: "")
    }
    var bio by remember(user?.id) { mutableStateOf(user?.bio ?: "") }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, bottom = 24.dp),
    ) {
        item {
            GvTopBar(title = "Profile") {
                GvIconButton("settings", "Settings") { state.openSettings() }
            }
        }
        if (!state.isSignedIn || user == null) {
            item {
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    GvAvatar("P", size = 104.dp)
                }
                Text(
                    "Player",
                    color = GvColors.Text,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.ExtraBold,
                    textAlign = TextAlign.Center,
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp),
                )
                Text(
                    "ID: —",
                    color = GvColors.Muted,
                    fontSize = 12.5.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(16.dp))
                GvButton("Sign in", onClick = { state.openAuth() })
            }
        } else {
            item {
                // Avatar with edit pencil: there is no avatar-upload
                // API yet, so the pencil jumps to the real edit form
                // (display name / bio) below instead of faking upload.
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    Box {
                        GvAvatar(user.username, size = 104.dp)
                        Box(
                            modifier =
                                Modifier
                                    .align(Alignment.BottomEnd)
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(GvColors.Purple)
                                    .border(2.5.dp, GvColors.Bg, CircleShape)
                                    .clickable {
                                        scope.launch {
                                            listState.animateScrollToItem(2)
                                        }
                                    }
                                    .semantics { contentDescription = "Edit profile" },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                "✎",
                                color = Color.White,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }
                Text(
                    text = user.displayName?.ifEmpty { null } ?: user.username,
                    color = GvColors.Text,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.ExtraBold,
                    textAlign = TextAlign.Center,
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp),
                )
                Text(
                    text = "@${user.username} · ${user.email}",
                    color = GvColors.Muted,
                    fontSize = 12.5.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (!user.bio.isNullOrBlank()) {
                    Text(
                        text = user.bio,
                        color = GvColors.Text,
                        fontSize = 13.5.sp,
                        textAlign = TextAlign.Center,
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .padding(top = 8.dp, start = 24.dp, end = 24.dp),
                    )
                }
                Spacer(Modifier.height(14.dp))
                GvOutlineButton(
                    "Share Profile",
                    onClick = {
                        // Real Android share sheet; no profile deep
                        // link exists yet, so share plain text only.
                        val share =
                            Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(
                                    Intent.EXTRA_TEXT,
                                    "Add me on GameVerse — @${user.username}",
                                )
                            }
                        runCatching {
                            context.startActivity(
                                Intent.createChooser(share, "Share Profile"),
                            )
                        }.onFailure {
                            state.showMessage("No app available to share with")
                        }
                    },
                )
                // Clickable stat cards, each to its real destination.
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(top = 20.dp, bottom = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    ProfileStatCard(
                        value = "${state.friends?.friends?.size ?: 0}",
                        label = "Friends",
                        onClick = { state.navigate(Destination.FRIENDS) },
                        modifier = Modifier.weight(1f),
                    )
                    ProfileStatCard(
                        value = "${state.installedGames.size}",
                        label = "Games Played",
                        onClick = { state.navigate(Destination.GAMES) },
                        modifier = Modifier.weight(1f),
                    )
                    ProfileStatCard(
                        value = "${state.gvBalance ?: 0} GV",
                        label = "GV Coin",
                        onClick = { state.openTransactions() },
                        modifier = Modifier.weight(1f),
                    )
                }
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    CharacterCard(
                        label = "Boy",
                        assetPath = "boy.webp",
                        selected = user.characterType != "girl",
                        onClick = { state.setCharacter("boy") },
                        modifier = Modifier.weight(1f),
                    )
                    CharacterCard(
                        label = "Girl",
                        assetPath = "girl.webp",
                        selected = user.characterType == "girl",
                        onClick = { state.setCharacter("girl") },
                        modifier = Modifier.weight(1f),
                    )
                }

                ProfileMenuGroup("Gaming") {
                    GvRow(
                        icon = "bag",
                        title = "Inventory",
                        subtitle = "${state.installedGames.size} installed game(s)",
                        onClick = { state.openInventory() },
                    )
                    HorizontalDivider(color = GvColors.Line)
                    // No achievements destination/backend yet: disabled
                    // Coming-soon row, not a dead tap.
                    GvRow(
                        icon = "trophy",
                        title = "Achievements",
                        subtitle = "Badges & milestones",
                        onClick = null,
                        trailing = { ComingSoonBadge() },
                    )
                }

                ProfileMenuGroup("Economy") {
                    // GV Economy's dedicated destination is the wallet
                    // screen (balance + ledger).
                    Row(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .clickable { state.openTransactions() }
                                .padding(vertical = 15.dp, horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        AssetImage(
                            path = "brand/icons/coin.png",
                            contentDescription = null,
                            modifier = Modifier.size(46.dp),
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "GV Wallet",
                                color = GvColors.Text,
                                fontSize = 15.5.sp,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                "GV Economy · ${state.gvBalance ?: 0} GV available",
                                color = GvColors.Muted,
                                fontSize = 12.5.sp,
                            )
                        }
                        Text("›", color = GvColors.Muted, fontSize = 20.sp)
                    }
                    HorizontalDivider(color = GvColors.Line)
                    GvRow(
                        icon = "coin",
                        title = "Transactions",
                        subtitle = "GV Coin ledger",
                        onClick = { state.openTransactions() },
                    )
                }

                ProfileMenuGroup("Account") {
                    GvRow(
                        icon = "chat",
                        title = "Notifications",
                        subtitle =
                            if (state.unreadNotifications > 0) {
                                "${state.unreadNotifications} unread"
                            } else {
                                "All caught up"
                            },
                        onClick = { state.openNotifications() },
                    )
                    HorizontalDivider(color = GvColors.Line)
                    GvRow(
                        icon = "settings",
                        title = "Settings",
                        onClick = { state.openSettings() },
                    )
                }

                ProfileMenuGroup("Developer") {
                    // Dedicated destination exists: website Studio.
                    GvRow(
                        icon = "controller",
                        title = "Developer Studio",
                        subtitle =
                            if (user.developerEnabled) {
                                "Create. Build. Publish. (website)"
                            } else {
                                "Become a developer (website)"
                            },
                        onClick = { state.openDeveloperStudio() },
                    )
                }
            }
            item {
                SectionTitle("Edit profile")
                GvCard {
                    GvTextField(
                        label = "Display name",
                        value = displayName,
                        onValueChange = { displayName = it },
                        placeholder = user.username,
                    )
                    GvTextField(
                        label = "Bio",
                        value = bio,
                        onValueChange = { bio = it },
                        placeholder = "Tell players about yourself",
                    )
                    Spacer(Modifier.height(16.dp))
                    GvButton(
                        "Save profile",
                        onClick = { state.saveProfile(displayName, bio) },
                    )
                }
                Spacer(Modifier.height(16.dp))
                GvOutlineButton("Log out", onClick = { state.logout() })
            }
        }
    }
}
