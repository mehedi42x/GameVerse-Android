package com.gameverse.app.di

import com.gameverse.app.data.auth.KeyStoreTokenStore
import com.gameverse.app.data.auth.TokenStore
import com.gameverse.app.data.download.GameDownloadManager
import com.gameverse.app.data.download.HttpGameDownloadManager
import com.gameverse.app.data.favorites.FavoritesStore
import com.gameverse.app.data.favorites.SharedPrefsFavoritesStore
import com.gameverse.app.data.remote.GameVerseApi
import com.gameverse.app.data.remote.HttpGameVerseApi
import com.gameverse.app.data.remote.AndroidNetworkMonitor
import com.gameverse.app.data.remote.NetworkMonitor
import com.gameverse.app.data.settings.SettingsStore
import com.gameverse.app.data.settings.SharedPrefsSettingsStore
import com.gameverse.app.ui.AppState
import com.gameverse.app.ui.vm.AccountViewModel
import com.gameverse.app.ui.vm.AuthViewModel
import com.gameverse.app.ui.vm.DiscoverViewModel
import com.gameverse.app.ui.vm.FriendsViewModel
import com.gameverse.app.ui.vm.GameDetailsViewModel
import com.gameverse.app.ui.vm.GamesViewModel
import com.gameverse.app.ui.vm.HomeViewModel
import com.gameverse.app.ui.vm.ProfileViewModel
import com.gameverse.app.ui.vm.SettingsViewModel
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import org.koin.android.ext.koin.androidContext
import org.koin.core.qualifier.named
import org.koin.dsl.module

/** Qualifier for the IO dispatcher binding. */
val IoDispatcher = named("io")

/**
 * Single DI graph (Koin — lighter than Hilt here: no annotation
 * processing). Room/Voice clients are created per game session in
 * GameActivity (they need room/token params), so they are not
 * singletons; everything shell-scoped is provided here.
 */
val appModule =
    module {
        single<CoroutineDispatcher>(IoDispatcher) { Dispatchers.IO }
        single<TokenStore> { KeyStoreTokenStore(androidContext()) }
        single<GameVerseApi> { HttpGameVerseApi() }
        single<GameDownloadManager> { HttpGameDownloadManager(androidContext()) }
        single<SettingsStore> { SharedPrefsSettingsStore(androidContext()) }
        single<FavoritesStore> { SharedPrefsFavoritesStore(androidContext()) }
        single<NetworkMonitor> { AndroidNetworkMonitor(androidContext()) }
        single {
            AppState(
                api = get(),
                tokenStore = get(),
                downloads = get(),
                settingsStore = get(),
                favoritesStore = get(),
                networkMonitor = get(),
            )
        }
        factory { AuthViewModel(get()) }
        factory { HomeViewModel(get()) }
        factory { DiscoverViewModel(get()) }
        factory { GamesViewModel(get()) }
        factory { GameDetailsViewModel(get()) }
        factory { FriendsViewModel(get()) }
        factory { ProfileViewModel(get()) }
        factory { AccountViewModel(get()) }
        factory { SettingsViewModel(get()) }
    }
