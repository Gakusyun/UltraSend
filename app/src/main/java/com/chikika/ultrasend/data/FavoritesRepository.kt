package com.chikika.ultrasend.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Remembered devices keyed by certificate fingerprint. */
class FavoritesRepository(context: Context) {
    private val prefs = context.getSharedPreferences("ultrasend", Context.MODE_PRIVATE)

    private val _favorites = MutableStateFlow(
        prefs.getStringSet(KEY_FAVORITES, emptySet())?.toSet() ?: emptySet()
    )
    val favorites: StateFlow<Set<String>> = _favorites.asStateFlow()

    @Synchronized
    fun toggle(fingerprint: String) {
        val current = _favorites.value
        val key = fingerprint.uppercase()
        val next = if (key in current) current - key else current + key
        prefs.edit().putStringSet(KEY_FAVORITES, next).apply()
        _favorites.value = next
    }

    fun contains(fingerprint: String): Boolean = fingerprint.uppercase() in _favorites.value

    companion object {
        private const val KEY_FAVORITES = "favorites"
    }
}
