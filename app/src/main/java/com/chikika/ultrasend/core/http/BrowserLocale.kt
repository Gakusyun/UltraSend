package com.chikika.ultrasend.core.http

import android.content.Context
import android.content.res.Configuration
import java.util.Locale

/**
 * Browser pages follow the browser's Accept-Language header, not the app's
 * language setting. UltraSend ships only two locales, so every request is
 * resolved to either `en` or `zh-CN`; all Chinese variants map to zh-CN.
 */
fun selectBrowserLanguage(header: String?): String {
    if (header.isNullOrBlank()) return "en"

    data class Lang(val tag: String, val q: Double, val order: Int)
    val languages = header.split(',').mapIndexedNotNull { index, raw ->
        val parts = raw.trim().split(';')
        val tag = parts.first().trim().lowercase(Locale.ROOT)
        if (tag.isEmpty()) return@mapIndexedNotNull null
        var q = 1.0
        for (part in parts.drop(1)) {
            val trimmed = part.trim()
            if (trimmed.startsWith("q=", ignoreCase = true)) {
                q = trimmed.substringAfter('=').toDoubleOrNull() ?: 0.0
            }
        }
        if (q <= 0.0) null else Lang(tag, q, index)
    }.sortedWith(compareByDescending<Lang> { it.q }.thenBy { it.order })

    for (lang in languages) {
        val tag = lang.tag
        if (tag == "*") return "en"
        if (tag == "zh" || tag.startsWith("zh-")) return "zh-CN"
        if (tag == "en" || tag.startsWith("en-")) return "en"
    }
    return "en"
}

/** A context whose resources resolve strings in [tag], leaving the app locale untouched. */
fun Context.withBrowserLocale(tag: String): Context {
    val locale = Locale.forLanguageTag(tag)
    val config = Configuration(resources.configuration)
    config.setLocale(locale)
    return createConfigurationContext(config)
}
