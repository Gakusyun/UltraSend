@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.chikika.ultrasend.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Laptop
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.chikika.ultrasend.R
import com.chikika.ultrasend.core.isHttpLink
import com.chikika.ultrasend.data.IncomingPrompt
import com.chikika.ultrasend.util.formatBytes

/**
 * Full-screen incoming prompt, mirroring LocalSend's ReceivePage. Owns the
 * optional Verify screen so it reuses the exact same component as the device
 * details "info -> verify" flow.
 */
@Composable
internal fun IncomingHost(
    prompt: IncomingPrompt,
    myFingerprint: String,
    onAccept: () -> Unit,
    onDecline: () -> Unit,
    onCopy: (String) -> Unit,
    onOpen: (String) -> Unit,
) {
    var showVerify by remember(prompt.request.sessionId) { mutableStateOf(false) }
    if (showVerify) {
        VerifyScreen(
            myFingerprint = myFingerprint,
            peerFingerprint = prompt.request.senderFingerprint.orEmpty(),
            onBack = { showVerify = false },
        )
        return
    }
    IncomingScreen(
        prompt = prompt,
        onAccept = onAccept,
        onDecline = onDecline,
        onCopy = onCopy,
        onOpen = onOpen,
        onVerify = { showVerify = true },
    )
}

@Composable
private fun IncomingScreen(
    prompt: IncomingPrompt,
    onAccept: () -> Unit,
    onDecline: () -> Unit,
    onCopy: (String) -> Unit,
    onOpen: (String) -> Unit,
    onVerify: () -> Unit,
) {
    val message = prompt.message
    val sender = prompt.request.sender
    val files = remember(prompt) {
        prompt.request.files.values.sortedBy { it.fileName.lowercase() }
    }
    val isLink = remember(message) { message?.let(::isHttpLink) ?: false }
    val canVerify = !prompt.request.senderFingerprint.isNullOrBlank()

    BackHandler { onDecline() }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        Scaffold(containerColor = MaterialTheme.colorScheme.surface) { padding ->
            Column(
                Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(horizontal = 24.dp, vertical = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.SpaceEvenly,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            incomingDeviceIcon(sender.deviceType.orEmpty()),
                            contentDescription = null,
                            modifier = Modifier.size(64.dp),
                            tint = MaterialTheme.colorScheme.onSurface,
                        )
                        Spacer(Modifier.height(10.dp))
                        Text(
                            sender.alias.ifBlank { stringResource(R.string.unknown_device) },
                            style = MaterialTheme.typography.displaySmall,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (!sender.deviceModel.isNullOrBlank()) {
                            Spacer(Modifier.height(12.dp))
                            Surface(
                                shape = MaterialTheme.shapes.medium,
                                color = MaterialTheme.colorScheme.secondaryContainer,
                            ) {
                                Text(
                                    sender.deviceModel!!,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                                )
                            }
                        }
                    }

                    if (message != null) {
                        MessageContent(
                            message = message,
                            isLink = isLink,
                            canVerify = canVerify,
                            onVerify = onVerify,
                            onCopy = { onCopy(message); onAccept() },
                            onOpen = { onOpen(message); onAccept() },
                        )
                    } else {
                        FileContent(
                            files = files.map { it.fileName to it.size },
                            canVerify = canVerify,
                            onVerify = onVerify,
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))
                if (message == null) {
                    Row(
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Button(
                            onClick = onDecline,
                            shape = MaterialTheme.shapes.extraLarge,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.errorContainer,
                                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                            ),
                        ) {
                            Icon(Icons.Rounded.Close, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.action_decline))
                        }
                        Spacer(Modifier.width(20.dp))
                        Button(
                            onClick = onAccept,
                            shape = MaterialTheme.shapes.extraLarge,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            ),
                        ) {
                            Icon(Icons.Rounded.CheckCircle, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.action_accept))
                        }
                    }
                } else {
                    TextButton(onClick = onAccept) {
                        Icon(Icons.Rounded.Close, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.action_close))
                    }
                }
            }
        }
    }
}

@Composable
private fun FileContent(
    files: List<Pair<String, Long>>,
    canVerify: Boolean,
    onVerify: () -> Unit,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            pluralStringResource(R.plurals.receive_subtitle_files, files.size, files.size),
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(20.dp))
        Surface(
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 100.dp, max = 240.dp),
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
            ) {
                files.forEachIndexed { index, (name, size) ->
                    if (index > 0) Spacer(Modifier.height(12.dp))
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            Icons.Rounded.Folder,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.width(12.dp))
                        Text(
                            name,
                            style = MaterialTheme.typography.bodyLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            formatBytes(size),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        if (canVerify) {
            OutlinedButton(onClick = onVerify) {
                Icon(Icons.Rounded.VerifiedUser, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.device_details_verify))
            }
        }
    }
}

@Composable
private fun MessageContent(
    message: String,
    isLink: Boolean,
    canVerify: Boolean,
    onVerify: () -> Unit,
    onCopy: () -> Unit,
    onOpen: () -> Unit,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            stringResource(if (isLink) R.string.receive_subtitle_link else R.string.receive_subtitle_message),
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(20.dp))
        Surface(
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 100.dp, max = 240.dp),
        ) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
            ) {
                SelectionContainer {
                    Text(message, style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (canVerify) {
                OutlinedButton(onClick = onVerify) {
                    Icon(Icons.Rounded.VerifiedUser, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.device_details_verify))
                }
                Spacer(Modifier.width(8.dp))
            }
            FilledTonalButton(onClick = onCopy) {
                Icon(Icons.Rounded.ContentCopy, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.action_copy))
            }
            if (isLink) {
                Spacer(Modifier.width(8.dp))
                Button(onClick = onOpen) {
                    Icon(Icons.Rounded.OpenInNew, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.action_open))
                }
            }
        }
    }
}

private fun incomingDeviceIcon(deviceType: String): ImageVector = when (deviceType.lowercase()) {
    "mobile" -> Icons.Rounded.PhoneAndroid
    "web" -> Icons.Rounded.Public
    else -> Icons.Rounded.Laptop
}
