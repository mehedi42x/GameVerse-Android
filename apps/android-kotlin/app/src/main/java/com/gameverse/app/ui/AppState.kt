package com.gameverse.app.ui

import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.gameverse.app.data.auth.TokenStore
import com.gameverse.app.data.download.DownloadProgress
import com.gameverse.app.data.download.DownloadResult
import com.gameverse.app.data.download.GameDownloadManager
import com.gameverse.app.data.model.ApiResult
import com.gameverse.app.data.model.FriendsState
import com.gameverse.app.data.model.Game
import com.gameverse.app.data.favorites.FavoritesStore
import com.gameverse.app.data.model.GvNotification
import com.gameverse.app.data.model.GvTransaction
import com.gameverse.app.data.model.InstalledGame
import com.gameverse.app.data.model.InventoryEntry
import com.gameverse.app.data.model.User
import com.gameverse.app.data.model.UserSearchResult
import com.gameverse.app.data.remote.GameVerseApi
import com.gameverse.app.data.settings.AppSettings
import com.gameverse.app.data.settings.SettingsStore
import com.gameverse.app.nativebridge.NativeRuntime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Inbox filter; type-level filtering is [ShellRepository.notificationTypeFilter]. */
enum class NotificationFilter(val label: String) {
    ALL("All"),
    UNREAD("Unread"),
    READ("Read"),
}

enum class Destination(val label: String) {
    HOME("Home"),
    DISCOVER("Discover"),
    GAMES("Games"),
    FRIENDS("Friends"),
    PROFILE("Profile"),
}

/**
 * Single state holder for the shell (kept dependency-light instead of a
 * ViewModel + navigation library for this increment). MainActivity owns its
 * lifecycle: [start] on create, [close] on destroy. Rotation is handled via
 * manifest configChanges, matching the portrait shell.
 */
class ShellRepository(
    private val api: GameVerseApi,
    private val tokenStore: TokenStore,
    private val downloads: GameDownloadManager,
    private val settingsStore: SettingsStore,
    private val favoritesStore: FavoritesStore,
    private val networkMonitor: com.gameverse.app.data.remote.NetworkMonitor? = null,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    var destination by mutableStateOf(Destination.HOME)
        private set
    var user by mutableStateOf<User?>(null)
        private set
    var games by mutableStateOf<List<Game>>(emptyList())
        private set
    var installedGames by mutableStateOf<List<InstalledGame>>(emptyList())
        private set
    var friends by mutableStateOf<FriendsState?>(null)
        private set
    var searchResults by mutableStateOf<List<UserSearchResult>>(emptyList())
        private set
    var gvBalance by mutableStateOf<Long?>(null)
        private set
    var notifications by mutableStateOf<List<GvNotification>>(emptyList())
        private set
    var notificationsTotal by mutableStateOf(0)
        private set
    var unreadNotifications by mutableStateOf(0)
        private set
    var notificationsUnavailable by mutableStateOf(false)
        private set
    var notificationsLoading by mutableStateOf(false)
        private set
    var transactions by mutableStateOf<List<GvTransaction>>(emptyList())
        private set
    var transactionsLoading by mutableStateOf(false)
        private set
    var transactionsLoaded by mutableStateOf(false)
        private set
    var inventory by mutableStateOf<List<InventoryEntry>>(emptyList())
        private set
    var inventoryLoading by mutableStateOf(false)
        private set

    /** Local-only favorite game ids (no backend endpoint exists). */
    var favoriteIds by mutableStateOf<Set<String>>(favoritesStore.load())
        private set
    var settings by mutableStateOf(settingsStore.load())
        private set

    var selectedGame by mutableStateOf<Game?>(null)
        private set
    var showAuth by mutableStateOf(false)
        private set
    var showSettings by mutableStateOf(false)
        private set
    var showNotifications by mutableStateOf(false)
        private set
    var showTransactions by mutableStateOf(false)
        private set
    var showInventory by mutableStateOf(false)
        private set

    /** GV Economy destination; reuses the wallet/transactions screen. */
    var showEconomy by mutableStateOf(false)
        private set

    /** Developer Studio destination (in-app screen; Studio itself is web). */
    var showDeveloperStudio by mutableStateOf(false)
        private set

    /**
     * False only while a stored token is being verified at startup.
     * The shell shows splash until this flips, then routes immediately
     * to Home (signed in) or Welcome (signed out) — no timed delay.
     */
    var sessionChecked by mutableStateOf(false)
        private set

    /** Recent search queries, most recent first, device-local only. */
    var recentSearches by mutableStateOf<List<String>>(settingsStore.loadRecentSearches())
        private set
    var notificationFilter by mutableStateOf(NotificationFilter.ALL)
        private set

    /** Exact notification `type` to show, or null for every type. */
    var notificationTypeFilter by mutableStateOf<String?>(null)
        private set

    /** Reference-counted so overlapping loads don't clear each other. */
    private var loadingCount by mutableStateOf(0)
    val loading: Boolean get() = loadingCount > 0
    var message by mutableStateOf<String?>(null)
        private set
    var downloadProgress by mutableStateOf<DownloadProgress?>(null)
        private set

    // Locally deleted (hidden) notifications: id -> was-unread when
    // deleted. No backend delete endpoint exists, so this device-local
    // hide-list (persisted via SettingsStore) is the honest delete.
    private var hiddenNotifications: Map<String, Boolean> =
        settingsStore.loadHiddenNotifications().mapNotNull { entry ->
            val sep = entry.lastIndexOf('|')
            if (sep <= 0) {
                null
            } else {
                entry.substring(0, sep) to (entry.substring(sep + 1) == "1")
            }
        }.toMap()

    /** Set by cancelDownload before the transfer itself has started. */
    private var downloadCancelRequested = false

    private var searchJob: Job? = null
    private var lastProgressUiMs = 0L

    private var token: String? = null
    val isSignedIn: Boolean get() = token != null && user != null

    /**
     * Set by MainActivity: opens the landscape native host
     * (GameActivity) after a launch request is accepted natively.
     * (packagePath, entryScene, character, title, gameId)
     */
    var onLaunchGame: ((String, String, String, String, String) -> Unit)? = null

    /** Set by MainActivity: Android share sheet for a game. */
    var onShareGame: ((Game) -> Unit)? = null

    /** Set by MainActivity: browser intent to Developer Studio (website). */
    var onOpenStudio: (() -> Unit)? = null

    fun start(deepLinkGameId: String? = null) {
        token = tokenStore.load()
        refreshGames()
        if (token != null) {
            // Splash stays until verification finishes (refreshAccount
            // flips sessionChecked), then the shell routes at once.
            // A repeat start() (deep link) must not re-splash a
            // session that was already verified.
            if (user == null) sessionChecked = false
            refreshAccount()
        } else {
            sessionChecked = true
        }
        if (deepLinkGameId != null) openGameById(deepLinkGameId)
    }

    fun close() {
        scope.cancel()
    }

    fun navigate(to: Destination) {
        destination = to
        selectedGame = null
        showSettings = false
        closeOverlays()
        when (to) {
            Destination.HOME, Destination.DISCOVER -> refreshGames()
            Destination.GAMES -> if (isSignedIn) refreshInstalled()
            Destination.FRIENDS -> if (isSignedIn) refreshFriends()
            Destination.PROFILE -> if (isSignedIn) refreshAccount()
        }
    }

    fun openAuth() {
        showAuth = true
    }

    fun closeAuth() {
        showAuth = false
    }

    fun openSettings() {
        showSettings = true
        selectedGame = null
        closeOverlays()
    }

    fun closeSettings() {
        showSettings = false
    }

    private fun closeOverlays() {
        showNotifications = false
        showTransactions = false
        showInventory = false
        showEconomy = false
        showDeveloperStudio = false
    }

    fun openNotifications() {
        if (!isSignedIn) {
            openAuth()
            return
        }
        showNotifications = true
        showTransactions = false
        showInventory = false
        showEconomy = false
        showDeveloperStudio = false
        showSettings = false
        selectedGame = null
        refreshNotifications()
    }

    fun closeNotifications() {
        showNotifications = false
    }

    /** Wallet detail + GV transaction history (economy ledger). */
    fun openTransactions() {
        if (!isSignedIn) {
            openAuth()
            return
        }
        showTransactions = true
        showNotifications = false
        showInventory = false
        showEconomy = false
        showDeveloperStudio = false
        showSettings = false
        selectedGame = null
        refreshTransactions()
    }

    fun closeTransactions() {
        showTransactions = false
        showEconomy = false
    }

    /**
     * GV Economy destination from Profile. The dedicated screen is the
     * wallet/transactions screen (balance + ledger); this flag marks
     * that Economy — not plain history — opened it.
     */
    fun openEconomy() {
        if (!isSignedIn) {
            openAuth()
            return
        }
        openTransactions()
        showEconomy = true
    }

    fun closeEconomy() {
        showEconomy = false
        showTransactions = false
    }

    fun openInventory() {
        if (!isSignedIn) {
            openAuth()
            return
        }
        showInventory = true
        showNotifications = false
        showTransactions = false
        showEconomy = false
        showDeveloperStudio = false
        showSettings = false
        selectedGame = null
        refreshInventory()
    }

    fun closeInventory() {
        showInventory = false
    }

    fun shareGame(game: Game) {
        val sharer = onShareGame
        if (sharer == null) {
            message = "Share link: gameverse://game/${game.id}"
        } else {
            sharer(game)
        }
    }

    /**
     * Developer Studio destination from Profile: an in-app screen
     * (rendered by the shell) explaining Studio lives on the website,
     * with [openDeveloperStudioWebsite] as the explicit browser step.
     * Guests may view it; publishing still needs a developer account.
     */
    fun openDeveloperStudio() {
        showDeveloperStudio = true
        showNotifications = false
        showTransactions = false
        showInventory = false
        showEconomy = false
        showSettings = false
        selectedGame = null
    }

    fun closeDeveloperStudio() {
        showDeveloperStudio = false
    }

    fun openDeveloperStudioWebsite() {
        val opener = onOpenStudio
        if (opener == null) {
            message = "Developer Studio opens on the GameVerse website."
        } else {
            opener()
        }
    }

    fun isFavorite(gameId: String): Boolean = gameId in favoriteIds

    /** Toggle + persist locally; returns the new favorite state. */
    fun toggleFavorite(game: Game): Boolean {
        val nowFavorite = game.id !in favoriteIds
        favoriteIds = if (nowFavorite) favoriteIds + game.id else favoriteIds - game.id
        scope.launch(Dispatchers.IO) { favoritesStore.save(favoriteIds) }
        message =
            if (nowFavorite) {
                "Added ${game.title} to favorites"
            } else {
                "Removed ${game.title} from favorites"
            }
        return nowFavorite
    }

    /** Explicit favorite set (toggleFavorite remains the tap action). */
    fun setFavorite(
        game: Game,
        favorite: Boolean
    ) {
        if (isFavorite(game.id) == favorite) return
        toggleFavorite(game)
    }

    /** Favorite games among the loaded catalog, catalog order. */
    val favoriteGames: List<Game>
        get() = games.filter { it.id in favoriteIds }

    fun addRecentSearch(query: String) {
        val cleaned = query.trim()
        if (cleaned.isEmpty()) return
        recentSearches =
            (
                listOf(cleaned) +
                    recentSearches.filterNot { it.equals(cleaned, ignoreCase = true) }
            )
                .take(MAX_RECENT_SEARCHES)
        val snapshot = recentSearches
        scope.launch(Dispatchers.IO) { settingsStore.saveRecentSearches(snapshot) }
    }

    fun removeRecentSearch(query: String) {
        recentSearches =
            recentSearches.filterNot {
                it.equals(query.trim(), ignoreCase = true)
            }
        val snapshot = recentSearches
        scope.launch(Dispatchers.IO) { settingsStore.saveRecentSearches(snapshot) }
    }

    fun clearRecentSearches() {
        recentSearches = emptyList()
        val snapshot = recentSearches
        scope.launch(Dispatchers.IO) { settingsStore.saveRecentSearches(snapshot) }
    }

    fun openGame(game: Game) {
        selectedGame = game
        showSettings = false
        closeOverlays()
    }

    fun closeGame() {
        selectedGame = null
    }

    private fun openGameById(gameId: String) {
        scope.launch {
            when (val result = io { api.game(gameId) }) {
                is ApiResult.Ok -> openGame(result.value)
                is ApiResult.Err -> message = result.message
            }
        }
    }

    fun refreshGames() {
        scope.launch {
            beginLoading()
            when (val result = io { api.games() }) {
                is ApiResult.Ok -> games = result.value
                is ApiResult.Err -> message = result.message
            }
            endLoading()
        }
    }

    private fun refreshAccount() {
        val current =
            token ?: run {
                sessionChecked = true
                return
            }
        scope.launch {
            // Bounded wait: splash must never hang on a dead network.
            // A timeout keeps the stored token (not a 401) but routes
            // to Welcome so the player can sign in again.
            val meResult = withTimeoutOrNull(15_000) { io { api.me(current) } }
            if (meResult == null) {
                sessionChecked = true
                message = "Session check timed out — sign in again"
                return@launch
            }
            when (val result = meResult) {
                null -> Unit // handled above; satisfies exhaustiveness
                is ApiResult.Ok -> {
                    user = result.value
                    sessionChecked = true
                    refreshInstalled()
                    refreshFriends()
                    when (val wallet = io { api.gvWalletBalance(current) }) {
                        is ApiResult.Ok -> gvBalance = wallet.value
                        is ApiResult.Err -> gvBalance = null
                    }
                    when (val unread = io { api.unreadNotificationCount(current) }) {
                        is ApiResult.Ok -> unreadNotifications = unread.value
                        is ApiResult.Err -> Unit // keep last known count
                    }
                }
                is ApiResult.Err -> {
                    // Stored token no longer valid: fail closed to signed-out.
                    if (result.httpStatus == 401) signOutLocally()
                    sessionChecked = true
                    message = result.message
                }
            }
        }
    }

    fun refreshInstalled() {
        val current = token ?: return
        scope.launch {
            when (val result = io { api.installedGames(current) }) {
                is ApiResult.Ok -> installedGames = result.value
                is ApiResult.Err -> message = result.message
            }
        }
    }

    fun refreshFriends() {
        val current = token ?: return
        scope.launch {
            when (val result = io { api.friends(current) }) {
                is ApiResult.Ok -> friends = result.value
                is ApiResult.Err -> message = result.message
            }
        }
    }

    fun refreshNotifications() {
        val current = token ?: return
        scope.launch {
            notificationsLoading = true
            when (val result = io { api.notifications(current, 50, 0) }) {
                is ApiResult.Ok -> {
                    notifications =
                        result.value.notifications
                            .filterNot { it.id in hiddenNotifications }
                    notificationsTotal = result.value.total
                    unreadNotifications = adjustedUnread(result.value.unreadCount)
                    notificationsUnavailable = result.value.unavailable
                }
                is ApiResult.Err -> message = result.message
            }
            notificationsLoading = false
        }
    }

    fun loadMoreNotifications() {
        val current = token ?: return
        if (notificationsLoading || notifications.size >= notificationsTotal) return
        scope.launch {
            notificationsLoading = true
            when (
                val result =
                    io {
                        api.notifications(current, 50, notifications.size)
                    }
            ) {
                is ApiResult.Ok -> {
                    val known = notifications.map { it.id }.toSet()
                    notifications = notifications +
                        result.value.notifications.filter {
                            it.id !in known && it.id !in hiddenNotifications
                        }
                    notificationsTotal = result.value.total
                    unreadNotifications = adjustedUnread(result.value.unreadCount)
                }
                is ApiResult.Err -> message = result.message
            }
            notificationsLoading = false
        }
    }

    fun markNotificationRead(notification: GvNotification) {
        if (notification.isRead) return
        val current = token ?: return
        scope.launch {
            when (val result = io { api.markNotificationRead(current, notification.id) }) {
                is ApiResult.Ok -> {
                    notifications =
                        notifications.map {
                            if (it.id == notification.id) it.copy(isRead = true) else it
                        }
                    unreadNotifications = adjustedUnread(result.value)
                }
                is ApiResult.Err -> message = result.message
            }
        }
    }

    fun markAllNotificationsRead() {
        val current = token ?: return
        scope.launch {
            when (val result = io { api.markAllNotificationsRead(current) }) {
                is ApiResult.Ok -> {
                    notifications = notifications.map { it.copy(isRead = true) }
                    // Hidden ones are read on the server too now.
                    hiddenNotifications =
                        hiddenNotifications.mapValues { false }
                    persistHiddenNotifications()
                    unreadNotifications = adjustedUnread(result.value)
                }
                is ApiResult.Err -> message = result.message
            }
        }
    }

    /** Notifications after the active read/type filters are applied. */
    val filteredNotifications: List<GvNotification>
        get() =
            notifications.filter { notif ->
                val readMatches =
                    when (notificationFilter) {
                        NotificationFilter.ALL -> true
                        NotificationFilter.UNREAD -> !notif.isRead
                        NotificationFilter.READ -> notif.isRead
                    }
                val typeMatches =
                    notificationTypeFilter
                        ?.let { it == notif.type } ?: true
                readMatches && typeMatches
            }

    /** Distinct notification types present, for filter chips. */
    val notificationTypes: List<String>
        get() = notifications.map { it.type }.filter { it.isNotBlank() }.distinct()

    fun updateNotificationFilter(filter: NotificationFilter) {
        notificationFilter = filter
    }

    fun updateNotificationTypeFilter(type: String?) {
        notificationTypeFilter = type?.takeIf { it.isNotBlank() }
    }

    /**
     * Delete = hide on this device (persisted). The backend has no
     * delete endpoint, so the server copy is untouched and the item
     * can reappear on another device; it never reappears here unless
     * restored. Returns true when something was removed.
     */
    fun deleteNotification(notification: GvNotification): Boolean {
        if (notification.id in hiddenNotifications) return false
        hiddenNotifications =
            hiddenNotifications + (notification.id to !notification.isRead)
        persistHiddenNotifications()
        notifications = notifications.filterNot { it.id == notification.id }
        if (!notification.isRead) {
            unreadNotifications = (unreadNotifications - 1).coerceAtLeast(0)
        }
        return true
    }

    fun deleteNotificationById(notificationId: String): Boolean =
        notifications.firstOrNull { it.id == notificationId }
            ?.let { deleteNotification(it) } ?: false

    /** Hide every currently loaded notification on this device. */
    fun deleteAllLoadedNotifications() {
        if (notifications.isEmpty()) return
        hiddenNotifications = hiddenNotifications +
            notifications.associate { it.id to !it.isRead }
        persistHiddenNotifications()
        notifications = emptyList()
        unreadNotifications = 0
    }

    /** Undo a local delete; the item returns on the next refresh. */
    fun restoreNotification(notificationId: String) {
        if (notificationId !in hiddenNotifications) return
        hiddenNotifications = hiddenNotifications - notificationId
        persistHiddenNotifications()
        refreshNotifications()
    }

    private fun adjustedUnread(serverUnread: Int): Int =
        (serverUnread - hiddenNotifications.values.count { it })
            .coerceAtLeast(0)

    private fun persistHiddenNotifications() {
        val snapshot =
            hiddenNotifications.map { (id, wasUnread) ->
                "$id|${if (wasUnread) 1 else 0}"
            }.toSet()
        scope.launch(Dispatchers.IO) { settingsStore.saveHiddenNotifications(snapshot) }
    }

    fun refreshTransactions() {
        val current = token ?: return
        scope.launch {
            transactionsLoading = true
            when (val wallet = io { api.gvWalletBalance(current) }) {
                is ApiResult.Ok -> gvBalance = wallet.value
                is ApiResult.Err -> Unit
            }
            when (val result = io { api.gvTransactions(current) }) {
                is ApiResult.Ok -> {
                    transactions = result.value
                    transactionsLoaded = true
                }
                is ApiResult.Err -> message = result.message
            }
            transactionsLoading = false
        }
    }

    /**
     * Inventory from real data only: installed-game records, the package
     * actually downloaded on this device, and each game's cloud save.
     * Item lines come solely from item-like keys in the game's own save.
     */
    fun refreshInventory() {
        val current = token ?: return
        scope.launch {
            inventoryLoading = true
            val installed =
                when (val result = io { api.installedGames(current) }) {
                    is ApiResult.Ok -> result.value.also { installedGames = it }
                    is ApiResult.Err -> {
                        message = result.message
                        installedGames
                    }
                }
            inventory =
                coroutineScope {
                    installed.map { entry ->
                        async(Dispatchers.IO) {
                            val localFile = downloads.localPackageFile(entry.gameId)
                            when (val save = api.cloudSave(current, entry.gameId)) {
                                is ApiResult.Ok ->
                                    InventoryEntry(
                                        gameId = entry.gameId, title = entry.title,
                                        installedVersion = entry.version,
                                        updateAvailable = entry.updateAvailable,
                                        packageSize = entry.packageSize,
                                        downloadedOnDevice = localFile != null,
                                        localVersion = downloads.localVersion(entry.gameId),
                                        saveVersion = save.value.version.takeIf { it > 0 },
                                        saveUpdatedAt = save.value.updatedAt,
                                        saveItemLines = saveItemLines(save.value.save),
                                        saveError = null,
                                    )
                                is ApiResult.Err ->
                                    InventoryEntry(
                                        gameId = entry.gameId, title = entry.title,
                                        installedVersion = entry.version,
                                        updateAvailable = entry.updateAvailable,
                                        packageSize = entry.packageSize,
                                        downloadedOnDevice = localFile != null,
                                        localVersion = downloads.localVersion(entry.gameId),
                                        saveVersion = null, saveUpdatedAt = null,
                                        saveItemLines = emptyList(), saveError = save.message,
                                    )
                            }
                        }
                    }.awaitAll()
                }
            inventoryLoading = false
        }
    }

    fun login(
        email: String,
        password: String,
        mfaCode: String? = null
    ) {
        scope.launch {
            beginLoading()
            when (val result = io { api.login(email.trim(), password, mfaCode) }) {
                is ApiResult.Ok -> {
                    if (result.value.mfaRequired && result.value.token.isEmpty()) {
                        // Future MFA-enforcing backend: stay on the auth
                        // screen and ask for the authenticator code.
                        message = "Enter your authenticator code to finish signing in"
                    } else {
                        onSignedIn(result.value.token, result.value.user)
                    }
                }
                is ApiResult.Err ->
                    message =
                        if (result.code == "mfa_required") {
                            "Enter your authenticator code to finish signing in"
                        } else {
                            result.message
                        }
            }
            endLoading()
        }
    }

    fun register(
        email: String,
        username: String,
        password: String
    ) {
        scope.launch {
            beginLoading()
            when (val result = io { api.register(email.trim(), username.trim(), password) }) {
                is ApiResult.Ok -> onSignedIn(result.value.token, result.value.user)
                is ApiResult.Err -> message = result.message
            }
            endLoading()
        }
    }

    private fun onSignedIn(
        newToken: String,
        newUser: User?
    ) {
        if (newToken.isEmpty()) {
            message = "Sign-in failed: server returned no token"
            return
        }
        token = newToken
        scope.launch(Dispatchers.IO) { tokenStore.save(newToken) }
        user = newUser
        sessionChecked = true
        showAuth = false
        message = "Welcome${newUser?.let { ", ${it.username}" } ?: ""}"
        refreshAccount()
    }

    fun logout() {
        val current = token
        scope.launch {
            if (current != null) io { api.logout(current) }
            signOutLocally()
            message = "Signed out"
        }
    }

    private fun signOutLocally() {
        sessionChecked = true
        token = null
        user = null
        gvBalance = null
        friends = null
        installedGames = emptyList()
        searchResults = emptyList()
        notifications = emptyList()
        notificationsTotal = 0
        unreadNotifications = 0
        transactions = emptyList()
        transactionsLoaded = false
        inventory = emptyList()
        selectedGame = null
        notificationsUnavailable = false
        downloadProgress?.gameId?.let { downloads.cancel(it) }
        downloadProgress = null
        showSettings = false
        searchJob?.cancel()
        closeOverlays()
        scope.launch(Dispatchers.IO) { tokenStore.clear() }
    }

    fun setCharacter(characterType: String) {
        val current = token ?: return
        scope.launch {
            when (val result = io { api.setCharacter(current, characterType) }) {
                is ApiResult.Ok -> user = user?.copy(characterType = characterType)
                is ApiResult.Err -> message = result.message
            }
        }
    }

    fun saveProfile(
        displayName: String,
        bio: String
    ) {
        val current = token ?: return
        scope.launch {
            when (val result = io { api.updateProfile(current, displayName, bio, null) }) {
                is ApiResult.Ok -> {
                    user = result.value
                    message = "Profile saved"
                }
                is ApiResult.Err -> message = result.message
            }
        }
    }

    fun rateGame(
        game: Game,
        stars: Int
    ) {
        val current =
            token ?: run {
                openAuth()
                return
            }
        scope.launch {
            when (val result = io { api.rateGame(current, game.id, stars) }) {
                is ApiResult.Ok -> {
                    message = "Rated $stars star${if (stars == 1) "" else "s"}"
                    refreshGames()
                }
                is ApiResult.Err -> message = result.message
            }
        }
    }

    fun searchUsers(query: String) {
        val current = token ?: return
        val cleaned = query.trim()
        searchJob?.cancel()
        if (cleaned.length < 2) {
            searchResults = emptyList()
            return
        }
        addRecentSearch(cleaned)
        searchJob =
            scope.launch {
                delay(300) // debounce typing; cancelled by newer query
                when (val result = io { api.searchUsers(current, cleaned) }) {
                    is ApiResult.Ok -> searchResults = result.value
                    is ApiResult.Err -> message = result.message
                }
            }
    }

    fun sendFriendRequest(userId: String) {
        val current = token ?: return
        scope.launch {
            when (val result = io { api.sendFriendRequest(current, userId) }) {
                is ApiResult.Ok -> {
                    message = "Friend request sent"
                    refreshFriends()
                }
                is ApiResult.Err -> message = result.message
            }
        }
    }

    fun respondFriendRequest(
        userId: String,
        accept: Boolean
    ) {
        val current = token ?: return
        scope.launch {
            when (val result = io { api.respondFriendRequest(current, userId, accept) }) {
                is ApiResult.Ok -> refreshFriends()
                is ApiResult.Err -> message = result.message
            }
        }
    }

    fun removeFriend(userId: String) {
        val current = token ?: return
        scope.launch {
            when (val result = io { api.removeFriend(current, userId) }) {
                is ApiResult.Ok -> refreshFriends()
                is ApiResult.Err -> message = result.message
            }
        }
    }

    fun updateSettings(newSettings: AppSettings) {
        val normalized = newSettings.normalized()
        settings = normalized
        scope.launch(Dispatchers.IO) { settingsStore.save(normalized) }
    }

    /** Convenience for one-field changes: updateSettings { it.copy(…) }. */
    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        updateSettings(transform(settings))
    }

    /**
     * Play flow, mirroring the Capacitor app: check for an update on
     * (re-)entry, download the published package with progress, verify its
     * hash, record the install, then hand off to the native host
     * (GameActivity), which loads the scene + runtime kernel
     * natively and presents the textured Vulkan scene.
     */
    // detekt: Launch orchestration: session/manifest/download/launch paths.
    @Suppress("CyclomaticComplexMethod")
    fun playGame(game: Game) {
        Log.i("GameVerse", "playGame tapped game=" + game.id + " signedIn=" + isSignedIn)
        val current =
            token ?: run {
                Log.w("GameVerse", "playGame: no token, opening auth")
                message = "Log in to play"
                openAuth()
                return
            }
        if (downloadProgress != null) {
            Log.w("GameVerse", "playGame: download already in progress")
            return
        }
        downloadCancelRequested = false
        downloadProgress = DownloadProgress(game.id, 0, 0)
        message = "Resource loading…"
        scope.launch {
            try {
                val localVersion = downloads.localVersion(game.id)
                Log.i("GameVerse", "playGame stage=download-session")
                val manifestResult =
                    withTimeoutOrNull(20_000) {
                        io { api.createDownloadSession(current, game.id) }
                    } ?: ApiResult.Err("Download session timed out")
                val manifest =
                    when (manifestResult) {
                        is ApiResult.Ok -> manifestResult.value
                        is ApiResult.Err -> {
                            downloadProgress = null
                            message = manifestResult.message
                            return@launch
                        }
                    }
                // The download-session manifest carries no signature; the
                // package manifest endpoint adds it (when signing is configured).
                // Merge it in for the same version so it is format-checked and
                // persisted with the package. Failure here is not fatal: the
                // SHA-256 content-hash check still gates installation.
                Log.i("GameVerse", "playGame stage=package-manifest version=" + manifest.packageVersion + " size=" + manifest.packageSize)
                val manifestFetch =
                    withTimeoutOrNull(20_000) {
                        io { api.packageManifest(game.id) }
                    } ?: ApiResult.Err("Package manifest timed out")
                val signedManifest =
                    when (val m = manifestFetch) {
                        is ApiResult.Ok ->
                            if (m.value.packageVersion == manifest.packageVersion) {
                                manifest.copy(
                                    signature = m.value.signature,
                                    signatureEd25519 = m.value.signatureEd25519,
                                    signaturePublicKeyHex = m.value.signaturePublicKeyHex,
                                    contentHash = manifest.contentHash ?: m.value.contentHash,
                                )
                            } else {
                                manifest
                            }
                        is ApiResult.Err -> manifest
                    }
                val localFile = downloads.localPackageFile(game.id)
                if (localFile != null && localVersion == signedManifest.packageVersion) {
                    // Re-verify the cached package before every launch; a
                    // tampered/truncated file is discarded and re-downloaded.
                    val verified =
                        io {
                            downloads.verifyLocalPackage(game.id, signedManifest.contentHash)
                        }
                    if (verified) {
                        downloadProgress = null
                        launchNative(game, localFile.absolutePath, signedManifest.entryScene)
                        return@launch
                    }
                    downloads.deleteLocalPackage(game.id)
                    message = "Cached package failed verification — downloading again"
                }
                if (downloadCancelRequested) {
                    // Cancel tapped during session/manifest stage, before
                    // the transfer (and its cancel flag) existed.
                    downloadProgress = null
                    message = "Download cancelled"
                    return@launch
                }
                // Wi-Fi-only preference: defer metered downloads (cached
                // package above already launched without network).
                val net = networkMonitor?.current()
                if (settings.wifiOnlyDownloads && net != null && net.isMetered) {
                    downloadProgress = null
                    message = "Download over Wi-Fi only is on — connect to Wi-Fi to download"
                    return@launch
                }
                downloadProgress = DownloadProgress(game.id, 0, signedManifest.packageSize)
                Log.i("GameVerse", "playGame stage=download url=" + signedManifest.downloadUrl)
                // Delta update when backend advertises one and a base
                // package exists; any failure falls back to full download.
                val deltaManifest =
                    signedManifest.deltaJson?.let {
                        runCatching {
                            com.gameverse.app.data.download.DeltaManifest.fromJson(
                                game.id,
                                org.json.JSONObject(it),
                            )
                        }.getOrNull()
                    }
                val baseFile = downloads.localPackageFile(game.id)
                if (deltaManifest != null && baseFile != null &&
                    localVersion == deltaManifest.baseVersion
                ) {
                    val deltaResult =
                        withTimeoutOrNull(120_000) {
                            io {
                                com.gameverse.app.data.download.DeltaPatcher().update(
                                    manifest = deltaManifest,
                                    baseFile = baseFile,
                                    targetFile = baseFile,
                                    token = current,
                                    fallback = null,
                                    onProgress = { progress ->
                                        scope.launch { downloadProgress = progress }
                                    },
                                    isCancelled = { downloadCancelRequested },
                                )
                            }
                        }
                    if (deltaResult is com.gameverse.app.data.download.DeltaResult.Success) {
                        downloadProgress = null
                        withTimeoutOrNull(10_000) {
                            io {
                                api.recordInstall(
                                    current,
                                    game.id,
                                    signedManifest.packageVersion,
                                    baseFile.length(),
                                )
                            }
                        }
                        refreshInstalled()
                        launchNative(game, baseFile.absolutePath, signedManifest.entryScene)
                        return@launch
                    }
                    if (downloadCancelRequested) {
                        downloadProgress = null
                        message = "Download cancelled"
                        return@launch
                    }
                    Log.i("GameVerse", "delta update unavailable, full download")
                }
                val result =
                    withTimeoutOrNull(120_000) {
                        io {
                            downloads.download(signedManifest, current) { progress ->
                                val now = System.currentTimeMillis()
                                val done =
                                    progress.totalBytes > 0 &&
                                        progress.bytesDownloaded >= progress.totalBytes
                                if (done || now - lastProgressUiMs >= 200) {
                                    lastProgressUiMs = now
                                    scope.launch { downloadProgress = progress }
                                }
                            }
                        }
                    } ?: run {
                        downloads.cancel(game.id)
                        DownloadResult.Failure("Download timed out — try again")
                    }
                downloadProgress = null
                when (result) {
                    is DownloadResult.Success -> {
                        withTimeoutOrNull(10_000) { io { api.recordInstall(current, game.id, result.version, result.sizeBytes) } }
                        refreshInstalled()
                        Log.i("GameVerse", "playGame stage=launch")
                        launchNative(game, result.file.absolutePath, signedManifest.entryScene)
                    }
                    is DownloadResult.Failure -> message = result.message
                    DownloadResult.Cancelled -> message = "Download cancelled"
                }
            } catch (e: CancellationException) {
                downloadProgress = null
                throw e
            } catch (e: Exception) {
                Log.e("GameVerse", "playGame failed", e)
                downloadProgress = null
                message = "Play failed: " + (e.message ?: e.javaClass.simpleName)
            }
        }
    }

    /**
     * Cancel the active download. This is the only transfer control
     * the download manager supports — there is no pause/resume API,
     * so the UI must not offer a working Pause. The partial .part
     * file is kept and the next Play resumes it via HTTP Range.
     */
    fun cancelDownload(gameId: String) {
        if (downloadProgress?.gameId == gameId) {
            downloadCancelRequested = true
        }
        downloads.cancel(gameId)
    }

    /** Pause/resume is not supported by the download manager. */
    val downloadPauseSupported: Boolean get() = false

    fun deleteInstalled(gameId: String) {
        val current = token ?: return
        scope.launch {
            io { downloads.deleteLocalPackage(gameId) }
            io { api.deleteInstalledRecord(current, gameId) }
            refreshInstalled()
        }
    }

    fun localVersion(gameId: String): String? = downloads.localVersion(gameId)

    private suspend fun launchNative(
        game: Game,
        packagePath: String,
        entryScene: String
    ) {
        val character = user?.characterType ?: "boy"
        // Package read/parse + resident mesh build on a worker
        // thread: the UI (Resource loading bar) stays responsive
        // instead of freezing for the whole native load.
        val launched = io { NativeRuntime.launchGame(packagePath, entryScene, character) }
        val opener = onLaunchGame
        message =
            when {
                launched && opener != null -> {
                    opener(packagePath, entryScene, character, game.title, game.id)
                    "Opening native host for ${game.title} — scene + " +
                        "runtime kernel loaded natively."
                }
                launched ->
                    "${game.title} verified, but no host opener is wired."
                else ->
                    "${game.title} downloaded and verified. Native host " +
                        "rejected the launch (${NativeRuntime.version()})."
            }
    }

    /**
     * Settings entry to verify the native host (Vulkan surface, input,
     * AAudio). Previously this always launched the empty-package MVP
     * stub scene, which proved nothing about a real game. Now it
     * prefers the first installed game whose package is actually
     * downloaded on this device and launches that real package (with
     * its game id, so room/voice wiring is exercised too); only when
     * no downloaded package exists does it fall back to the MVP scene,
     * and the message says so honestly.
     */
    fun openNativeHostTest() {
        val character = user?.characterType ?: "boy"
        val opener = onLaunchGame
        if (opener == null) {
            message = "Native host opener is not wired."
            return
        }
        // Native package load on a worker thread (see launchNative).
        scope.launch {
            val found =
                io {
                    installedGames.firstNotNullOfOrNull { entry ->
                        downloads.localPackageFile(entry.gameId)?.let { entry to it }
                    }
                }
            if (found != null) {
                val (installed, file) = found
                // Entry scene is declared by the package manifest; the
                // native loader reads it from the package when blank for
                // v2 containers and defaults scenes/main.scene for v1.
                val launched =
                    io {
                        NativeRuntime.launchGame(file.absolutePath, "", character)
                    }
                if (!launched) {
                    message = "Native host rejected ${installed.title} " +
                        "(${NativeRuntime.version()})"
                    return@launch
                }
                opener(
                    file.absolutePath,
                    "",
                    character,
                    "${installed.title} (host test)",
                    installed.gameId,
                )
                message = "Native host test with downloaded ${installed.title} " +
                    "v${installed.version}."
                return@launch
            }
            val launched = io { NativeRuntime.launchGame("", "", character) }
            if (!launched) {
                message = "Native host unavailable (${NativeRuntime.version()})"
                return@launch
            }
            opener("", "", character, "Native host test", "")
            message = "No downloaded game on this device — showing the " +
                "built-in MVP test scene only."
        }
    }

    /**
     * Item-like entries a game's own cloud save declares. Only known
     * container keys are read; values are summarized (name/count when
     * present), never invented. Capped so a huge save cannot flood UI.
     */
    private fun saveItemLines(save: org.json.JSONObject?): List<String> {
        if (save == null) return emptyList()
        val lines = mutableListOf<String>()
        for (key in listOf("inventory", "items", "bag", "decorations", "ownedItems")) {
            when (val v = save.opt(key)) {
                is org.json.JSONArray -> {
                    for (i in 0 until minOf(v.length(), 20)) {
                        val item = v.optJSONObject(i)
                        lines +=
                            if (item != null) {
                                val name =
                                    item.optString("name").ifEmpty {
                                        item.optString("id").ifEmpty {
                                            item.optString("itemId").ifEmpty { "$key entry" }
                                        }
                                    }
                                val count = item.optInt("count", item.optInt("quantity", 0))
                                if (count > 1) "$name ×$count" else name
                            } else {
                                v.optString(i).ifEmpty { "$key entry" }
                            }
                        if (lines.size >= 40) return lines
                    }
                }
                is org.json.JSONObject -> {
                    val keys = v.keys()
                    while (keys.hasNext() && lines.size < 40) {
                        val name = keys.next()
                        val count = v.optInt(name, 0)
                        lines += if (count > 1) "$name ×$count" else name
                    }
                }
                else -> Unit
            }
        }
        return lines
    }

    fun showMessage(text: String) {
        message = text
    }

    fun clearMessage() {
        message = null
    }

    private fun beginLoading() {
        loadingCount++
    }

    private fun endLoading() {
        loadingCount = (loadingCount - 1).coerceAtLeast(0)
    }

    private suspend fun <T> io(block: () -> T): T = withContext(Dispatchers.IO) { block() }

    private companion object {
        const val MAX_RECENT_SEARCHES = 10
    }
}

/** Deprecated alias kept during the MVVM migration; new code uses
 *  the feature ViewModels in ui/vm over [ShellRepository]. */
@Deprecated("Use feature ViewModels (ui/vm) over ShellRepository")
typealias AppState = ShellRepository
