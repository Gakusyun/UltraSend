package com.chikika.ultrasend.data

/** Transfer models live here so the state machine can be unit-tested on the JVM. */

enum class TransferDirection { SEND, RECEIVE }

/** [PARTIAL] means at least one file succeeded while at least one failed. */
enum class TransferStatus {
    PREPARING, WAITING, WAITING_PIN, ACTIVE, COMPLETED, PARTIAL, DECLINED, FAILED, CANCELLED,
}

enum class TransferFileStatus { PENDING, ACTIVE, DONE, FAILED }

enum class TransferError {
    DECLINED,
    BUSY,
    PIN_REQUIRED,
    NO_RESPONSE,
    NO_FILES,
    CONNECTION,
    TRANSFER_FAILED,
    CANCELLED_BY_PEER,
    INTEGRITY,
    UNKNOWN,
}

data class TransferFile(
    val id: String,
    val name: String,
    val size: Long,
    val mime: String = "application/octet-stream",
    val progress: Long = 0,
    val status: TransferFileStatus = TransferFileStatus.PENDING,
    val savedUri: String? = null,
)

data class TransferSession(
    val id: String,
    val direction: TransferDirection,
    val peerName: String,
    val peerFingerprint: String?,
    val status: TransferStatus,
    val files: List<TransferFile>,
    val error: TransferError? = null,
    val startedAt: Long = System.currentTimeMillis(),
    val sessionId: String? = null,
    /** Bytes per second over the last sample window. */
    val speed: Long = 0,
    /** Inline text payload of a LocalSend message transfer (null for files). */
    val message: String? = null,
) {
    val isActive: Boolean
        get() = status == TransferStatus.ACTIVE || status == TransferStatus.PREPARING ||
            status == TransferStatus.WAITING || status == TransferStatus.WAITING_PIN
}
