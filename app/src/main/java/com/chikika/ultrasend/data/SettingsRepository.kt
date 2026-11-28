package com.chikika.ultrasend.data

import android.content.Context
import android.os.Build
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.security.SecureRandom

class SettingsRepository(context: Context) {
    private val prefs = context.getSharedPreferences("ultrasend", Context.MODE_PRIVATE)

    private val _alias = MutableStateFlow(prefs.getString(KEY_ALIAS, null)?.takeIf { it.isNotBlank() } ?: defaultAlias())
    val alias: StateFlow<String> = _alias.asStateFlow()

    private val _quickSave = MutableStateFlow(prefs.getBoolean(KEY_QUICK_SAVE, false))
    val quickSave: StateFlow<Boolean> = _quickSave.asStateFlow()

    /**
     * Receive PIN for the current session only. It is deliberately never
     * written to disk: a new one is generated when the user enables it and
     * after every finished receive session.
     */
    private val _pin = MutableStateFlow("")
    val pin: StateFlow<String> = _pin.asStateFlow()

    private val _autoAcceptBrowser = MutableStateFlow(prefs.getBoolean(KEY_AUTO_ACCEPT_BROWSER, true))
    val autoAcceptBrowser: StateFlow<Boolean> = _autoAcceptBrowser.asStateFlow()

    private val _language = MutableStateFlow(prefs.getString(KEY_LANGUAGE, "").orEmpty())
    val language: StateFlow<String> = _language.asStateFlow()

    private val _oled = MutableStateFlow(prefs.getBoolean(KEY_OLED, false))
    val oled: StateFlow<Boolean> = _oled.asStateFlow()

    private val _themeMode = MutableStateFlow(prefs.getString(KEY_THEME_MODE, "system") ?: "system")
    val themeMode: StateFlow<String> = _themeMode.asStateFlow()

    private val _autoAcceptFavorites = MutableStateFlow(prefs.getBoolean(KEY_AUTO_ACCEPT_FAVORITES, true))
    val autoAcceptFavorites: StateFlow<Boolean> = _autoAcceptFavorites.asStateFlow()

    private val _deviceType = MutableStateFlow(prefs.getString(KEY_DEVICE_TYPE, "mobile") ?: "mobile")
    val deviceType: StateFlow<String> = _deviceType.asStateFlow()

    private val _deviceModel = MutableStateFlow(
        prefs.getString(KEY_DEVICE_MODEL, null)?.takeIf { it.isNotBlank() } ?: (Build.MODEL ?: "Android")
    )
    val deviceModel: StateFlow<String> = _deviceModel.asStateFlow()

    /** Whether the foreground receive service should be running. */
    private val _serviceEnabled = MutableStateFlow(prefs.getBoolean(KEY_SERVICE_ENABLED, true))
    val serviceEnabled: StateFlow<Boolean> = _serviceEnabled.asStateFlow()

    init {
        // Drop any PIN persisted by older builds.
        if (prefs.contains(KEY_PIN)) prefs.edit().remove(KEY_PIN).apply()
    }

    fun setAlias(value: String) {
        val clean = value.trim().ifEmpty { defaultAlias() }
        prefs.edit().putString(KEY_ALIAS, clean).apply()
        _alias.value = clean
    }

    fun setQuickSave(value: Boolean) {
        prefs.edit().putBoolean(KEY_QUICK_SAVE, value).apply()
        _quickSave.value = value
    }

    fun setAutoAcceptBrowser(value: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_ACCEPT_BROWSER, value).apply()
        _autoAcceptBrowser.value = value
    }

    fun setDeviceType(value: String) {
        prefs.edit().putString(KEY_DEVICE_TYPE, value).apply()
        _deviceType.value = value
    }

    fun setDeviceModel(value: String) {
        val clean = value.trim().ifBlank { Build.MODEL ?: "Android" }
        prefs.edit().putString(KEY_DEVICE_MODEL, clean).apply()
        _deviceModel.value = clean
    }

    fun setAutoAcceptFavorites(value: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_ACCEPT_FAVORITES, value).apply()
        _autoAcceptFavorites.value = value
    }

    fun setThemeMode(value: String) {
        prefs.edit().putString(KEY_THEME_MODE, value).apply()
        _themeMode.value = value
    }

    fun setOled(value: Boolean) {
        prefs.edit().putBoolean(KEY_OLED, value).apply()
        _oled.value = value
    }

    fun setLanguage(tag: String) {
        prefs.edit().putString(KEY_LANGUAGE, tag).apply()
        _language.value = tag
    }

    fun setServiceEnabled(value: Boolean) {
        prefs.edit().putBoolean(KEY_SERVICE_ENABLED, value).apply()
        _serviceEnabled.value = value
    }

    fun enablePin() {
        _pin.value = newPin()
    }

    fun disablePin() {
        _pin.value = ""
    }

    /** Rotates the PIN after a session so a code is good for one transfer. */
    fun refreshPin() {
        if (_pin.value.isNotEmpty()) _pin.value = newPin()
    }

    private fun newPin(): String = (100_000 + SecureRandom().nextInt(900_000)).toString()

    private fun defaultAlias(): String = Build.MODEL?.takeIf { it.isNotBlank() } ?: "UltraSend"

    companion object {
        private const val KEY_ALIAS = "alias"
        private const val KEY_QUICK_SAVE = "quick_save"
        private const val KEY_PIN = "pin"
        private const val KEY_AUTO_ACCEPT_BROWSER = "auto_accept_browser"
        private const val KEY_LANGUAGE = "language"
        private const val KEY_OLED = "oled"
        private const val KEY_THEME_MODE = "theme_mode"
        private const val KEY_AUTO_ACCEPT_FAVORITES = "auto_accept_favorites"
        private const val KEY_DEVICE_TYPE = "device_type"
        private const val KEY_DEVICE_MODEL = "device_model"
        private const val KEY_SERVICE_ENABLED = "service_enabled"
    }
}
