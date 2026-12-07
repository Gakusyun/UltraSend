package com.chikika.ultrasend.data

import android.Manifest
import android.app.Activity
import android.app.Application
import android.app.Application.ActivityLifecycleCallbacks
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.chikika.ultrasend.MainActivity
import com.chikika.ultrasend.R
import com.chikika.ultrasend.util.formatBytes

/** Ongoing progress notification for active transfers. */
class TransferNotifier(private val context: Context) {

    @Volatile
    private var lastUpdate = 0L

    @Volatile
    private var visible = false

    @Volatile
    private var uiResumed = false

    init {
        createChannel()
        (context.applicationContext as? Application)?.registerActivityLifecycleCallbacks(
            object : ActivityLifecycleCallbacks {
                override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
                override fun onActivityStarted(activity: Activity) = Unit
                override fun onActivityResumed(activity: Activity) {
                    uiResumed = true
                    clear()
                }
                override fun onActivityPaused(activity: Activity) {
                    uiResumed = false
                }
                override fun onActivityStopped(activity: Activity) = Unit
                override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
                override fun onActivityDestroyed(activity: Activity) = Unit
            },
        )
    }

    fun update(sessions: List<TransferSession>) {
        // No notification while the UI is in front; the transfer is visible
        // on screen already and the background-only service has been stopped.
        if (uiResumed) {
            clear()
            return
        }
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
            formatBytes(done),
            formatBytes(total),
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
            val manager = NotificationManagerCompat.from(context)
            val allowed = manager.areNotificationsEnabled() &&
                (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                    PackageManager.PERMISSION_GRANTED)
            if (!allowed) return@runCatching
            manager.notify(NOTIFICATION_ID, builder.build())
            visible = true
        }
    }

    fun clear() {
        if (!visible) return
        visible = false
        runCatching { NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID) }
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
