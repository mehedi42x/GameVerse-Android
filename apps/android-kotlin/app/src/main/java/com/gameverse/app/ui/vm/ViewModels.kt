package com.gameverse.app.ui.vm

import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.gameverse.app.data.model.FriendsState
import com.gameverse.app.data.model.Game
import com.gameverse.app.data.model.GvNotification
import com.gameverse.app.data.model.GvTransaction
import com.gameverse.app.data.model.InstalledGame
import com.gameverse.app.data.model.InventoryEntry
import com.gameverse.app.data.model.User
import com.gameverse.app.data.model.UserSearchResult
import com.gameverse.app.data.settings.AppSettings
import com.gameverse.app.ui.AppState
import com.gameverse.app.ui.Destination
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * MVVM layer over the shared shell repository ([AppState], kept as a
 * deprecated typealias during migration). Each ViewModel exposes an
 * immutable [StateFlow] snapshot of its feature slice plus one-shot
 * [SharedFlow] events, and forwards intents to the repository, which
 * owns all IO on Dispatchers.IO and rethrows CancellationException.
 */
sealed interface UiEvent {
    data class Message(val text: String) : UiEvent

    data object NavigateHome : UiEvent
}

abstract class FeatureViewModel<S>(initial: S) : ViewModel() {
    protected val mutableState = MutableStateFlow(initial)
    val uiState: StateFlow<S> = mutableState.asStateFlow()
    private val mutableEvents = MutableSharedFlow<UiEvent>(extraBufferCapacity = 16)
    val events: SharedFlow<UiEvent> = mutableEvents.asSharedFlow()

    protected fun emit(event: UiEvent) {
        mutableEvents.tryEmit(event)
    }

    /** Mirror a Compose snapshot slice into the immutable StateFlow. */
    protected fun <T> mirror(
        read: () -> T,
        apply: (T) -> S
    ) {
        viewModelScope.launch { snapshotFlow(read).collect { mutableState.value = apply(it) } }
    }
}

data class AuthUiState(
    val user: User? = null,
    val isSignedIn: Boolean = false,
    val sessionChecked: Boolean = false,
    val showAuth: Boolean = false,
    val loading: Boolean = false,
    val message: String? = null,
)

class AuthViewModel(private val repo: AppState) : FeatureViewModel<AuthUiState>(AuthUiState()) {
    init {
        mirror({ AuthUiState(repo.user, repo.isSignedIn, repo.sessionChecked, repo.showAuth, repo.loading, repo.message) }) { it }
    }

    fun signIn(
        email: String,
        password: String,
        mfa: String? = null
    ) = repo.login(email, password, mfa)

    fun register(
        email: String,
        username: String,
        password: String
    ) = repo.register(email, username, password)

    fun guest() {
        repo.closeAuth()
    }

    fun signOut() = repo.logout()

    fun openAuth() = repo.openAuth()

    fun closeAuth() = repo.closeAuth()

    fun clearMessage() = repo.clearMessage()
}

data class HomeUiState(
    val games: List<Game> = emptyList(),
    val installed: List<InstalledGame> = emptyList(),
    val friends: FriendsState? = null,
    val destination: Destination = Destination.HOME,
    val user: User? = null,
    val loading: Boolean = false,
)

class HomeViewModel(private val repo: AppState) : FeatureViewModel<HomeUiState>(HomeUiState()) {
    init {
        mirror({ HomeUiState(repo.games, repo.installedGames, repo.friends, repo.destination, repo.user, repo.loading) }) { it }
    }

    fun refresh() = repo.refreshGames()

    fun openGame(game: Game) = repo.openGame(game)

    fun play(game: Game) = repo.playGame(game)

    fun setCharacter(type: String) = repo.setCharacter(type)

    fun navigate(to: Destination) = repo.navigate(to)
}

data class DiscoverUiState(
    val games: List<Game> = emptyList(),
    val recentSearches: List<String> = emptyList(),
    val favoriteIds: Set<String> = emptySet(),
    val loading: Boolean = false,
)

class DiscoverViewModel(private val repo: AppState) : FeatureViewModel<DiscoverUiState>(DiscoverUiState()) {
    init {
        mirror({ DiscoverUiState(repo.games, repo.recentSearches, repo.favoriteIds, repo.loading) }) { it }
    }

    fun refresh() = repo.refreshGames()

    fun addRecentSearch(q: String) = repo.addRecentSearch(q)

    fun removeRecentSearch(q: String) = repo.removeRecentSearch(q)

    fun clearRecentSearches() = repo.clearRecentSearches()

    fun toggleFavorite(game: Game) {
        repo.toggleFavorite(game)
    }
}

data class GamesUiState(
    val installed: List<InstalledGame> = emptyList(),
    val favoriteIds: Set<String> = emptySet(),
    val games: List<Game> = emptyList(),
    val downloadGameId: String? = null,
)

class GamesViewModel(private val repo: AppState) : FeatureViewModel<GamesUiState>(GamesUiState()) {
    init {
        mirror({ GamesUiState(repo.installedGames, repo.favoriteIds, repo.games, repo.downloadProgress?.gameId) }) { it }
    }

    fun refreshInstalled() = repo.refreshInstalled()

    fun uninstall(gameId: String) = repo.deleteInstalled(gameId)

    fun cancelDownload(gameId: String) = repo.cancelDownload(gameId)

    fun localVersion(gameId: String): String? = repo.localVersion(gameId)
}

data class GameDetailsUiState(
    val game: Game? = null,
    val favoriteIds: Set<String> = emptySet(),
    val downloadGameId: String? = null,
)

class GameDetailsViewModel(private val repo: AppState) : FeatureViewModel<GameDetailsUiState>(GameDetailsUiState()) {
    init {
        mirror({ GameDetailsUiState(repo.selectedGame, repo.favoriteIds, repo.downloadProgress?.gameId) }) { it }
    }

    fun rate(
        game: Game,
        stars: Int
    ) = repo.rateGame(game, stars)

    fun toggleFavorite(game: Game) {
        repo.toggleFavorite(game)
    }

    fun play(game: Game) = repo.playGame(game)

    fun share(game: Game) = repo.shareGame(game)

    fun close() = repo.closeGame()
}

data class FriendsUiState(
    val friends: FriendsState? = null,
    val searchResults: List<UserSearchResult> = emptyList(),
    val loading: Boolean = false,
)

class FriendsViewModel(private val repo: AppState) : FeatureViewModel<FriendsUiState>(FriendsUiState()) {
    init {
        mirror({ FriendsUiState(repo.friends, repo.searchResults, repo.loading) }) { it }
    }

    fun refresh() = repo.refreshFriends()

    fun search(query: String) = repo.searchUsers(query) // debounced + job-cancelled in repo

    fun sendRequest(userId: String) = repo.sendFriendRequest(userId)

    fun respond(
        userId: String,
        accept: Boolean
    ) = repo.respondFriendRequest(userId, accept)

    fun remove(userId: String) = repo.removeFriend(userId)
}

data class ProfileUiState(val user: User? = null, val gvBalance: Long? = null)

class ProfileViewModel(private val repo: AppState) : FeatureViewModel<ProfileUiState>(ProfileUiState()) {
    init {
        mirror({ ProfileUiState(repo.user, repo.gvBalance) }) { it }
    }

    fun saveProfile(
        displayName: String,
        bio: String
    ) = repo.saveProfile(displayName, bio)

    fun setCharacter(type: String) = repo.setCharacter(type)

    fun signOut() = repo.logout()
}

data class AccountUiState(
    val notifications: List<GvNotification> = emptyList(),
    val unread: Int = 0,
    val transactions: List<GvTransaction> = emptyList(),
    val inventory: List<InventoryEntry> = emptyList(),
    val gvBalance: Long? = null,
    val notificationsLoading: Boolean = false,
    val inventoryLoading: Boolean = false,
)

class AccountViewModel(private val repo: AppState) : FeatureViewModel<AccountUiState>(AccountUiState()) {
    init {
        mirror({
            AccountUiState(
                repo.notifications,
                repo.unreadNotifications,
                repo.transactions,
                repo.inventory,
                repo.gvBalance,
                repo.notificationsLoading,
                repo.inventoryLoading
            )
        }) { it }
    }

    fun refreshNotifications() = repo.refreshNotifications()

    fun refreshTransactions() = repo.refreshTransactions()

    fun refreshInventory() = repo.refreshInventory() // parallel async/awaitAll in repo

    fun markAllRead() = repo.markAllNotificationsRead()
}

data class SettingsUiState(val settings: AppSettings? = null, val showSettings: Boolean = false)

class SettingsViewModel(private val repo: AppState) : FeatureViewModel<SettingsUiState>(SettingsUiState()) {
    init {
        mirror({ SettingsUiState(repo.settings, repo.showSettings) }) { it }
    }

    fun update(settings: AppSettings) = repo.updateSettings(settings)

    fun update(transform: (AppSettings) -> AppSettings) = repo.updateSettings(transform)

    fun open() = repo.openSettings()

    fun close() = repo.closeSettings()

    fun openNativeHostTest() = repo.openNativeHostTest() // debug-gated in UI
}
