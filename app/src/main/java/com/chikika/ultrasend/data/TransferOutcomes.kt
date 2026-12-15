package com.chikika.ultrasend.data

import com.chikika.ultrasend.core.UploadResult

/**
 * Terminal outcome shared by receive and send. Kept pure (JVM-testable) so the
 * session result always matches the per-file results.
 */
enum class TerminalOutcome { COMPLETED, PARTIAL, FAILED, CANCELLED }

/** Maps a receive session's file statuses to its final outcome. */
fun summarizeFiles(statuses: List<TransferFileStatus>, previouslyCancelled: Boolean): TerminalOutcome {
    if (previouslyCancelled) return TerminalOutcome.CANCELLED
    if (statuses.isEmpty()) return TerminalOutcome.CANCELLED
    val anyDone = statuses.any { it == TransferFileStatus.DONE }
    val anyFailed = statuses.any { it == TransferFileStatus.FAILED }
    return when {
        statuses.all { it == TransferFileStatus.DONE } -> TerminalOutcome.COMPLETED
        anyDone && anyFailed -> TerminalOutcome.PARTIAL
        anyFailed -> TerminalOutcome.FAILED
        else -> TerminalOutcome.CANCELLED
    }
}

/** Maps the per-file upload results of one send session to its final outcome. */
fun summarizeUploads(results: List<UploadResult>): TerminalOutcome {
    if (results.isEmpty()) return TerminalOutcome.CANCELLED
    val anyOk = results.any { it is UploadResult.Success }
    val anyCancelled = results.any { it is UploadResult.Cancelled }
    val anyFailed = results.any { it is UploadResult.Failed }
    return when {
        anyCancelled -> TerminalOutcome.CANCELLED
        results.all { it is UploadResult.Success } -> TerminalOutcome.COMPLETED
        anyOk && anyFailed -> TerminalOutcome.PARTIAL
        anyFailed -> TerminalOutcome.FAILED
        else -> TerminalOutcome.CANCELLED
    }
}

fun TerminalOutcome.toTransferStatus(): TransferStatus = when (this) {
    TerminalOutcome.COMPLETED -> TransferStatus.COMPLETED
    TerminalOutcome.PARTIAL -> TransferStatus.PARTIAL
    TerminalOutcome.FAILED -> TransferStatus.FAILED
    TerminalOutcome.CANCELLED -> TransferStatus.CANCELLED
}

fun UploadResult.toFileStatus(): TransferFileStatus = when (this) {
    UploadResult.Success -> TransferFileStatus.DONE
    UploadResult.Cancelled -> TransferFileStatus.FAILED
    is UploadResult.Failed -> TransferFileStatus.FAILED
}
