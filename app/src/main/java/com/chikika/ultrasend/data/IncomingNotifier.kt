package com.chikika.ultrasend.data

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.chikika.ultrasend.MainActivity
import com.chikika.ultrasend.R
import com.chikika.ultrasend.core.IncomingFileRequest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Shows incoming transfer requests only when the UI is not in front of the user. */
class IncomingNotifier(private val context: Context) {

    @Volatile
    private var uiResumed = false

    @Volatile
    private var channelReady = false

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    init {
        // Keep the high-priority channel available in system settings from
        // startup, but move the binder call off the main thread.
        scope.launch { ensureChannel() }
        NotificationSupport.onUiVisibility(
            context,
            onResumed = { uiResumed = true },
            onPaused = { uiResumed = false },
        )
    }

    /**
     * Returns whether the user has a visible way to answer: the in-app dialog
     * while the UI is resumed, or the notification otherwise. False means
     * neither is available, so the caller should fail fast.
     */
    fun showIncoming(request: IncomingFileRequest, message: String? = null): Boolean {
        // The in-app prompt is already on screen; a heads-up notification on
        // top of it is redundant (and was reported as showing both at once).
        if (uiResumed) return true
        // On live-update devices the promoted card is re-published on arrival,
        // which makes the system surface it prominently with the answer
        // buttons. It is the only background prompt; posting this ordinary
        // notification too would show two cards for the same request.
        if (NotificationSupport.supportsLiveUpdates(context)) return true

        if (!NotificationSupport.canPost(context)) return false
        val manager = NotificationManagerCompat.from(context)

        val declineIntent = actionIntent(context, request.sessionId, ACTION_DECLINE)
        val acceptIntent = actionIntent(context, request.sessionId, ACTION_ACCEPT)
        val names = request.files.values
            .sortedBy { it.fileName.lowercase() }
            .take(5)
            .joinToString(", ") { it.fileName }
        val count = context.resources.getQuantityString(
            R.plurals.file_count,
            request.files.size,
            request.files.size,
        )
        val isMessage = message != null
        val openApp = PendingIntent.getActivity(
            context,
            request.sessionId.hashCode(),
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        // A full-screen intent is what makes Android show a heads-up banner even
        // while the user is busy in another app (Android 10+). Without it a high
        // priority notification is silently dropped into the shade instead.
        val fullScreenIntent = PendingIntent.getActivity(
            context,
            request.sessionId.hashCode() + 1,
            Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra(EXTRA_FULL_SCREEN_INCOMING, true),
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
        val builder = NotificationCompat.Builder(context, CHANNEL_INCOMING)
            .setSmallIcon(R.drawable.ic_stat_ultrasend)
            .setContentTitle(title)
            .setContentText(context.getString(R.string.notif_incoming_text, request.sender.alias))
            .setStyle(NotificationCompat.BigTextStyle().bigText(bigText))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setFullScreenIntent(fullScreenIntent, true)
            .setAutoCancel(true)
            .setContentIntent(openApp)
        // A message has no Accept/Decline: Copy/Open/Close happen on the page.
        if (!isMessage) {
            builder.addAction(0, context.getString(R.string.notif_action_decline), declineIntent)
            builder.addAction(0, context.getString(R.string.notif_action_accept), acceptIntent)
        }

        val notification = builder.build()

        return runCatching {
            manager.notify(idFor(request.sessionId), notification)
            true
        }.getOrDefault(false)
    }

    fun cancelIncoming(sessionId: String) {
        if (NotificationSupport.supportsLiveUpdates(context)) return
        runCatching { NotificationManagerCompat.from(context).cancel(idFor(sessionId)) }.onFailure { }
    }

    @Synchronized
    private fun ensureChannel() {
        if (channelReady) return
        createChannel()
        channelReady = true
    }

    private fun createChannel() {
        NotificationSupport.createChannel(
            context, CHANNEL_INCOMING, context.getString(R.string.notif_channel_incoming),
            android.app.NotificationManager.IMPORTANCE_HIGH,
            description = context.getString(R.string.notif_incoming_title), showBadge = true,
        )
    }

    companion object {
        const val ACTION_ACCEPT = "com.chikika.ultrasend.action.ACCEPT"
        const val ACTION_DECLINE = "com.chikika.ultrasend.action.DECLINE"
        const val EXTRA_SESSION_ID = "session_id"
        const val EXTRA_FULL_SCREEN_INCOMING = "com.chikika.ultrasend.extra.FULL_SCREEN_INCOMING"
        private const val CHANNEL_INCOMING = "ultrasend_incoming"

        fun actionIntent(context: Context, sessionId: String, action: String): PendingIntent {
            val intent = Intent(context, TransferActionReceiver::class.java)
                .setAction(action)
                .putExtra(EXTRA_SESSION_ID, sessionId)
            return PendingIntent.getBroadcast(
                context,
                (sessionId + action).hashCode(),
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }

        fun idFor(sessionId: String): Int = 1000 + (sessionId.hashCode() and 0x7FFFFFF)
    }
}
