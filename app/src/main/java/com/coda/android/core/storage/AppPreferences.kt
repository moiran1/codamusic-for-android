package com.coda.android.core.storage

import android.content.Context
import com.coda.android.core.model.AccountRecord
import com.coda.android.core.model.AppThemeId
import com.coda.android.core.model.AudioQuality
import com.coda.android.core.model.InstalledPluginRecord
import com.coda.android.core.model.LocalPlaylist
import com.coda.android.core.model.LxScriptRecord
import com.coda.android.core.model.NavLayoutMode
import com.coda.android.core.model.NavTabId
import com.coda.android.core.model.PlayHistoryEntry
import com.coda.android.core.model.PlayStatEntry
import com.coda.android.core.model.Song
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class AppPreferences(context: Context) {
    private val prefs = context.getSharedPreferences("coda_android_prefs", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    var themeId: AppThemeId
        get() = AppThemeId.fromRaw(prefs.getString("theme_id", "CORAL"))
        set(value) = prefs.edit().putString("theme_id", value.name).apply()

    var navLayoutMode: NavLayoutMode
        get() = NavLayoutMode.fromRaw(prefs.getString("nav_layout_mode", "floating_dock"))
        set(value) = prefs.edit().putString("nav_layout_mode", if (value == NavLayoutMode.SIDEBAR) "sidebar" else "floating_dock").apply()

    var transitionAnimEnabled: Boolean
        get() = prefs.getBoolean("transition_anim_enabled", true)
        set(value) = prefs.edit().putBoolean("transition_anim_enabled", value).apply()

    var vinylModeEnabled: Boolean
        get() = prefs.getBoolean("vinyl_mode_enabled", true)
        set(value) = prefs.edit().putBoolean("vinyl_mode_enabled", value).apply()

    var desiredQuality: AudioQuality
        get() = AudioQuality.fromApi(prefs.getString("desired_quality", "lossless"))
        set(value) = prefs.edit().putString("desired_quality", value.apiValue).apply()

    var cacheLimitMb: Int
        get() = prefs.getInt("cache_limit_mb", 500)
        set(value) = prefs.edit().putInt("cache_limit_mb", value).apply()

    var navTabOrder: List<NavTabId>
        get() = readJson("nav_tab_order", NavTabId.DEFAULT_ORDER).let { raw ->
            val set = linkedSetOf<NavTabId>()
            raw.forEach { set.add(it) }
            NavTabId.DEFAULT_ORDER.forEach { set.add(it) }
            set.toList()
        }
        set(value) = writeJson("nav_tab_order", value)

    var pluginSources: List<String>
        get() = readJson("plugin_sources", emptyList())
        set(value) = writeJson("plugin_sources", value)

    var installedPlugins: List<InstalledPluginRecord>
        get() = readJson("installed_plugins", emptyList())
        set(value) = writeJson("installed_plugins", value)

    var lxScripts: List<LxScriptRecord>
        get() = readJson("lx_scripts", emptyList())
        set(value) = writeJson("lx_scripts", value)

    var accounts: List<AccountRecord>
        get() = readJson("accounts", emptyList())
        set(value) = writeJson("accounts", value)

    var priorityOrder: List<String>
        get() = readJson("priority_order", emptyList())
        set(value) = writeJson("priority_order", value)

    var likedSongs: List<Song>
        get() = readJson("liked_songs", emptyList())
        set(value) = writeJson("liked_songs", value)

    var dislikedKeys: Set<String>
        get() = readJson<List<String>>("disliked_keys", emptyList()).toSet()
        set(value) = writeJson("disliked_keys", value.toList())

    var localPlaylists: List<LocalPlaylist>
        get() = readJson("local_playlists", emptyList())
        set(value) = writeJson("local_playlists", value)

    var playHistory: List<PlayHistoryEntry>
        get() = readJson("play_history", emptyList())
        set(value) = writeJson("play_history", value.take(200))

    var searchHistory: List<String>
        get() = readJson("search_history", emptyList())
        set(value) = writeJson("search_history", value.take(20))

    var playStats: List<PlayStatEntry>
        get() = readJson("play_stats", emptyList())
        set(value) = writeJson("play_stats", value)

    private inline fun <reified T> readJson(key: String, default: T): T {
        val raw = prefs.getString(key, null) ?: return default
        return try {
            json.decodeFromString<T>(raw)
        } catch (_: Exception) {
            default
        }
    }

    private inline fun <reified T> writeJson(key: String, value: T) {
        prefs.edit().putString(key, json.encodeToString(value)).apply()
    }
}
