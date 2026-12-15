package com.chikika.ultrasend.data

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.chikika.ultrasend.MainActivity
import com.chikika.ultrasend.R
import com.chikika.ultrasend.ServerState
import com.chikika.ultrasend.util.formatBytes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

/**
 * A single notification that follows the receiving flow:
 * standby -> incoming request -> transfer progress -> brief completion -> standby.
 *
 * Only used on devices that actually promote ongoing notifications. Otherwise
 * the original separate notifications are used (IncomingNotifier,
 * TransferNotifier and UltraSendService).
 */
internal class TransferLiveUpdate(private val context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val manager = NotificationManagerCompat.from(context)
    private val known = ConcurrentHashMap<String, TransferStatus>()

    private var initialized = false
    private var lastKey = ""
    private var lastSessions: List<TransferSession> = emptyList()
    private var lastIncoming: IncomingPrompt? = null
    private var lastState = ServerState()
    private var completionText: String? = null
    private var completionUntil = 0L
    private var revertJob: Job? = null

    fun update(sessions: List<TransferSession>, incoming: IncomingPrompt?, state: ServerState) {
        if (!NotificationSupport.supportsLiveUpdates(context)) return
        NotificationSupport.createLiveChannel(context)
        lastSessions = sessions
        lastIncoming = incoming
        lastState = state
        detectCompletion(sessions)

        if (!state.running) {
            clear()
            return
        }
        val now = System.currentTimeMillis()
        val completion = completionText
        val key: String
        val builder: NotificationCompat.Builder
        when {
            incoming != null -> {
                key = "incoming:${incoming.request.sessionId}"
                builder = incomingBuilder(incoming)
            }
            completion != null && now < completionUntil -> {
                key = "completed:$completion"
                builder = completionBuilder(completion)
            }
            else -> {
                val active = sessions.filter { it.isActive }
                if (active.isNotEmpty()) {
                    key = "progress:${progressKey(active)}"
                    builder = progressBuilder(active)
                } else {
                    key = "standby"
                    builder = standbyBuilder(state)
                }
            }
        }
        if (key == lastKey) return
        // Re-publishing a promoted card in place only swaps its text, which is
        // easy to miss. Removing and posting it again makes the system treat it
        // as a new live update and surface it prominently once more.
        val arriving = key.startsWith("incoming:") && !lastKey.startsWith("incoming:")
        lastKey = key
        if (arriving) runCatching { manager.cancel(NOTIFICATION_ID) }.onFailure { }
        runCatching { manager.notify(NOTIFICATION_ID, builder.build()) }.onFailure { }
    }

    /** Re-evaluates after the brief completion message expires. */
    private fun refresh() = update(lastSessions, lastIncoming, lastState)

    private fun detectCompletion(sessions: List<TransferSession>) {
        val now = System.currentTimeMillis()
        sessions.forEach { session ->
            val previous = known.put(session.id, session.status)
            if (initialized && previous != null && previous != session.status &&
                session.direction == TransferDirection.RECEIVE &&
                (session.status == TransferStatus.COMPLETED || session.status == TransferStatus.PARTIAL)
            ) {
                completionText = context.getString(
                    if (session.status == TransferStatus.PARTIAL) {
                        R.string.notif_live_receive_partial
                    } else {
                        R.string.notif_live_receive_complete
                    }
                )
                completionUntil = now + COMPLETION_VISIBLE_MS
                revertJob?.cancel()
                revertJob = scope.launch {
                    delay(COMPLETION_VISIBLE_MS)
                    completionText = null
                    refresh()
                }
            }
        }
        initialized = true
    }

    fun clear() {
        lastKey = ""
        runCatching { manager.cancel(NOTIFICATION_ID) }.onFailure { }
    }

    private fun progressKey(active: List<TransferSession>): String {
        val total = active.sumOf { s -> s.files.sumOf { it.size } }
        val done = active.sumOf { s -> s.files.sumOf { it.progress } }
        val percent = if (total > 0) ((done * 100) / total).toInt().coerceIn(0, 100) else 0
        return "$total:$percent:${active.first().peerName}"
    }

    private fun baseBuilder(
        title: String,
        text: String,
        chip: String,
        category: String,
    ): NotificationCompat.Builder = NotificationCompat.Builder(context, NotificationSupport.CHANNEL_LIVE)
        .setSmallIcon(R.drawable.ic_stat_ultrasend)
        .setContentTitle(title)
        .setContentText(text)
        .setOngoing(true)
        .setRequestPromotedOngoing(true)
        .setShortCriticalText(chip)
        .setSilent(true)
        .setOnlyAlertOnce(true)
        .setCategory(category)
        .setContentIntent(
            PendingIntent.getActivity(
                context,
                0,
                Intent(context, MainActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        )

    private fun standbyBuilder(state: ServerState): NotificationCompat.Builder {
        val detail = if (state.running) {
            context.getString(R.string.service_notification_running, state.port)
        } else {
            state.error?.let { context.getString(R.string.service_notification_error, it) }
                ?: context.getString(R.string.service_notification_starting)
        }
        val chip = if (state.running) {
            context.getString(R.string.service_notification_chip)
        } else {
            context.getString(R.string.service_notification_chip_starting)
        }
        return baseBuilder(
            context.getString(R.string.app_name),
            detail,
            chip,
            NotificationCompat.CATEGORY_SERVICE,
        ).addAction(
            0,
            context.getString(R.string.service_stop),
            PendingIntent.getBroadcast(
                context,
                1,
                Intent(context, TransferActionReceiver::class.java)
                    .setAction(TransferActionReceiver.ACTION_CLOSE_APP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        )
    }

    private fun incomingBuilder(incoming: IncomingPrompt): NotificationCompat.Builder {
        val request = incoming.request
        val message = incoming.message
        val isMessage = message != null
        val names = request.files.values
            .sortedBy { it.fileName.lowercase() }
            .take(5)
            .joinToString(", ") { it.fileName }
        val count = context.resources.getQuantityString(
            R.plurals.file_count,
            request.files.size,
            request.files.size,
        )
        val openFullScreen = PendingIntent.getActivity(
            context,
            request.sessionId.hashCode() + 1,
            Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra(IncomingNotifier.EXTRA_FULL_SCREEN_INCOMING, true),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val title = context.getString(
            if (isMessage) R.string.notif_incoming_message_title else R.string.notif_incoming_title
        )
        val bigText = if (isMessage) {
            message!!
        } else {
            context.getString(R.string.notif_incoming_big, count, names)
        }
        val builder = baseBuilder(
            title,
            context.getString(R.string.notif_incoming_text, request.sender.alias),
            context.getString(R.string.notif_live_incoming_chip),
            NotificationCompat.CATEGORY_CALL,
        )
            // A live update card is always expanded but changes in place, so the
            // arrival itself is easy to miss while the UI is in the background.
            // Keep the ordinary card layout, but re-alert and un-mute it so the
            // system actually surfaces it as a heads-up on the lock screen.
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setOnlyAlertOnce(false)
            // baseBuilder marks every state silent; an incoming request must be
            // able to sound/vibrate so the user actually notices the new files.
            .setSilent(false)
            .setFullScreenIntent(openFullScreen, true)
            .setStyle(NotificationCompat.BigTextStyle().bigText(bigText))
        // A message has no Accept/Decline actions; its page handles copy/close.
        if (!isMessage) {
            builder.addAction(
                0,
                context.getString(R.string.notif_action_decline),
                IncomingNotifier.actionIntent(context, request.sessionId, IncomingNotifier.ACTION_DECLINE),
            )
            builder.addAction(
                0,
                context.getString(R.string.notif_action_accept),
                IncomingNotifier.actionIntent(context, request.sessionId, IncomingNotifier.ACTION_ACCEPT),
            )
        }
        return builder
    }

    private fun progressBuilder(active: List<TransferSession>): NotificationCompat.Builder {
        val sending = active.any { it.direction == TransferDirection.SEND }
        val receiving = active.any { it.direction == TransferDirection.RECEIVE }
        val title = when {
            sending && receiving -> context.getString(R.string.notif_transfer_mixed)
            sending -> context.getString(R.string.notif_transfer_sending)
            else -> context.getString(R.string.notif_transfer_receiving)
        }
        val total = active.sumOf { session -> session.files.sumOf { it.size } }
        val done = active.sumOf { session -> session.files.sumOf { it.progress } }
        val percent = if (total > 0) ((done * 100) / total).toInt().coerceIn(0, 100) else 0
        val text = context.getString(
            R.string.notif_transfer_progress,
            formatBytes(done),
            formatBytes(total),
            percent,
        )
        val chip = if (total > 0) {
            context.getString(R.string.notif_transfer_chip, percent)
        } else {
            context.getString(R.string.notif_transfer_chip_indeterminate)
        }
        val style = NotificationCompat.ProgressStyle()
            .setProgress(percent)
            .setProgressIndeterminate(total <= 0)
        return baseBuilder(title, text, chip, NotificationCompat.CATEGORY_PROGRESS)
            .setProgress(100, percent, total <= 0)
            .setStyle(style)
            .addAction(
                0,
                context.getString(R.string.action_cancel),
                PendingIntent.getBroadcast(
                    context,
                    2,
                    Intent(context, TransferActionReceiver::class.java)
                        .setAction(TransferActionReceiver.ACTION_CANCEL_ALL),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
            )
    }

    private fun completionBuilder(title: String): NotificationCompat.Builder =
        baseBuilder(
            title,
            context.getString(R.string.notif_live_receive_complete_detail),
            context.getString(R.string.notif_live_complete_chip),
            NotificationCompat.CATEGORY_PROGRESS,
        )

    companion object {
        private const val NOTIFICATION_ID = 1
        private const val COMPLETION_VISIBLE_MS = 2500L

        /** Used by the foreground service so its first post matches the live update. */
        fun standbyNotification(context: Context, state: ServerState): NotificationCompat.Builder {
            NotificationSupport.createLiveChannel(context)
            return TransferLiveUpdate(context).standbyBuilder(state)
        }
    }
}
