@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3WindowSizeClassApi::class)

package com.chikika.ultrasend.ui
import androidx.compose.material3.windowsizeclass.ExperimentalMaterial3WindowSizeClassApi

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.chikika.ultrasend.R
import com.chikika.ultrasend.data.IncomingPrompt
import com.chikika.ultrasend.data.PinPrompt
import com.chikika.ultrasend.data.TransferDirection
import com.chikika.ultrasend.data.TransferError
import com.chikika.ultrasend.data.TransferFile
import com.chikika.ultrasend.data.TransferFileStatus
import com.chikika.ultrasend.data.TransferSession
import com.chikika.ultrasend.data.TransferStatus
import com.chikika.ultrasend.util.formatBytes

@Composable
internal fun IncomingDialog(prompt: IncomingPrompt, onAccept: () -> Unit, onDecline: () -> Unit) {
    val files = remember(prompt) { prompt.request.files.values.toList() }
    AlertDialog(
        onDismissRequest = onDecline,
        properties = DialogProperties(dismissOnClickOutside = false),
        icon = { Icon(Icons.Rounded.Download, contentDescription = null) },
        title = {
            Text(pluralStringResource(R.plurals.incoming_title_files, files.size, files.size))
        },
        text = {
            Column {
                Text(
                    stringResource(R.string.incoming_from, prompt.request.sender.alias),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))
                Column(
                    Modifier
                        .heightIn(max = 240.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    val sortedFiles = remember(files) { files.sortedBy { it.fileName.lowercase() } }
                    sortedFiles.forEach { file ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                Icons.Rounded.Folder,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                file.fileName,
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                formatBytes(file.size),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = { Button(onClick = onAccept) { Text(stringResource(R.string.action_accept)) } },
        dismissButton = { TextButton(onClick = onDecline) { Text(stringResource(R.string.action_decline)) } },
    )
}

@Composable
internal fun PinDialog(prompt: PinPrompt, onSubmit: (String) -> Unit, onDismiss: () -> Unit) {
    var pin by rememberSaveable(prompt.transferId) { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.pin_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    stringResource(R.string.pin_message, prompt.peerName),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = pin,
                    onValueChange = { pin = it.filter(Char::isDigit).take(6) },
                    label = { Text(stringResource(R.string.pin_hint)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(onClick = { onSubmit(pin) }, enabled = pin.isNotBlank()) {
                Text(stringResource(R.string.pin_send))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        },
    )
}

@Composable
internal fun TransferDetailDialog(transfer: TransferSession, onDismiss: () -> Unit, onCancel: () -> Unit) {
    val context = LocalContext.current
    val active = transfer.isActive
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(transferTitle(transfer)) },
        text = {
            Column(
                Modifier
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                Text(transferSummary(transfer), color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(14.dp))
                transfer.files.forEach { file ->
                    TransferFileRow(
                        file = file,
                        onOpen = if (file.savedUri != null) {
                            { openSavedFile(context, file) }
                        } else null,
                    )
                    Spacer(Modifier.height(12.dp))
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_close)) } },
        dismissButton = if (active) {
            { TextButton(onClick = onCancel) { Text(stringResource(R.string.action_cancel_transfer)) } }
        } else null,
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun TransferFileRow(file: TransferFile, onOpen: (() -> Unit)?) {
    val fraction = if (file.size > 0) (file.progress.toFloat() / file.size).coerceIn(0f, 1f) else 0f
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                file.name,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            if (onOpen != null) {
                IconButton(onClick = onOpen) {
                    Icon(
                        Icons.AutoMirrored.Rounded.OpenInNew,
                        contentDescription = stringResource(R.string.action_open),
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
            } else {
                Text(
                    when (file.status) {
                        TransferFileStatus.DONE -> stringResource(R.string.transfer_file_done)
                        TransferFileStatus.FAILED -> stringResource(R.string.transfer_file_failed)
                        else -> stringResource(R.string.transfer_file_percent, (fraction * 100).toInt())
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (file.status == TransferFileStatus.FAILED) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        if (file.status == TransferFileStatus.ACTIVE) {
            LinearWavyProgressIndicator(
                progress = { fraction },
                modifier = Modifier.fillMaxWidth(),
            )
        } else {
            LinearProgressIndicator(
                progress = { fraction },
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Spacer(Modifier.height(2.dp))
        Text(
            stringResource(R.string.transfer_file_progress, formatBytes(file.progress), formatBytes(file.size)),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
internal fun transferTitle(transfer: TransferSession): String {
    return if (transfer.direction == TransferDirection.SEND) {
        stringResource(R.string.transfer_to, transfer.peerName)
    } else {
        stringResource(R.string.transfer_from, transfer.peerName)
    }
}

@Composable
internal fun transferSummary(transfer: TransferSession): String {
    val total = transfer.files.sumOf { it.size }
    val done = transfer.files.sumOf { it.progress }
    return when (transfer.status) {
        TransferStatus.PREPARING -> stringResource(R.string.transfer_preparing)
        TransferStatus.WAITING -> stringResource(R.string.transfer_waiting)
        TransferStatus.WAITING_PIN -> stringResource(R.string.transfer_waiting_pin)
        TransferStatus.ACTIVE -> if (transfer.speed > 0) {
            stringResource(
                R.string.transfer_active_speed,
                formatBytes(done),
                formatBytes(total),
                formatBytes(transfer.speed),
            )
        } else {
            stringResource(
                R.string.transfer_active,
                formatBytes(done),
                formatBytes(total),
            )
        }
        TransferStatus.COMPLETED -> stringResource(R.string.transfer_completed, formatBytes(total))
        TransferStatus.PARTIAL -> stringResource(R.string.transfer_partial, formatBytes(done), formatBytes(total))
        TransferStatus.DECLINED -> transfer.error?.let { errorText(it) } ?: stringResource(R.string.transfer_declined)
        TransferStatus.CANCELLED -> transfer.error?.let { errorText(it) } ?: stringResource(R.string.transfer_cancelled)
        TransferStatus.FAILED -> transfer.error?.let { errorText(it) } ?: stringResource(R.string.transfer_failed)
    }
}

@Composable
internal fun errorText(error: TransferError): String = stringResource(
    when (error) {
        TransferError.DECLINED -> R.string.error_declined
        TransferError.BUSY -> R.string.error_busy
        TransferError.PIN_REQUIRED -> R.string.error_pin
        TransferError.NO_RESPONSE -> R.string.error_no_response
        TransferError.NO_FILES -> R.string.error_no_files
        TransferError.CONNECTION -> R.string.error_connection
        TransferError.TRANSFER_FAILED -> R.string.error_transfer_failed
        TransferError.CANCELLED_BY_PEER -> R.string.error_cancelled_by_peer
        TransferError.INTEGRITY -> R.string.error_integrity
        TransferError.UNKNOWN -> R.string.error_unknown
    }
)

private fun openSavedFile(context: Context, file: TransferFile) {
    val uri = file.savedUri ?: return
    val intent = Intent(Intent.ACTION_VIEW)
        .setDataAndType(Uri.parse(uri), file.mime)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    runCatching {
        context.startActivity(
            Intent.createChooser(intent, context.getString(R.string.file_chooser_title))
        )
    }.onFailure {
        Toast.makeText(context, R.string.no_app_for_file, Toast.LENGTH_SHORT).show()
    }
}
