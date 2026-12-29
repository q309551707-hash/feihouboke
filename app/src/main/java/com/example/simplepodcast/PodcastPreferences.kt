package com.example.simplepodcast

import android.content.Context
import android.content.SharedPreferences

/** Shared persistence for playback positions, sort order, speed, and last selected episode. */
class PodcastPreferences(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var sortDescending: Boolean
        get() = prefs.getBoolean(KEY_SORT_DESC, true)
        set(value) {
            prefs.edit().putBoolean(KEY_SORT_DESC, value).apply()
        }

    var lastGuid: String?
        get() = prefs.getString(KEY_LAST_GUID, null)
        set(value) {
            prefs.edit().apply {
                if (value == null) remove(KEY_LAST_GUID) else putString(KEY_LAST_GUID, value)
            }.apply()
        }

    var speed: Float
        get() = prefs.getFloat(KEY_SPEED, 1f).takeIf { it in 0.5f..3f } ?: 1f
        set(value) {
            prefs.edit().putFloat(KEY_SPEED, value).apply()
        }

    fun getPosition(guid: String): Long =
        prefs.getLong("$KEY_POS_PREFIX$guid", 0L).coerceAtLeast(0L)

    fun savePosition(guid: String, posMs: Long) {
        val clean = posMs.coerceAtLeast(0L)
        prefs.edit().apply {
            if (clean == 0L) remove("$KEY_POS_PREFIX$guid") else putLong("$KEY_POS_PREFIX$guid", clean)
        }.apply()
    }

    fun loadAllPositions(): Map<String, Long> =
        prefs.all.entries.mapNotNull { (key, value) ->
            if (!key.startsWith(KEY_POS_PREFIX)) return@mapNotNull null
            val pos = (value as? Long)?.takeIf { it > 0L } ?: return@mapNotNull null
            key.removePrefix(KEY_POS_PREFIX) to pos
        }.toMap()

    fun registerListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        prefs.registerOnSharedPreferenceChangeListener(listener)
    }

    fun unregisterListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        prefs.unregisterOnSharedPreferenceChangeListener(listener)
    }

    companion object {
        private const val PREFS_NAME = "simple_podcast"
        private const val KEY_SORT_DESC = "sort_descending"
        private const val KEY_LAST_GUID = "last_playing_guid"
        private const val KEY_SPEED = "playback_speed"
        const val KEY_POS_PREFIX = "pos:"
    }
}
