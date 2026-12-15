package com.chikika.ultrasend.core

import android.content.ContentResolver
import java.io.InputStream

/**
 * Bridges the LocalSend download API to the files already offered by the
 * browser share page. The file list is read from one place only, so stopping
 * the share immediately stops `download` advertisements and downloads.
 */
class DownloadController(
    private val resolver: ContentResolver,
    private val filesProvider: () -> List<WebShareServer.ShareFile>,
) {
    val registry = DownloadSessionRegistry()

    fun hasOffer(): Boolean = filesProvider().isNotEmpty()

    fun files(): Map<String, FileDto> = filesProvider().associate { file ->
        file.id to FileDto(
            id = file.id,
            fileName = file.name,
            size = file.size,
            fileType = file.mime,
        )
    }

    fun open(fileId: String): InputStream? {
        val file = filesProvider().firstOrNull { it.id == fileId } ?: return null
        return runCatching { resolver.openInputStream(file.uri) }.getOrNull()
    }

    fun clear() {
        registry.clear()
    }
}
