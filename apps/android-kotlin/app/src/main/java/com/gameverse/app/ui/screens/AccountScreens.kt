package com.gameverse.app.ui.screens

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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gameverse.app.ui.AppState
import com.gameverse.app.ui.components.AssetImage
import com.gameverse.app.ui.components.EmptyState
import com.gameverse.app.ui.components.GvButton
import com.gameverse.app.ui.components.GvCard
import com.gameverse.app.ui.components.GvOutlineButton
import com.gameverse.app.ui.components.GvPlayButton
import com.gameverse.app.ui.components.GvSmallButton
import com.gameverse.app.ui.components.GvTopBar
import com.gameverse.app.ui.components.LoadingRow
import com.gameverse.app.ui.theme.GvColors

/**
 * Notifications inbox, GV wallet / transaction history, and inventory.
 * All data is real backend/device data (see AppState refreshers);
 * empty states say exactly why they are empty.
 */

@Composable
fun NotificationsScreen(state: AppState) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, bottom = 24.dp),
    ) {
        item {
            GvTopBar(title = "Notifications", onBack = { state.closeNotifications() }) {
                if (state.unreadNotifications > 0) {
                    GvSmallButton("Mark all read", onClick = {
                        state.markAllNotificationsRead()
                    })
                }
            }
            if (state.unreadNotifications > 0) {
                Text(
                    "${state.unreadNotifications} unread",
                    color = GvColors.Muted,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(bottom = 6.dp),
                )
            }
        }
        when {
            state.notificationsLoading && state.notifications.isEmpty() ->
                item { LoadingRow() }
            state.notificationsUnavailable -> item {
                GvCard(modifier = Modifier.padding(top = 14.dp), padding = 0.dp) {
                    EmptyState(
                        text = "Notifications are not available yet.",
                        icon = "chat",
                        subText = "The server inbox is still being set up.",
                    )
                }
            }
            state.notifications.isEmpty() -> item {
                GvCard(modifier = Modifier.padding(top = 14.dp), padding = 0.dp) {
                    EmptyState(
                        text = "No notifications yet.",
                        icon = "chat",
                        subText = "Friend requests and game updates will appear here.",
                    )
                }
            }
            else -> {
                items(state.notifications, key = { "notif-${it.id}" }) { notif ->
                    GvCard(
                        modifier = Modifier
                            .padding(top = 14.dp)
                            .clickable {
                                state.markNotificationRead(notif)
                                val gameId = notif.gameId
                                if (gameId != null) {
                                    val game = state.games.firstOrNull { it.id == gameId }
                                    if (game != null) state.openGame(game)
                                }
                            },
                        padding = 16.dp,
                    ) {
                        Row(
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            if (!notif.isRead) {
                                Box(
                                    modifier = Modifier
                                        .padding(top = 6.dp)
                                        .size(10.dp)
                                        .clip(CircleShape)
                                        .background(GvColors.Pink),
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    notif.title.ifEmpty { notif.type },
                                    color = GvColors.Text,
                                    fontWeight = if (notif.isRead) {
                                        FontWeight.Bold
                                    } else {
                                        FontWeight.ExtraBold
                                    },
                                    fontSize = 15.5.sp,
                                )
                                if (notif.body.isNotEmpty()) {
                                    Text(
                                        notif.body,
                                        color = GvColors.Muted,
                                        fontSize = 13.5.sp,
                                        lineHeight = 19.sp,
                                        modifier = Modifier.padding(top = 3.dp),
                                    )
                                }
                                val meta = listOfNotNull(
                                    notif.createdAt,
                                    if (notif.isRead) "Read" else "Unread",
                                ).joinToString(" · ")
                                Text(
                                    meta,
                                    color = GvColors.Muted,
                                    fontSize = 12.sp,
                                    modifier = Modifier.padding(top = 6.dp),
                                )
                            }
                        }
                    }
                }
                if (state.notifications.size < state.notificationsTotal) {
                    item {
                        Spacer(Modifier.height(16.dp))
                        GvOutlineButton(
                            if (state.notificationsLoading) "Loading…" else "Load more",
                            onClick = { state.loadMoreNotifications() },
                        )
                    }
                }
            }
        }
        item {
            Spacer(Modifier.height(16.dp))
            GvOutlineButton("Refresh", onClick = { state.refreshNotifications() })
        }
    }
}

private fun transactionKindLabel(kind: String): String = when (kind) {
    "purchase" -> "GV Coin purchase"
    "conversion_out" -> "Converted to game coins"
    "direct_purchase" -> "Game purchase"
    "refund" -> "Refund"
    "chargeback" -> "Chargeback"
    "admin_adjustment" -> "Admin adjustment"
    "reversal" -> "Reversal"
    else -> kind.replace('_', ' ').replaceFirstChar { it.uppercase() }
}

@Composable
fun TransactionsScreen(state: AppState) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, bottom = 24.dp),
    ) {
        item {
            GvTopBar(title = "GV Wallet", onBack = { state.closeTransactions() })
            // Wallet detail header.
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(24.dp))
                    .background(GvColors.WalletGradient)
                    .border(1.5.dp, GvColors.Line, RoundedCornerShape(24.dp))
                    .padding(20.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    AssetImage(
                        path = "brand/icons/coin.png",
                        contentDescription = null,
                        modifier = Modifier.size(56.dp),
                    )
                    Column {
                        Text(
                            "GV Coin balance",
                            color = Color(0xE6FFFFFF),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            "${state.gvBalance ?: 0} GV",
                            color = Color.White,
                            fontSize = 30.sp,
                            fontWeight = FontWeight.Black,
                        )
                        Text(
                            "Global GameVerse currency. Real-money purchases " +
                                "are not enabled yet.",
                            color = Color(0xCCFFFFFF),
                            fontSize = 12.5.sp,
                            lineHeight = 17.sp,
                        )
                    }
                }
            }
            Text(
                "Transaction history",
                color = GvColors.Text,
                fontSize = 19.sp,
                fontWeight = FontWeight.ExtraBold,
                modifier = Modifier.padding(top = 22.dp, bottom = 2.dp),
            )
        }
        when {
            state.transactionsLoading && !state.transactionsLoaded ->
                item { LoadingRow() }
            state.transactions.isEmpty() -> item {
                GvCard(modifier = Modifier.padding(top = 14.dp), padding = 0.dp) {
                    EmptyState(
                        text = "No GV transactions yet.",
                        icon = "coin",
                        subText = "Purchases, conversions and adjustments " +
                            "will be listed here from your ledger.",
                    )
                }
            }
            else -> items(state.transactions, key = { "tx-${it.id}" }) { tx ->
                GvCard(modifier = Modifier.padding(top = 14.dp), padding = 16.dp) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                transactionKindLabel(tx.kind),
                                color = GvColors.Text,
                                fontWeight = FontWeight.Bold,
                                fontSize = 15.sp,
                            )
                            val meta = listOfNotNull(
                                tx.createdAt,
                                tx.referenceType?.let { ref ->
                                    if (tx.referenceId != null) {
                                        "$ref ${tx.referenceId}"
                                    } else {
                                        ref
                                    }
                                },
                            ).joinToString(" · ")
                            if (meta.isNotEmpty()) {
                                Text(
                                    meta,
                                    color = GvColors.Muted,
                                    fontSize = 12.sp,
                                    modifier = Modifier.padding(top = 3.dp),
                                )
                            }
                            Text(
                                "Balance after: ${tx.balanceAfter} GV",
                                color = GvColors.Muted,
                                fontSize = 12.sp,
                            )
                        }
                        Text(
                            text = if (tx.amount >= 0) "+${tx.amount}" else "${tx.amount}",
                            color = if (tx.amount >= 0) {
                                GvColors.Accent2
                            } else {
                                GvColors.ErrorText
                            },
                            fontSize = 17.sp,
                            fontWeight = FontWeight.ExtraBold,
                        )
                    }
                }
            }
        }
        item {
            Spacer(Modifier.height(16.dp))
            GvOutlineButton("Refresh", onClick = { state.refreshTransactions() })
        }
    }
}

private fun formatBytes(bytes: Long?): String = when {
    bytes == null -> "size unknown"
    bytes >= 1024 * 1024 -> "${"%.1f".format(bytes / (1024.0 * 1024.0))} MB"
    bytes >= 1024 -> "${"%.1f".format(bytes / 1024.0)} KB"
    else -> "$bytes B"
}

@Composable
fun InventoryScreen(state: AppState) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, bottom = 24.dp),
    ) {
        item {
            GvTopBar(title = "Inventory", onBack = { state.closeInventory() })
            Text(
                text = "Your installed games, downloaded packages and cloud " +
                    "saves. Items you earn live inside each game — when a " +
                    "game's save declares items, they are listed under it.",
                color = GvColors.Muted,
                fontSize = 13.5.sp,
                lineHeight = 19.sp,
                modifier = Modifier.padding(bottom = 4.dp),
            )
        }
        when {
            state.inventoryLoading && state.inventory.isEmpty() ->
                item { LoadingRow() }
            state.inventory.isEmpty() -> item {
                GvCard(modifier = Modifier.padding(top = 14.dp), padding = 0.dp) {
                    EmptyState(
                        text = "Nothing here yet.",
                        icon = "bag",
                        subText = "Play a game to download it — its package " +
                            "and cloud save will appear here.",
                    )
                }
            }
            else -> items(state.inventory, key = { "inv-${it.gameId}" }) { entry ->
                GvCard(modifier = Modifier.padding(top = 14.dp), padding = 16.dp) {
                    Text(
                        entry.title,
                        color = GvColors.Text,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 16.sp,
                    )
                    Text(
                        text = buildString {
                            append("Installed v${entry.installedVersion}")
                            if (entry.updateAvailable) append(" · update available")
                            append("\nPackage: ${formatBytes(entry.packageSize)} · ")
                            append(
                                if (entry.downloadedOnDevice) {
                                    "downloaded on this device" +
                                        (entry.localVersion?.let { " (v$it)" } ?: "")
                                } else {
                                    "not downloaded on this device"
                                },
                            )
                            append("\nCloud save: ")
                            append(
                                when {
                                    entry.saveError != null ->
                                        "could not load (${entry.saveError})"
                                    entry.saveVersion != null ->
                                        "v${entry.saveVersion}" +
                                            (entry.saveUpdatedAt?.let { " · $it" } ?: "")
                                    else -> "none yet"
                                },
                            )
                        },
                        color = GvColors.Muted,
                        fontSize = 13.sp,
                        lineHeight = 19.sp,
                        modifier = Modifier.padding(top = 5.dp),
                    )
                    if (entry.saveItemLines.isNotEmpty()) {
                        Text(
                            "Items in save",
                            color = GvColors.Text,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp,
                            modifier = Modifier.padding(top = 12.dp, bottom = 4.dp),
                        )
                        entry.saveItemLines.forEach { line ->
                            Text(
                                "• $line",
                                color = GvColors.Muted,
                                fontSize = 13.5.sp,
                                modifier = Modifier.padding(vertical = 2.dp),
                            )
                        }
                    } else if (entry.saveVersion != null && entry.saveError == null) {
                        Text(
                            "This game's save declares no item list.",
                            color = GvColors.Muted,
                            fontSize = 12.5.sp,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    }
                    val game = state.games.firstOrNull { it.id == entry.gameId }
                    if (game != null) {
                        Spacer(Modifier.height(12.dp))
                        GvPlayButton(
                            if (entry.updateAvailable) "Update & play" else "Play",
                            onClick = { state.playGame(game) },
                        )
                    }
                }
            }
        }
        item {
            Spacer(Modifier.height(16.dp))
            GvOutlineButton("Refresh", onClick = { state.refreshInventory() })
        }
    }
}
