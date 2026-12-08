package com.chikika.ultrasend.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.chikika.ultrasend.MainActivity
import com.chikika.ultrasend.R
import com.chikika.ultrasend.UltraSendApp
import com.chikika.ultrasend.data.NotificationSupport
import com.chikika.ultrasend.data.TransferActionReceiver
import com.chikika.ultrasend.data.TransferLiveUpdate

/**
 * Keeps the discovery server and transfers alive while the app is not in the
 * foreground. The actual work lives in [com.chikika.ultrasend.AppContainer].
 */
class UltraSendService : Service() {

    override fun onCreate() {
        super.onCreate()
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val state = UltraSendApp.container(this).serverState.value
        val detail = if (state.running) {
            getString(R.string.service_notification_running, state.port)
        } else {
            state.error?.let { getString(R.string.service_notification_error, it) }
                ?: getString(R.string.service_notification_starting)
        }
        val notification = if (NotificationSupport.supportsLiveUpdates(this)) {
            // The coordinator owns this notification from here on: the same
            // ID is reused for incoming, progress and completion states.
            TransferLiveUpdate.standbyNotification(this, state).build()
        } else {
            NotificationCompat.Builder(this, NotificationSupport.CHANNEL_SERVICE)
                .setSmallIcon(R.drawable.ic_stat_ultrasend)
                .setContentTitle(getString(R.string.app_name))
                .setContentText(detail)
                .setOngoing(true)
                .setSilent(true)
                .setCategory(NotificationCompat.CATEGORY_SERVICE)
                .setContentIntent(
                    PendingIntent.getActivity(
                        this,
                        0,
                        Intent(this, MainActivity::class.java),
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                    )
                )
                .addAction(
                    0,
                    getString(R.string.service_stop),
                    PendingIntent.getBroadcast(
                        this,
                        1,
                        Intent(this, TransferActionReceiver::class.java)
                            .setAction(TransferActionReceiver.ACTION_STOP_SERVICE),
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                    ),
                )
                .build()
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            // specialUse has no daily runtime cap, unlike dataSync on Android 15.
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            // Older releases read the type from the manifest.
            startForeground(NOTIFICATION_ID, notification)
        }
        return START_STICKY
    }

    /**
     * The listener has no natural end, but the system may still ask a
     * long-running foreground service to stop; honour it instead of being
     * killed abruptly.
     */
    override fun onTimeout(startId: Int) {
        stopSelf()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createChannel() {
        val manager = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            NotificationSupport.CHANNEL_SERVICE,
            getString(R.string.service_channel_name),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = getString(R.string.service_channel_desc)
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    companion object {
        private const val NOTIFICATION_ID = 1
    }
}
