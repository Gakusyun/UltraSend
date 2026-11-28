package com.chikika.ultrasend.data

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.chikika.ultrasend.MainActivity
import com.chikika.ultrasend.R

/** Ongoing progress notification for active transfers. */
class TransferNotifier(private val context: Context) {

    private var lastUpdate = 0L
    private var visible = false

    init {
        createChannel()
    }

    fun update(sessions: List<TransferSession>) {
        val active = sessions.filter {
            it.status == TransferStatus.ACTIVE ||
                it.status == TransferStatus.PREPARING ||
                it.status == TransferStatus.WAITING ||
                it.status == TransferStatus.WAITING_PIN
        }
        if (active.isEmpty()) {
            clear()
            return
        }
        val now = System.currentTimeMillis()
        if (now - lastUpdate < UPDATE_INTERVAL_MS) return
        lastUpdate = now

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
        val peer = active.first().peerName
        val text = context.getString(
            R.string.notif_transfer_progress,
            formatSize(done),
            formatSize(total),
            percent,
        )

        val open = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val cancelAll = PendingIntent.getBroadcast(
            context,
            0,
            Intent(context, TransferActionReceiver::class.java)
                .setAction(TransferActionReceiver.ACTION_CANCEL_ALL),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val builder = NotificationCompat.Builder(context, CHANNEL_TRANSFERS)
            .setSmallIcon(R.drawable.ic_stat_ultrasend)
            .setContentTitle(title)
            .setContentText(text)
            .setSubText(peer)
            .setProgress(100, percent, total <= 0)
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setContentIntent(open)
            .addAction(0, context.getString(R.string.action_cancel), cancelAll)

        runCatching {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, builder.build())
            visible = true
        }
    }

    fun clear() {
        if (!visible) return
        visible = false
        runCatching { NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID) }
    }

    private fun formatSize(bytes: Long): String {
        if (bytes < 1024) return "$bytes B"
        val units = arrayOf("KB", "MB", "GB", "TB")
        var value = bytes.toDouble()
        var index = -1
        while (value >= 1024 && index < units.lastIndex) {
            value /= 1024
            index++
        }
        return String.format(java.util.Locale.US, if (value >= 100) "%.0f %s" else "%.1f %s", value, units[index])
    }

    private fun createChannel() {
        val manager = context.getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            CHANNEL_TRANSFERS,
            context.getString(R.string.notif_channel_transfers),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = context.getString(R.string.notif_channel_transfers)
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    companion object {
        private const val CHANNEL_TRANSFERS = "ultrasend_transfers"
        private const val NOTIFICATION_ID = 2
        private const val UPDATE_INTERVAL_MS = 700L
    }
}
