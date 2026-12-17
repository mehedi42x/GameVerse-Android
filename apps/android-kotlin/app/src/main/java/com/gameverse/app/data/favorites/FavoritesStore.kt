package com.gameverse.app.data.favorites

import android.content.Context

/**
 * Local favorite game ids. There is no favorites endpoint on the
 * backend, so favorites persist on this device only (SharedPreferences
 * string set) and survive sign-out/restart; they are not account data
 * and are never sent to the server.
 */
interface FavoritesStore {
    fun load(): Set<String>
    fun save(ids: Set<String>)
}

class SharedPrefsFavoritesStore(context: Context) : FavoritesStore {

    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    override fun load(): Set<String> =
        prefs.getStringSet(KEY_IDS, emptySet())?.toSet() ?: emptySet()

    override fun save(ids: Set<String>) {
        // Copy: SharedPreferences must not retain the caller's set.
        prefs.edit().putStringSet(KEY_IDS, HashSet(ids)).apply()
    }

    private companion object {
        const val PREFS = "gv_favorites"
        const val KEY_IDS = "favorite_game_ids"
    }
}
