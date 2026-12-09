package com.chikika.ultrasend.data

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationManagerCompat
import com.chikika.ultrasend.UltraSendApp
import com.chikika.ultrasend.service.UltraSendService

class TransferActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val container = UltraSendApp.container(context)
        when (intent.action) {
            ACTION_CANCEL_ALL -> {
                container.transfers.transfers.value
                    .filter {
                        it.status == TransferStatus.ACTIVE ||
                            it.status == TransferStatus.PREPARING ||
                            it.status == TransferStatus.WAITING ||
                            it.status == TransferStatus.WAITING_PIN
                    }
                    .forEach { container.cancelTransfer(it.id) }
                return
            }
            ACTION_STOP_SERVICE -> {
                container.setServiceEnabled(false)
                context.stopService(Intent(context, UltraSendService::class.java))
                return
            }
            ACTION_DISMISS_TRANSFER_PROGRESS -> {
                NotificationSupport.onTransferProgressDismissed?.invoke()
                return
            }
            ACTION_CLOSE_APP -> {
                // Keep the receiving setting enabled so the next app launch
                // resumes transfers automatically. Closing the whole app is
                // enough; stopping only the service would strand the user in
                // settings with receiving disabled.
                runCatching { context.stopService(Intent(context, UltraSendService::class.java)) }.onFailure { }
                runCatching { NotificationManagerCompat.from(context).cancelAll() }.onFailure { }
                android.os.Process.killProcess(android.os.Process.myPid())
                return
            }
        }
        val sessionId = intent.getStringExtra(IncomingNotifier.EXTRA_SESSION_ID) ?: return
        when (intent.action) {
            IncomingNotifier.ACTION_ACCEPT -> container.acceptIncoming(sessionId)
            IncomingNotifier.ACTION_DECLINE -> container.declineIncoming(sessionId)
        }
        runCatching {
            context.getSystemService(NotificationManager::class.java)
                .cancel(IncomingNotifier.idFor(sessionId))
        }.onFailure { }
    }

    companion object {
        const val ACTION_CANCEL_ALL = "com.chikika.ultrasend.action.CANCEL_ALL"
        const val ACTION_STOP_SERVICE = "com.chikika.ultrasend.action.STOP_SERVICE"
        const val ACTION_DISMISS_TRANSFER_PROGRESS = "com.chikika.ultrasend.action.DISMISS_TRANSFER_PROGRESS"
        const val ACTION_CLOSE_APP = "com.chikika.ultrasend.action.CLOSE_APP"
    }
}
