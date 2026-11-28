package com.chikika.ultrasend

import android.content.Context
import android.content.res.Configuration
import java.util.Locale

/** Applies the user's language choice before the activity inflates. */
object AppLocale {
    const val PREFS = "ultrasend"
    const val KEY_LANGUAGE = "language"

    fun wrap(base: Context): Context {
        val tag = base.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_LANGUAGE, "").orEmpty()
        if (tag.isBlank()) return base
        val locale = Locale.forLanguageTag(tag)
        Locale.setDefault(locale)
        val config = Configuration(base.resources.configuration)
        config.setLocale(locale)
        return base.createConfigurationContext(config)
    }
}
