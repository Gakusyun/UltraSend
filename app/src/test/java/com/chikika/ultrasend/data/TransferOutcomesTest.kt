package com.chikika.ultrasend.data

import com.chikika.ultrasend.core.UploadResult
import org.junit.Assert.assertEquals
import org.junit.Test

class TransferOutcomesTest {
    @Test
    fun allDoneIsCompleted() {
        val result = summarizeFiles(
            listOf(TransferFileStatus.DONE, TransferFileStatus.DONE),
            previouslyCancelled = false,
        )
        assertEquals(TerminalOutcome.COMPLETED, result)
    }

    @Test
    fun mixedDoneAndFailedIsPartial() {
        val result = summarizeFiles(
            listOf(TransferFileStatus.DONE, TransferFileStatus.FAILED),
            previouslyCancelled = false,
        )
        assertEquals(TerminalOutcome.PARTIAL, result)
    }

    @Test
    fun allFailedIsFailed() {
        assertEquals(
            TerminalOutcome.FAILED,
            summarizeFiles(listOf(TransferFileStatus.FAILED), false),
        )
    }

    @Test
    fun cancelledOverridesFileResults() {
        assertEquals(
            TerminalOutcome.CANCELLED,
            summarizeFiles(listOf(TransferFileStatus.DONE, TransferFileStatus.FAILED), true),
        )
    }

    @Test
    fun unfinishedFilesWithoutFailureAreCancelled() {
        assertEquals(
            TerminalOutcome.CANCELLED,
            summarizeFiles(listOf(TransferFileStatus.PENDING, TransferFileStatus.ACTIVE), false),
        )
    }

    @Test
    fun uploadOutcomesFollowSameRules() {
        assertEquals(
            TerminalOutcome.COMPLETED,
            summarizeUploads(listOf(UploadResult.Success, UploadResult.Success)),
        )
        assertEquals(
            TerminalOutcome.PARTIAL,
            summarizeUploads(listOf(UploadResult.Success, UploadResult.Failed("boom"))),
        )
        assertEquals(
            TerminalOutcome.FAILED,
            summarizeUploads(listOf(UploadResult.Failed("boom"))),
        )
        assertEquals(
            TerminalOutcome.CANCELLED,
            summarizeUploads(listOf(UploadResult.Success, UploadResult.Cancelled)),
        )
    }

    @Test
    fun outcomesMapToTransferStatus() {
        assertEquals(TransferStatus.COMPLETED, TerminalOutcome.COMPLETED.toTransferStatus())
        assertEquals(TransferStatus.PARTIAL, TerminalOutcome.PARTIAL.toTransferStatus())
        assertEquals(TransferStatus.FAILED, TerminalOutcome.FAILED.toTransferStatus())
        assertEquals(TransferStatus.CANCELLED, TerminalOutcome.CANCELLED.toTransferStatus())
    }
}
