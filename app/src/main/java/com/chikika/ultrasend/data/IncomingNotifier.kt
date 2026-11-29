package com.chikika.ultrasend.data

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.chikika.ultrasend.MainActivity
import com.chikika.ultrasend.R
import com.chikika.ultrasend.core.IncomingFileRequest

/** Shows incoming transfer requests when the UI is not in front of the user. */
class IncomingNotifier(private val context: Context) {

    init {
        createChannel()
    }

    /**
     * Returns false when the notification could not be posted (permission
     * denied or channel off); the caller keeps an in-app prompt in that case.
     */
    fun showIncoming(request: IncomingFileRequest): Boolean {
        val manager = NotificationManagerCompat.from(context)
        if (!manager.areNotificationsEnabled()) return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }

        val declineIntent = actionIntent(request.sessionId, ACTION_DECLINE)
        val acceptIntent = actionIntent(request.sessionId, ACTION_ACCEPT)
        val names = request.files.values
            .sortedBy { it.fileName.lowercase() }
            .take(5)
            .joinToString(", ") { it.fileName }
        val count = context.resources.getQuantityString(
            R.plurals.file_count,
            request.files.size,
            request.files.size,
        )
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

        val notification = NotificationCompat.Builder(context, CHANNEL_INCOMING)
            .setSmallIcon(R.drawable.ic_stat_ultrasend)
            .setContentTitle(context.getString(R.string.notif_incoming_title))
            .setContentText(context.getString(R.string.notif_incoming_text, request.sender.alias))
            .setStyle(
                NotificationCompat.BigTextStyle().bigText(
                    context.getString(R.string.notif_incoming_big, count, names)
                )
            )
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setFullScreenIntent(fullScreenIntent, true)
            .setAutoCancel(true)
            .setContentIntent(openApp)
            .addAction(0, context.getString(R.string.notif_action_decline), declineIntent)
            .addAction(0, context.getString(R.string.notif_action_accept), acceptIntent)
            .build()

        return runCatching {
            manager.notify(idFor(request.sessionId), notification)
            true
        }.getOrDefault(false)
    }

    fun cancelIncoming(sessionId: String) {
        runCatching { NotificationManagerCompat.from(context).cancel(idFor(sessionId)) }
    }

    private fun actionIntent(sessionId: String, action: String): PendingIntent {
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

    private fun createChannel() {
        val manager = context.getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            CHANNEL_INCOMING,
            context.getString(R.string.notif_channel_incoming),
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = context.getString(R.string.notif_incoming_title)
            setShowBadge(true)
        }
        manager.createNotificationChannel(channel)
    }

    companion object {
        const val ACTION_ACCEPT = "com.chikika.ultrasend.action.ACCEPT"
        const val ACTION_DECLINE = "com.chikika.ultrasend.action.DECLINE"
        const val EXTRA_SESSION_ID = "session_id"
        const val EXTRA_FULL_SCREEN_INCOMING = "com.chikika.ultrasend.extra.FULL_SCREEN_INCOMING"
        private const val CHANNEL_INCOMING = "ultrasend_incoming"

        fun idFor(sessionId: String): Int = 1000 + (sessionId.hashCode() and 0x7FFFFFF)
    }
}
