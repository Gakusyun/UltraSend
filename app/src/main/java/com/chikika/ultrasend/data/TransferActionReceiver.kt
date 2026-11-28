package com.chikika.ultrasend.data

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.chikika.ultrasend.UltraSendApp

class TransferActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val sessionId = intent.getStringExtra(IncomingNotifier.EXTRA_SESSION_ID) ?: return
        val container = UltraSendApp.container(context)
        when (intent.action) {
            IncomingNotifier.ACTION_ACCEPT -> container.acceptIncoming(sessionId)
            IncomingNotifier.ACTION_DECLINE -> container.declineIncoming(sessionId)
        }
        runCatching {
            context.getSystemService(NotificationManager::class.java)
                .cancel(IncomingNotifier.idFor(sessionId))
        }
    }
}
