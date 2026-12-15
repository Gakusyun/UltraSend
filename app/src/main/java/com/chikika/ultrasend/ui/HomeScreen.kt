@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3WindowSizeClassApi::class)

package com.chikika.ultrasend.ui
import androidx.compose.material3.windowsizeclass.ExperimentalMaterial3WindowSizeClassApi

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.PowerOff
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.Subject
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FloatingActionButtonMenu
import androidx.compose.material3.FloatingActionButtonMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleFloatingActionButton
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.chikika.ultrasend.R
import com.chikika.ultrasend.ServerState
import com.chikika.ultrasend.WebShareState
import com.chikika.ultrasend.core.PeerDevice
import com.chikika.ultrasend.core.shortenHost
import com.chikika.ultrasend.data.TransferDirection
import com.chikika.ultrasend.data.TransferSession
import com.chikika.ultrasend.data.TransferStatus

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun HomeScreen(
    alias: String,
    peers: List<PeerDevice>,
    transfers: kotlinx.coroutines.flow.StateFlow<List<TransferSession>>,
    serverState: ServerState,
    webShare: WebShareState?,
    onOpenSettings: () -> Unit,
    onRefresh: () -> Unit,
    onPickFiles: () -> Unit,
    onPickForBrowser: () -> Unit,
    onSendText: () -> Unit,
    onSendClipboard: () -> Unit,
    onSendToPeer: (PeerDevice) -> Unit,
    onShowTransfer: (String) -> Unit,
    onCancelTransfer: (String) -> Unit,
    onAddDevice: () -> Unit,
    onShowWebShare: () -> Unit,
    onReceiveViaLink: () -> Unit,
    webReceiveActive: Boolean,
    onOpenHistory: () -> Unit,
    favorites: Set<String>,
    onToggleFavorite: (PeerDevice) -> Unit,
    onDeviceInfo: (PeerDevice) -> Unit,
    snackbarHostState: SnackbarHostState,
) {
    val sortedPeers = remember(peers, favorites) {
        peers.sortedWith(
            compareByDescending<PeerDevice> { it.fingerprint.uppercase() in favorites }
                .thenBy { it.alias.lowercase() }
        )
    }
    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        floatingActionButton = {
            var fabExpanded by remember { mutableStateOf(false) }
            FloatingActionButtonMenu(
                expanded = fabExpanded,
                button = {
                    ToggleFloatingActionButton(
                        checked = fabExpanded,
                        onCheckedChange = { fabExpanded = it },
                    ) {
                        Icon(
                            if (fabExpanded) Icons.Rounded.Close else Icons.Rounded.Add,
                            contentDescription = if (fabExpanded) {
                                stringResource(R.string.action_close)
                            } else {
                                stringResource(R.string.action_send_files)
                            },
                        )
                    }
                },
            ) {
                FloatingActionButtonMenuItem(
                    onClick = {
                        fabExpanded = false
                        onSendText()
                    },
                    text = { Text(stringResource(R.string.action_send_text)) },
                    icon = { Icon(Icons.Rounded.Subject, contentDescription = null) },
                )
                FloatingActionButtonMenuItem(
                    onClick = {
                        fabExpanded = false
                        onSendClipboard()
                    },
                    text = { Text(stringResource(R.string.action_send_clipboard)) },
                    icon = { Icon(Icons.Rounded.ContentPaste, contentDescription = null) },
                )
                FloatingActionButtonMenuItem(
                    onClick = {
                        fabExpanded = false
                        onPickForBrowser()
                    },
                    text = { Text(stringResource(R.string.web_share_entry)) },
                    icon = { Icon(Icons.Rounded.Public, contentDescription = null) },
                    containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                    contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                )
                FloatingActionButtonMenuItem(
                    onClick = {
                        fabExpanded = false
                        onPickFiles()
                    },
                    text = { Text(stringResource(R.string.action_send_files)) },
                    icon = { Icon(Icons.Rounded.UploadFile, contentDescription = null) },
                )
            }
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 104.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                HomeHeader(
                    onAddDevice = onAddDevice,
                    onRefresh = onRefresh,
                    onOpenHistory = onOpenHistory,
                    onOpenSettings = onOpenSettings,
                )
            }

            item {
                StatusCard(alias = alias, serverState = serverState)
            }

            if (webShare != null) {
                item {
                    WebShareBanner(webShare = webShare, onClick = onShowWebShare)
                }
            }

            item {
                WebReceiveCard(active = webReceiveActive, onClick = onReceiveViaLink)
            }

            item {
                SectionHeader(
                    title = stringResource(R.string.section_devices),
                    count = peers.size,
                    onRefresh = null,
                )
            }

            if (peers.isEmpty()) {
                item { EmptyDevices(serviceRunning = serverState.running) }
            } else {
                items(sortedPeers, key = { it.fingerprint }) { peer ->
                    DeviceRow(
                        peer = peer,
                        favorite = peer.fingerprint.uppercase() in favorites,
                        onToggleFavorite = { onToggleFavorite(peer) },
                        onClick = { onSendToPeer(peer) },
                        onInfo = { onDeviceInfo(peer) },
                    )
                }
            }

            item {
                TransferSection(
                    transfers = transfers,
                    onShowTransfer = onShowTransfer,
                    onCancelTransfer = onCancelTransfer,
                )
            }
        }
    }
}

@Composable
private fun HomeHeader(
    onAddDevice: () -> Unit,
    onRefresh: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = 12.dp, bottom = 4.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                stringResource(R.string.app_name),
                style = MaterialTheme.typography.displaySmall,
            )
        }
        IconButton(onClick = onAddDevice) {
            Icon(Icons.Rounded.Add, contentDescription = stringResource(R.string.action_add_device))
        }
        IconButton(onClick = onRefresh) {
            Icon(Icons.Rounded.Refresh, contentDescription = stringResource(R.string.action_refresh))
        }
        IconButton(onClick = onOpenHistory) {
            Icon(Icons.Rounded.History, contentDescription = stringResource(R.string.history_title))
        }
        IconButton(onClick = onOpenSettings) {
            Icon(Icons.Rounded.Settings, contentDescription = stringResource(R.string.action_settings))
        }
    }
}

@Composable
private fun StatusCard(alias: String, serverState: ServerState) {
    val colors = MaterialTheme.colorScheme
    Card(
        shape = MaterialTheme.shapes.extraLargeIncreased,
        colors = CardDefaults.cardColors(containerColor = colors.primaryContainer),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(horizontal = 24.dp, vertical = 20.dp)) {
            Text(
                alias,
                style = MaterialTheme.typography.headlineLarge,
                color = colors.onPrimaryContainer,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                if (serverState.running) {
                    stringResource(R.string.status_ready)
                } else {
                    stringResource(R.string.status_offline)
                },
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onPrimaryContainer,
            )
            if (serverState.addresses.isNotEmpty()) {
                Spacer(Modifier.height(14.dp))
                Text(
                    serverState.addresses.joinToString("  ") { addressSuffix(it) },
                    style = MaterialTheme.typography.headlineMedium,
                    color = colors.onPrimaryContainer,
                )
            }
        }
    }
}

/** LocalSend-style short address: last IPv4 octet or last IPv6 hextet + scope. */
private fun addressSuffix(address: String): String {
    val short = if (':' in address) {
        shortenHost(address).removePrefix("::")
    } else {
        address.substringAfterLast('.', address)
    }
    return "#" + short.take(8)
}

@Composable
private fun WebShareBanner(webShare: WebShareState, onClick: () -> Unit) {
    ListItem(
        onClick = onClick,
        leadingContent = {
            Icon(
                Icons.Rounded.Public,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onTertiaryContainer,
            )
        },
        content = {
            Text(
                stringResource(R.string.web_share_banner),
                style = MaterialTheme.typography.titleSmallEmphasized,
            )
        },
        supportingContent = {
            Text(
                pluralStringResource(R.plurals.web_share_file_count, webShare.fileCount, webShare.fileCount),
                style = MaterialTheme.typography.bodySmall,
            )
        },
        trailingContent = {
            Text(
                stringResource(R.string.web_share_banner_desc),
                style = MaterialTheme.typography.labelSmall,
            )
        },
        colors = ListItemDefaults.colors(
            containerColor = MaterialTheme.colorScheme.tertiaryContainer,
            contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
            supportingContentColor = MaterialTheme.colorScheme.onTertiaryContainer,
            trailingContentColor = MaterialTheme.colorScheme.onTertiaryContainer,
        ),
        shapes = ListItemDefaults.shapes(shape = MaterialTheme.shapes.large),
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun SectionHeader(title: String, count: Int, onRefresh: (() -> Unit)?) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = 8.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = MaterialTheme.typography.titleMediumEmphasized)
        Spacer(Modifier.width(8.dp))
        Text(
            count.toString(),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.weight(1f))
        if (onRefresh != null && count == 0) {
            TextButton(onClick = onRefresh) { Text(stringResource(R.string.action_search)) }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun EmptyDevices(serviceRunning: Boolean) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 36.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Keep the same slot in both states so the text stays at the same height.
        Box(Modifier.size(56.dp), contentAlignment = Alignment.Center) {
            if (serviceRunning) {
                LoadingIndicator(modifier = Modifier.size(56.dp))
            } else {
                Icon(
                    Icons.Rounded.PowerOff,
                    contentDescription = null,
                    modifier = Modifier.size(40.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        Text(
            stringResource(
                if (serviceRunning) R.string.empty_devices_title
                else R.string.empty_devices_service_off_title
            ),
            style = MaterialTheme.typography.titleSmall,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(4.dp))
        Text(
            stringResource(
                if (serviceRunning) R.string.empty_devices_hint
                else R.string.empty_devices_service_off_hint
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/**
 * Owns the transfers flow so progress updates only recompose this section
 * instead of the whole screen.
 */
@Composable
private fun TransferSection(
    transfers: kotlinx.coroutines.flow.StateFlow<List<TransferSession>>,
    onShowTransfer: (String) -> Unit,
    onCancelTransfer: (String) -> Unit,
) {
    val list by transfers.collectAsStateWithLifecycle()
    if (list.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Spacer(Modifier.height(8.dp))
        SectionHeader(
            title = stringResource(R.string.section_transfers),
            count = list.size,
            onRefresh = null,
        )
        list.forEach { transfer ->
            TransferRow(
                transfer = transfer,
                onClick = { onShowTransfer(transfer.id) },
                onCancel = { onCancelTransfer(transfer.id) },
            )
        }
    }
}

@Composable
internal fun TransferDetailHost(
    transfers: kotlinx.coroutines.flow.StateFlow<List<TransferSession>>,
    selectedId: String?,
    onDismiss: () -> Unit,
    onCancel: (String) -> Unit,
) {
    if (selectedId == null) return
    val list by transfers.collectAsStateWithLifecycle()
    val selected = list.firstOrNull { it.id == selectedId } ?: return
    TransferDetailDialog(
        transfer = selected,
        onDismiss = onDismiss,
        onCancel = { onCancel(selected.id) },
    )
}

/**
 * Device list row shared by the home list and the peer sheet. The home list
 * shows an info button (the whole row still sends); the peer sheet keeps the
 * send glyph instead.
 */
@Composable
internal fun DeviceListItem(
    peer: PeerDevice,
    favorite: Boolean,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit,
    showHost: Boolean,
    sendIconDescription: String?,
    onInfo: (() -> Unit)? = null,
    singleLineAlias: Boolean = true,
    modifier: Modifier = Modifier,
) {
    ListItem(
        onClick = onClick,
        leadingContent = { DeviceAvatar(peer) },
        content = {
            Text(
                peer.alias,
                style = MaterialTheme.typography.titleMedium,
                maxLines = if (singleLineAlias) 1 else Int.MAX_VALUE,
                overflow = if (singleLineAlias) TextOverflow.Ellipsis else TextOverflow.Clip,
            )
        },
        supportingContent = {
            Text(
                buildString {
                    append(peer.deviceModel ?: stringResource(R.string.unknown_device))
                    if (showHost) append(" · ").append(peer.host)
                },
                style = MaterialTheme.typography.bodySmall,
                maxLines = if (singleLineAlias) 1 else Int.MAX_VALUE,
                overflow = if (singleLineAlias) TextOverflow.Ellipsis else TextOverflow.Clip,
            )
        },
        trailingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onToggleFavorite) {
                    Icon(
                        if (favorite) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                        contentDescription = stringResource(
                            if (favorite) R.string.action_unfavorite else R.string.action_favorite
                        ),
                        tint = if (favorite) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (onInfo != null) {
                    IconButton(onClick = onInfo) {
                        Icon(
                            Icons.Rounded.Info,
                            contentDescription = stringResource(R.string.action_device_info),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                } else {
                    Icon(
                        Icons.AutoMirrored.Rounded.Send,
                        contentDescription = sendIconDescription,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        },
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        shapes = ListItemDefaults.shapes(shape = MaterialTheme.shapes.large),
        modifier = Modifier.fillMaxWidth().then(modifier),
    )
}

@Composable
private fun DeviceRow(
    peer: PeerDevice,
    favorite: Boolean,
    onToggleFavorite: () -> Unit,
    onClick: () -> Unit,
    onInfo: () -> Unit,
) {
    DeviceListItem(
        peer = peer,
        favorite = favorite,
        onClick = onClick,
        onToggleFavorite = onToggleFavorite,
        showHost = true,
        sendIconDescription = stringResource(R.string.action_send),
        onInfo = onInfo,
    )
}

@Composable
internal fun DeviceAvatar(peer: PeerDevice) {
    val icon: ImageVector = when (peer.deviceType.lowercase()) {
        "mobile" -> Icons.Rounded.PhoneAndroid
        "web" -> Icons.Rounded.Public
        "headless", "server" -> Icons.Rounded.Computer
        else -> Icons.Rounded.Computer
    }
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.size(46.dp),
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSecondaryContainer,
            modifier = Modifier.padding(12.dp),
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun TransferRow(transfer: TransferSession, onClick: () -> Unit, onCancel: () -> Unit) {
    val total = transfer.files.sumOf { it.size }.coerceAtLeast(1)
    val done = transfer.files.sumOf { it.progress }.coerceAtMost(total)
    val animatedProgress by androidx.compose.animation.core.animateFloatAsState(
        targetValue = done.toFloat() / total.toFloat(),
        animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec<Float>(),
        label = "transferProgress",
    )
    val active = transfer.isActive
    val statusIcon = when (transfer.status) {
        TransferStatus.COMPLETED -> Icons.Rounded.CheckCircle
        TransferStatus.PARTIAL -> Icons.Rounded.ErrorOutline
        TransferStatus.FAILED -> Icons.Rounded.ErrorOutline
        TransferStatus.CANCELLED, TransferStatus.DECLINED -> Icons.Rounded.Cancel
        else -> if (transfer.direction == TransferDirection.SEND) Icons.Rounded.UploadFile else Icons.Rounded.Download
    }
    val statusColor = when (transfer.status) {
        TransferStatus.COMPLETED -> MaterialTheme.colorScheme.primary
        TransferStatus.PARTIAL -> MaterialTheme.colorScheme.tertiary
        TransferStatus.FAILED -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(statusIcon, contentDescription = null, tint = statusColor, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        transferTitle(transfer),
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        transferSummary(transfer),
                        style = MaterialTheme.typography.bodySmall,
                        color = statusColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (active) {
                    IconButton(onClick = onCancel) {
                        Icon(Icons.Rounded.Cancel, contentDescription = stringResource(R.string.action_cancel_transfer))
                    }
                }
            }
            if (active || transfer.status == TransferStatus.FAILED || transfer.status == TransferStatus.PARTIAL) {
                Spacer(Modifier.height(10.dp))
                if (active) {
                    LinearWavyProgressIndicator(
                        progress = { animatedProgress },
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    LinearProgressIndicator(
                        progress = { animatedProgress },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}
