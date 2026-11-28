package com.chikika.ultrasend.data

import android.content.Context
import android.os.Build
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class SettingsRepository(context: Context) {
    private val prefs = context.getSharedPreferences("ultrasend", Context.MODE_PRIVATE)

    private val _alias = MutableStateFlow(prefs.getString(KEY_ALIAS, null)?.takeIf { it.isNotBlank() } ?: defaultAlias())
    val alias: StateFlow<String> = _alias.asStateFlow()

    private val _quickSave = MutableStateFlow(prefs.getBoolean(KEY_QUICK_SAVE, false))
    val quickSave: StateFlow<Boolean> = _quickSave.asStateFlow()

    private val _pin = MutableStateFlow(prefs.getString(KEY_PIN, "").orEmpty())
    val pin: StateFlow<String> = _pin.asStateFlow()

    private val _autoAcceptBrowser = MutableStateFlow(prefs.getBoolean(KEY_AUTO_ACCEPT_BROWSER, true))
    val autoAcceptBrowser: StateFlow<Boolean> = _autoAcceptBrowser.asStateFlow()

    fun setAlias(value: String) {
        val clean = value.trim().ifEmpty { defaultAlias() }
        prefs.edit().putString(KEY_ALIAS, clean).apply()
        _alias.value = clean
    }

    fun setQuickSave(value: Boolean) {
        prefs.edit().putBoolean(KEY_QUICK_SAVE, value).apply()
        _quickSave.value = value
    }

    fun setPin(value: String) {
        val clean = value.trim()
        prefs.edit().putString(KEY_PIN, clean).apply()
        _pin.value = clean
    }

    fun setAutoAcceptBrowser(value: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_ACCEPT_BROWSER, value).apply()
        _autoAcceptBrowser.value = value
    }

    val deviceModel: String
        get() = Build.MODEL?.takeIf { it.isNotBlank() } ?: "Android"

    private fun defaultAlias(): String = Build.MODEL?.takeIf { it.isNotBlank() } ?: "UltraSend"

    companion object {
        private const val KEY_ALIAS = "alias"
        private const val KEY_QUICK_SAVE = "quick_save"
        private const val KEY_PIN = "pin"
        private const val KEY_AUTO_ACCEPT_BROWSER = "auto_accept_browser"
    }
}