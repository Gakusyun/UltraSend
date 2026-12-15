package com.chikika.ultrasend

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Environment
import android.util.Log
import androidx.core.content.FileProvider
import com.chikika.ultrasend.core.sha256Hex
import java.io.File

/**
 * Debug-only hooks for the dual-device adb smoke test. Never shipped in release.
 */
class DebugHarnessReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val container = UltraSendApp.container(context)
        when (intent.action) {
            ACTION_ENABLE -> {
                container.setServiceEnabled(true)
                container.announce()
                Log.i(TAG, "service enabled")
            }

            ACTION_DUMP -> {
                val peers = container.peers.value.joinToString { peer ->
                    "${peer.alias}@${peer.host}:${peer.port}(${peer.protocol})"
                }
                val transfers = container.transfers.transfers.value.joinToString { session ->
                    "${session.id}:${session.status}"
                }
                Log.i(
                    TAG,
                    "self=${container.fingerprint.value} state=${container.serverState.value} " +
                        "peers=[$peers] transfers=[$transfers]",
                )
            }

            ACTION_SEND -> {
                val peer = container.peers.value.firstOrNull()
                if (peer == null) {
                    Log.w(TAG, "no peer discovered yet")
                    return
                }
                val dir = File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "UltraSend")
                dir.mkdirs()
                val file = File(dir, "smoke-${System.currentTimeMillis()}.txt")
                file.writeText("UltraSend smoke payload ${file.name}\n")
                val uri = FileProvider.getUriForFile(
                    context,
                    "${BuildConfig.APPLICATION_ID}.files",
                    file,
                )
                val transferId = container.transfers.send(peer, listOf(uri))
                Log.i(
                    TAG,
                    "send=$transferId to=${peer.alias} name=${file.name} sha256=${sha256Hex(file.readBytes())}",
                )
            }
        }
    }

    companion object {
        private const val TAG = "DebugHarness"
        const val ACTION_ENABLE = "com.chikika.ultrasend.debug.ENABLE"
        const val ACTION_DUMP = "com.chikika.ultrasend.debug.DUMP"
        const val ACTION_SEND = "com.chikika.ultrasend.debug.SEND"
    }
}
