package com.chikika.ultrasend.util

import java.util.Locale

fun formatBytes(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    val units = arrayOf("KB", "MB", "GB", "TB")
    var value = bytes.toDouble()
    var index = -1
    while (value >= 1024 && index < units.lastIndex) {
        value /= 1024
        index++
    }
    return String.format(Locale.US, if (value >= 100 || index == 0) "%.0f %s" else "%.1f %s", value, units[index])
}

/** Strips characters that cannot safely land in a MediaStore display name. */
fun sanitizeFileName(name: String): String {
    val cleaned = name.replace('/', '_').replace('\\', '_')
        .filter { it.code >= 0x20 && it.code != 0x7F }
        .trim()
        .take(180)
    return cleaned.ifEmpty { "file_${System.currentTimeMillis()}" }
}
