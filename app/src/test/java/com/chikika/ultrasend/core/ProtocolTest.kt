package com.chikika.ultrasend.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProtocolTest {
    @Test
    fun registerDtoRoundTripsWithDownloadFlag() {
        val dto = RegisterDto(alias = "Phone", fingerprint = "ABC", port = 53317, download = true)
        val json = LsJson.encodeToString(RegisterDto.serializer(), dto)
        assertTrue(json.contains("\"download\":true"))
        assertEquals(dto, LsJson.decodeFromString(RegisterDto.serializer(), json))
    }

    @Test
    fun fileDtoOmitsNullSha256() {
        val file = FileDto(id = "1", fileName = "a.txt", size = 10)
        val json = LsJson.encodeToString(FileDto.serializer(), file)
        assertFalse(json.contains("sha256"))

        val withHash = file.copy(sha256 = "ABCD")
        assertTrue(LsJson.encodeToString(FileDto.serializer(), withHash).contains("\"sha256\":\"ABCD\""))
    }

    @Test
    fun prepareDownloadResponseRoundTrips() {
        val dto = PrepareDownloadResponseDto(
            info = RegisterDto(alias = "Phone", fingerprint = "ABC", port = 53317, download = true),
            sessionId = "session-1",
            files = mapOf("f1" to FileDto("f1", "image.png", 42, "image/png")),
        )
        val json = LsJson.encodeToString(PrepareDownloadResponseDto.serializer(), dto)
        val decoded = LsJson.decodeFromString(PrepareDownloadResponseDto.serializer(), json)
        assertEquals(dto, decoded)
        assertEquals("session-1", decoded.sessionId)
        assertEquals("image.png", decoded.files.getValue("f1").fileName)
    }

    @Test
    fun downloadDispositionReplacesSeparatorsAndEncodesSpaces() {
        assertEquals("attachment; filename=\"a-b.txt\"", downloadDisposition("a/b.txt"))
        assertEquals("attachment; filename=\"a-b.txt\"", downloadDisposition("a\\b.txt"))
        assertTrue(downloadDisposition("my file.txt").contains("my%20file.txt"))
    }

    private fun messageFile(size: Int = 5, preview: String? = "hello", mime: String = "text/plain") =
        FileDto(id = "f1", fileName = "id.txt", size = size.toLong(), fileType = mime, preview = preview)

    @Test
    fun detectsSingleTextFileWithPreviewAsMessage() {
        val files = mapOf("f1" to messageFile())
        assertTrue(isMessageRequest(files))
        assertEquals("hello", extractMessagePreview(files))
    }

    @Test
    fun legacyTextEnumAndOtherTextMimesAreMessages() {
        assertTrue(isMessageRequest(mapOf("f1" to messageFile(mime = "text"))))
        assertTrue(isMessageRequest(mapOf("f1" to messageFile(mime = "text/markdown"))))
        assertFalse(isMessageRequest(mapOf("f1" to messageFile(mime = "application/pdf"))))
    }

    @Test
    fun multipleFilesOrMissingPreviewAreNotMessages() {
        assertFalse(isMessageRequest(mapOf("f1" to messageFile(), "f2" to messageFile())))
        assertFalse(isMessageRequest(mapOf("f1" to messageFile(preview = null))))
    }

    @Test
    fun oversizedPreviewIsNotExtracted() {
        val big = "a".repeat(MAX_MESSAGE_PREVIEW_BYTES + 1)
        assertNull(extractMessagePreview(mapOf("f1" to messageFile(preview = big))))
        // Fits the limit but the declared size exceeds it: treat as a file.
        assertNull(extractMessagePreview(mapOf("f1" to messageFile(size = MAX_MESSAGE_PREVIEW_BYTES + 1))))
    }

    @Test
    fun httpLinkDetectionRejectsUnsafeSchemesAndWhitespace() {
        assertTrue(isHttpLink("https://example.com/a?b=1"))
        assertTrue(isHttpLink(" http://127.0.0.1:53317 "))
        assertFalse(isHttpLink("javascript:alert(1)"))
        assertFalse(isHttpLink("intent://anything"))
        assertFalse(isHttpLink("mailto:a@b.com"))
        assertFalse(isHttpLink("two words"))
        assertFalse(isHttpLink("example.com"))
        assertFalse(isHttpLink(""))
    }

    @Test
    fun textFileNameHasTxtExtension() {
        assertTrue(newTextFileName().endsWith(".txt"))
    }
}
