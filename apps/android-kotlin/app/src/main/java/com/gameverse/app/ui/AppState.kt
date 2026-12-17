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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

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
class AppState(
    private val api: GameVerseApi,
    private val tokenStore: TokenStore,
    private val downloads: GameDownloadManager,
    private val settingsStore: SettingsStore,
    private val favoritesStore: FavoritesStore,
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
    var loading by mutableStateOf(false)
        private set
    var message by mutableStateOf<String?>(null)
    var downloadProgress by mutableStateOf<DownloadProgress?>(null)
        private set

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
        if (token != null) refreshAccount()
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
    }

    fun openNotifications() {
        if (!isSignedIn) { openAuth(); return }
        showNotifications = true
        showTransactions = false
        showInventory = false
        showSettings = false
        selectedGame = null
        refreshNotifications()
    }

    fun closeNotifications() { showNotifications = false }

    /** Wallet detail + GV transaction history (economy ledger). */
    fun openTransactions() {
        if (!isSignedIn) { openAuth(); return }
        showTransactions = true
        showNotifications = false
        showInventory = false
        showSettings = false
        selectedGame = null
        refreshTransactions()
    }

    fun closeTransactions() { showTransactions = false }

    fun openInventory() {
        if (!isSignedIn) { openAuth(); return }
        showInventory = true
        showNotifications = false
        showTransactions = false
        showSettings = false
        selectedGame = null
        refreshInventory()
    }

    fun closeInventory() { showInventory = false }

    fun shareGame(game: Game) {
        val sharer = onShareGame
        if (sharer == null) {
            message = "Share link: gameverse://game/${game.id}"
        } else {
            sharer(game)
        }
    }

    fun openDeveloperStudio() {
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
        favoritesStore.save(favoriteIds)
        message = if (nowFavorite) {
            "Added ${game.title} to favorites"
        } else {
            "Removed ${game.title} from favorites"
        }
        return nowFavorite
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
            loading = true
            when (val result = io { api.games() }) {
                is ApiResult.Ok -> games = result.value
                is ApiResult.Err -> message = result.message
            }
            loading = false
        }
    }

    private fun refreshAccount() {
        val current = token ?: return
        scope.launch {
            when (val result = io { api.me(current) }) {
                is ApiResult.Ok -> {
                    user = result.value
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
                    notifications = result.value.notifications
                    notificationsTotal = result.value.total
                    unreadNotifications = result.value.unreadCount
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
            when (val result = io {
                api.notifications(current, 50, notifications.size)
            }) {
                is ApiResult.Ok -> {
                    val known = notifications.map { it.id }.toSet()
                    notifications = notifications +
                        result.value.notifications.filter { it.id !in known }
                    notificationsTotal = result.value.total
                    unreadNotifications = result.value.unreadCount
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
                    notifications = notifications.map {
                        if (it.id == notification.id) it.copy(isRead = true) else it
                    }
                    unreadNotifications = result.value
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
                    unreadNotifications = result.value
                }
                is ApiResult.Err -> message = result.message
            }
        }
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
            val installed = when (val result = io { api.installedGames(current) }) {
                is ApiResult.Ok -> result.value.also { installedGames = it }
                is ApiResult.Err -> {
                    message = result.message
                    installedGames
                }
            }
            inventory = installed.map { entry ->
                val localFile = downloads.localPackageFile(entry.gameId)
                when (val save = io { api.cloudSave(current, entry.gameId) }) {
                    is ApiResult.Ok -> InventoryEntry(
                        gameId = entry.gameId,
                        title = entry.title,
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
                    is ApiResult.Err -> InventoryEntry(
                        gameId = entry.gameId,
                        title = entry.title,
                        installedVersion = entry.version,
                        updateAvailable = entry.updateAvailable,
                        packageSize = entry.packageSize,
                        downloadedOnDevice = localFile != null,
                        localVersion = downloads.localVersion(entry.gameId),
                        saveVersion = null,
                        saveUpdatedAt = null,
                        saveItemLines = emptyList(),
                        saveError = save.message,
                    )
                }
            }
            inventoryLoading = false
        }
    }

    fun login(email: String, password: String, mfaCode: String? = null) {
        scope.launch {
            loading = true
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
                is ApiResult.Err -> message =
                    if (result.code == "mfa_required") {
                        "Enter your authenticator code to finish signing in"
                    } else {
                        result.message
                    }
            }
            loading = false
        }
    }

    fun register(email: String, username: String, password: String) {
        scope.launch {
            loading = true
            when (val result = io { api.register(email.trim(), username.trim(), password) }) {
                is ApiResult.Ok -> onSignedIn(result.value.token, result.value.user)
                is ApiResult.Err -> message = result.message
            }
            loading = false
        }
    }

    private fun onSignedIn(newToken: String, newUser: User?) {
        if (newToken.isEmpty()) {
            message = "Sign-in failed: server returned no token"
            return
        }
        token = newToken
        tokenStore.save(newToken)
        user = newUser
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
        closeOverlays()
        tokenStore.clear()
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

    fun saveProfile(displayName: String, bio: String) {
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

    fun rateGame(game: Game, stars: Int) {
        val current = token ?: run { openAuth(); return }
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
        if (query.trim().length < 2) {
            searchResults = emptyList()
            return
        }
        scope.launch {
            when (val result = io { api.searchUsers(current, query.trim()) }) {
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

    fun respondFriendRequest(userId: String, accept: Boolean) {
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
        settings = newSettings
        settingsStore.save(newSettings)
    }

    /**
     * Play flow, mirroring the Capacitor app: check for an update on
     * (re-)entry, download the published package with progress, verify its
     * hash, record the install, then hand off to the native host
     * (GameActivity), which loads the scene + runtime kernel
     * natively and presents the textured Vulkan scene.
     */
    fun playGame(game: Game) {
        Log.i("GameVerse", "playGame tapped game=" + game.id + " signedIn=" + isSignedIn)
        val current = token ?: run {
            Log.w("GameVerse", "playGame: no token, opening auth")
            message = "Login kore Play koro"
            openAuth(); return
        }
        if (downloadProgress != null) {
            Log.w("GameVerse", "playGame: download already in progress")
            return
        }
        downloadProgress = DownloadProgress(game.id, 0, 0)
        message = "Resource loading…"
        scope.launch {
          try {
            val localVersion = downloads.localVersion(game.id)
            Log.i("GameVerse", "playGame stage=download-session")
            val manifestResult = withTimeoutOrNull(20_000) { io { api.createDownloadSession(current, game.id) } } ?: ApiResult.Err("Download session timed out")
            val manifest = when (manifestResult) {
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
            val signedManifest = when (val m = withTimeoutOrNull(20_000) { io { api.packageManifest(game.id) } } ?: ApiResult.Err("Package manifest timed out")) {
                is ApiResult.Ok ->
                    if (m.value.packageVersion == manifest.packageVersion) {
                        manifest.copy(signature = m.value.signature, signatureEd25519 = m.value.signatureEd25519, signaturePublicKeyHex = m.value.signaturePublicKeyHex, contentHash = manifest.contentHash ?: m.value.contentHash)
                    } else {
                        manifest
                    }
                is ApiResult.Err -> manifest
            }
            val localFile = downloads.localPackageFile(game.id)
            if (localFile != null && localVersion == signedManifest.packageVersion) {
                // Re-verify the cached package before every launch; a
                // tampered/truncated file is discarded and re-downloaded.
                val verified = io {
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
            downloadProgress = DownloadProgress(game.id, 0, signedManifest.packageSize)
            Log.i("GameVerse", "playGame stage=download url=" + signedManifest.downloadUrl)
            val result = withTimeoutOrNull(120_000) { io {
                downloads.download(signedManifest, current) { progress ->
                    scope.launch { downloadProgress = progress }
                }
            } } ?: DownloadResult.Failure("Download timed out — try again")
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
          } catch (e: Exception) {
            Log.e("GameVerse", "playGame failed", e)
            downloadProgress = null
            message = "Play failed: " + (e.message ?: e.javaClass.simpleName)
          }
        }
    }

    fun cancelDownload(gameId: String) {
        downloads.cancel(gameId)
    }

    fun deleteInstalled(gameId: String) {
        val current = token ?: return
        scope.launch {
            downloads.deleteLocalPackage(gameId)
            io { api.deleteInstalledRecord(current, gameId) }
            refreshInstalled()
        }
    }

    fun localVersion(gameId: String): String? = downloads.localVersion(gameId)

    private fun launchNative(game: Game, packagePath: String, entryScene: String) {
        val character = user?.characterType ?: "boy"
        val launched = NativeRuntime.launchGame(packagePath, entryScene, character)
        val opener = onLaunchGame
        message = when {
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
        val installed = installedGames.firstOrNull {
            downloads.localPackageFile(it.gameId) != null
        }
        if (installed != null) {
            val file = downloads.localPackageFile(installed.gameId)!!
            // Entry scene is declared by the package manifest; the
            // native loader reads it from the package when blank for
            // v2 containers and defaults scenes/main.scene for v1.
            if (!NativeRuntime.launchGame(file.absolutePath, "", character)) {
                message = "Native host rejected ${installed.title} " +
                    "(${NativeRuntime.version()})"
                return
            }
            opener(
                file.absolutePath, "", character,
                "${installed.title} (host test)", installed.gameId,
            )
            message = "Native host test with downloaded ${installed.title} " +
                "v${installed.version}."
            return
        }
        if (!NativeRuntime.launchGame("", "", character)) {
            message = "Native host unavailable (${NativeRuntime.version()})"
            return
        }
        opener("", "", character, "Native host test", "")
        message = "No downloaded game on this device — showing the " +
            "built-in MVP test scene only."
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
            val array = save.optJSONArray(key) ?: continue
            for (i in 0 until minOf(array.length(), 20)) {
                val item = array.optJSONObject(i)
                lines += if (item != null) {
                    val name = item.optString("name").ifEmpty {
                        item.optString("id").ifEmpty {
                            item.optString("itemId").ifEmpty { "$key entry" }
                        }
                    }
                    val count = item.optInt("count", item.optInt("quantity", 0))
                    if (count > 1) "$name ×$count" else name
                } else {
                    array.optString(i).ifEmpty { "$key entry" }
                }
                if (lines.size >= 40) return lines
            }
            val obj = save.optJSONObject(key)
            if (obj != null) {
                val keys = obj.keys()
                while (keys.hasNext() && lines.size < 40) {
                    val name = keys.next()
                    val count = obj.optInt(name, 0)
                    lines += if (count > 1) "$name ×$count" else name
                }
            }
        }
        return lines
    }

    private suspend fun <T> io(block: () -> T): T = withContext(Dispatchers.IO) { block() }
}
