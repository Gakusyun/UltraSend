package com.chikika.ultrasend.data

import android.Manifest
import android.app.Activity
import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.chikika.ultrasend.R

/** Shared notification plumbing for the incoming-request and progress notifiers. */
internal object NotificationSupport {
    const val CHANNEL_SERVICE = "ultrasend_service"
    const val CHANNEL_LIVE = "ultrasend_live"

    /** Invoked when the user dismisses the transfer live update from the shade. */
    var onTransferProgressDismissed: (() -> Unit)? = null

    @Volatile
    private var liveChannelReady = false

    fun createChannel(
        context: Context,
        id: String,
        name: String,
        importance: Int,
        description: String,
        showBadge: Boolean,
    ) {
        val channel = NotificationChannel(id, name, importance).apply {
            this.description = description
            setShowBadge(showBadge)
        }
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    fun canPost(context: Context): Boolean =
        NotificationManagerCompat.from(context).areNotificationsEnabled() &&
            (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED)

    fun createLiveChannel(context: Context) {
        if (liveChannelReady) return
        val name = context.getString(R.string.notif_channel_live)
        createChannel(
            context, CHANNEL_LIVE, name, android.app.NotificationManager.IMPORTANCE_HIGH,
            description = name, showBadge = false,
        )
        liveChannelReady = true
    }

    /** True only when the platform will actually promote our ongoing notifications. */
    fun supportsLiveUpdates(context: Context): Boolean =
        canPost(context) && android.os.Build.VERSION.SDK_INT >= 36 &&
            NotificationManagerCompat.from(context).canPostPromotedNotifications()

    fun onUiVisibility(context: Context, onResumed: () -> Unit, onPaused: () -> Unit) {
        (context.applicationContext as? Application)?.registerActivityLifecycleCallbacks(
            object : Application.ActivityLifecycleCallbacks {
                override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
                override fun onActivityStarted(activity: Activity) = Unit
                override fun onActivityResumed(activity: Activity) = onResumed()
                override fun onActivityPaused(activity: Activity) = onPaused()
                override fun onActivityStopped(activity: Activity) = Unit
                override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
                override fun onActivityDestroyed(activity: Activity) = Unit
            },
        )
    }
}
