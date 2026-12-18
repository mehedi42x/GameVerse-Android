package com.gameverse.app.ui.vm

import com.gameverse.app.data.auth.TokenStore
import com.gameverse.app.data.download.GameDownloadManager
import com.gameverse.app.data.favorites.FavoritesStore
import com.gameverse.app.data.model.ApiResult
import com.gameverse.app.data.remote.GameVerseApi
import com.gameverse.app.data.settings.AppSettings
import com.gameverse.app.data.settings.SettingsStore
import com.gameverse.app.ui.ShellRepository
import java.lang.reflect.Proxy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ViewModelTest {
    @Before fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun repo(): ShellRepository {
        val api =
            Proxy.newProxyInstance(
                javaClass.classLoader,
                arrayOf(GameVerseApi::class.java),
            ) { _, m, _ ->
                when (m.name) {
                    "games" -> ApiResult.Ok(emptyList<Any>())
                    else -> ApiResult.Err("fake")
                }
            } as GameVerseApi
        val downloads =
            Proxy.newProxyInstance(
                javaClass.classLoader,
                arrayOf(GameDownloadManager::class.java),
            ) { _, _, _ -> null } as GameDownloadManager
        val tokenStore =
            object : TokenStore {
                override fun save(token: String) {
                    Unit
                }

                override fun load(): String? = null

                override fun clear() {
                    Unit
                }
            }
        val settings =
            object : SettingsStore {
                override fun load() = AppSettings()

                override fun save(settings: AppSettings) {
                    Unit
                }
            }
        val favorites =
            object : FavoritesStore {
                override fun load(): Set<String> = setOf("g1")

                override fun save(ids: Set<String>) {
                    Unit
                }
            }
        return ShellRepository(api, tokenStore, downloads, settings, favorites)
    }

    @Test fun authStartsSignedOut() {
        val vm = AuthViewModel(repo())
        assertFalse(vm.uiState.value.isSignedIn)
    }

    @Test fun discoverMirrorsFavorites() {
        val vm = DiscoverViewModel(repo())
        assertEquals(setOf("g1"), vm.uiState.value.favoriteIds)
    }

    @Test fun settingsMirror() {
        val vm = SettingsViewModel(repo())
        assertEquals(AppSettings().darkMode, vm.uiState.value.settings?.darkMode)
    }
}
