package com.chikika.ultrasend.ui

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.chikika.ultrasend.AppContainer
import com.chikika.ultrasend.ServerState
import com.chikika.ultrasend.UltraSendApp
import com.chikika.ultrasend.data.IncomingPrompt
import com.chikika.ultrasend.data.TransferDirection
import com.chikika.ultrasend.data.TransferFile
import com.chikika.ultrasend.data.TransferFileStatus
import com.chikika.ultrasend.data.TransferSession
import com.chikika.ultrasend.data.TransferStatus
import com.chikika.ultrasend.core.PeerDevice
import com.chikika.ultrasend.core.sha256Hex
import kotlinx.coroutines.launch
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UltraSendRoot() {
    val context = LocalContext.current
    val container = remember { UltraSendApp.container(context) }
    val peers by container.peers.collectAsStateWithLifecycle()
    val transfers by container.transfers.transfers.collectAsStateWithLifecycle()
    val incoming by container.transfers.incoming.collectAsStateWithLifecycle()
    val serverState by container.serverState.collectAsStateWithLifecycle()
    val alias by container.settings.alias.collectAsStateWithLifecycle()
    val pin by container.settings.pin.collectAsStateWithLifecycle()
    val quickSave by container.settings.quickSave.collectAsStateWithLifecycle()

    var showSettings by rememberSaveable { mutableStateOf(false) }
    var pendingUris by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var showPeerSheet by remember { mutableStateOf(false) }
    var targetPeer by remember { mutableStateOf<PeerDevice?>(null) }
    var selectedTransferId by remember { mutableStateOf<String?>(null) }
    var pinDraft by remember { mutableStateOf("") }
    var showAddDialog by remember { mutableStateOf(false) }
    var addHost by rememberSaveable { mutableStateOf("") }
    var addPort by rememberSaveable { mutableStateOf("53317") }
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    fun sendTo(peer: PeerDevice, uris: List<Uri>, pin: String? = null) {
        if (uris.isEmpty()) return
        container.transfers.send(peer, uris, pin)
        scope.launch { snackbarHostState.showSnackbar("正在发送给 ${peer.alias}") }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        val picked = uris.take(20)
        if (picked.isEmpty()) return@rememberLauncherForActivityResult
        val peer = targetPeer
        targetPeer = null
        if (peer != null) {
            sendTo(peer, picked)
        } else if (peers.isEmpty()) {
            scope.launch { snackbarHostState.showSnackbar("未发现附近设备，请稍后再试") }
        } else {
            pendingUris = picked
            showPeerSheet = true
        }
    }

    if (showSettings) {
        BackHandler { showSettings = false }
        SettingsScreen(
            alias = alias,
            pin = pin,
            quickSave = quickSave,
            fingerprint = container.identity.fingerprint,
            port = serverState.port,
            onBack = { showSettings = false },
            onAliasChange = container.settings::setAlias,
            onPinChange = container.settings::setPin,
            onQuickSaveChange = container.settings::setQuickSave,
        )
    } else {
        HomeScreen(
            alias = alias,
            peers = peers,
            transfers = transfers,
            serverState = serverState,
            onOpenSettings = { showSettings = true },
            onRefresh = {
                container.announce()
                scope.launch { snackbarHostState.showSnackbar("正在搜索附近设备…") }
            },
            onPickFiles = {
                targetPeer = null
                picker.launch(arrayOf("*/*"))
            },
            onSendToPeer = { peer ->
                targetPeer = peer
                picker.launch(arrayOf("*/*"))
            },
            onShowTransfer = { selectedTransferId = it },
            onCancelTransfer = container::cancelTransfer,
            onAddDevice = { showAddDialog = true },
            snackbarHostState = snackbarHostState,
        )
    }

    if (showAddDialog) {
        AlertDialog(
            onDismissRequest = { showAddDialog = false },
            title = { Text("通过 IP 添加设备") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "对方的 IP 地址与端口（默认 53317）",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = addHost,
                        onValueChange = { addHost = it.trim() },
                        label = { Text("IP 地址") },
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = addPort,
                        onValueChange = { addPort = it.filter(Char::isDigit).take(5) },
                        label = { Text("端口") },
                        singleLine = true,
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val host = addHost.trim()
                        val port = addPort.toIntOrNull() ?: 53317
                        if (host.isNotEmpty()) {
                            showAddDialog = false
                            container.addDevice(host, port) { ok ->
                                scope.launch {
                                    snackbarHostState.showSnackbar(if (ok) "设备已添加" else "无法连接到该设备")
                                }
                            }
                        }
                    }
                ) { Text("添加") }
            },
            dismissButton = { TextButton(onClick = { showAddDialog = false }) { Text("取消") } },
        )
    }

    if (showPeerSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(onDismissRequest = { showPeerSheet = false }, sheetState = sheetState) {
            Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 24.dp)) {
                Text("发送到", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = pinDraft,
                    onValueChange = { pinDraft = it.filter(Char::isDigit).take(6) },
                    label = { Text("对方 PIN（如未设置可留空）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(12.dp))
                peers.forEach { peer ->
                    Surface(
                        onClick = {
                            showPeerSheet = false
                            sendTo(peer, pendingUris, pinDraft.ifBlank { null })
                            pendingUris = emptyList()
                        },
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                    ) {
                        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                            DeviceAvatar(peer)
                            Spacer(Modifier.width(14.dp))
                            Column(Modifier.weight(1f)) {
                                Text(peer.alias, style = MaterialTheme.typography.titleMedium)
                                Text(peer.displayModel, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Icon(Icons.Rounded.Send, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }
        }
    }

    incoming?.let { prompt ->
        IncomingDialog(
            prompt = prompt,
            onAccept = { container.transfers.respondToIncoming(prompt.request.files.keys) },
            onDecline = { container.transfers.respondToIncoming(null) },
        )
    }

    val selected = transfers.firstOrNull { it.id == selectedTransferId }
    if (selected != null) {
        TransferDetailDialog(
            transfer = selected,
            onDismiss = { selectedTransferId = null },
            onCancel = { container.cancelTransfer(selected.id) },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HomeScreen(
    alias: String,
    peers: List<PeerDevice>,
    transfers: List<TransferSession>,
    serverState: ServerState,
    onOpenSettings: () -> Unit,
    onRefresh: () -> Unit,
    onPickFiles: () -> Unit,
    onSendToPeer: (PeerDevice) -> Unit,
    onShowTransfer: (String) -> Unit,
    onCancelTransfer: (String) -> Unit,
    onAddDevice: () -> Unit,
    snackbarHostState: SnackbarHostState,
) {
    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("UltraSend", fontWeight = FontWeight.SemiBold)
                        Text(
                            if (serverState.running) "在线 · 端口 ${serverState.port}" else "服务未启动",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (serverState.running) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                        )
                    }
                },
                actions = {
                    IconButton(onClick = onAddDevice) {
                        Icon(Icons.Rounded.Add, contentDescription = "通过 IP 添加")
                    }
                    IconButton(onClick = onRefresh) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "刷新")
                    }
                    IconButton(onClick = onOpenSettings) {
                        Icon(Icons.Rounded.Settings, contentDescription = "设置")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onPickFiles,
                icon = { Icon(Icons.Rounded.UploadFile, contentDescription = null) },
                text = { Text("发送文件") },
            )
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
                StatusCard(alias = alias, serverState = serverState, peerCount = peers.size)
            }

            item {
                SectionHeader(title = "附近设备", count = peers.size, onRefresh = onRefresh)
            }

            if (peers.isEmpty()) {
                item { EmptyDevices() }
            } else {
                items(peers, key = { it.fingerprint }) { peer ->
                    DeviceRow(peer = peer, onClick = { onSendToPeer(peer) })
                }
            }

            if (transfers.isNotEmpty()) {
                item {
                    Spacer(Modifier.height(8.dp))
                    SectionHeader(title = "传输记录", count = transfers.size, onRefresh = null)
                }
                items(transfers, key = { it.id }) { transfer ->
                    TransferRow(
                        transfer = transfer,
                        onClick = { onShowTransfer(transfer.id) },
                        onCancel = { onCancelTransfer(transfer.id) },
                    )
                }
            }
        }
    }
}

@Composable
private fun StatusCard(alias: String, serverState: ServerState, peerCount: Int) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .then(Modifier)
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.12f),
                        shape = CircleShape,
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        Icon(
                            Icons.Rounded.Wifi,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(10.dp),
                        )
                    }
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(alias, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                    Text(
                        if (serverState.running) "本机已就绪，可被发现" else (serverState.error ?: "服务未启动"),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                Text(
                    "$peerCount",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                )
            }
            if (serverState.addresses.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                Text(
                    serverState.addresses.joinToString("  ·  ") { "$it:${serverState.port}" },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.7f),
                )
            }
        }
    }
}

@Composable
private fun SectionHeader(title: String, count: Int, onRefresh: (() -> Unit)?) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = 8.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.width(8.dp))
        Text(
            count.toString(),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.weight(1f))
        if (onRefresh != null && count == 0) {
            TextButton(onClick = onRefresh) { Text("搜索") }
        }
    }
}

@Composable
private fun EmptyDevices() {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 36.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            Icons.Rounded.Devices,
            contentDescription = null,
            modifier = Modifier.size(56.dp),
            tint = MaterialTheme.colorScheme.outline,
        )
        Spacer(Modifier.height(12.dp))
        Text("正在搜索附近设备", style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(4.dp))
        Text(
            "请确保双方连接同一 Wi-Fi，且对方已打开 LocalSend",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun DeviceRow(peer: PeerDevice, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            DeviceAvatar(peer)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    peer.alias,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    "${peer.displayModel} · ${peer.host}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(
                Icons.Rounded.Send,
                contentDescription = "发送",
                tint = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

@Composable
private fun DeviceAvatar(peer: PeerDevice) {
    val icon: ImageVector = when (peer.deviceType.lowercase()) {
        "mobile" -> Icons.Rounded.PhoneAndroid
        "web" -> Icons.Rounded.Public
        "headless", "server" -> Icons.Rounded.Computer
        else -> Icons.Rounded.Computer
    }
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        shape = CircleShape,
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

@Composable
private fun TransferRow(transfer: TransferSession, onClick: () -> Unit, onCancel: () -> Unit) {
    val total = transfer.files.sumOf { it.size }.coerceAtLeast(1)
    val done = transfer.files.sumOf { it.progress }.coerceAtMost(total)
    val active = transfer.status == TransferStatus.ACTIVE || transfer.status == TransferStatus.PREPARING ||
        transfer.status == TransferStatus.WAITING
    val statusIcon = when (transfer.status) {
        TransferStatus.COMPLETED -> Icons.Rounded.CheckCircle
        TransferStatus.FAILED -> Icons.Rounded.ErrorOutline
        TransferStatus.CANCELLED, TransferStatus.DECLINED -> Icons.Rounded.Cancel
        else -> if (transfer.direction == TransferDirection.SEND) Icons.Rounded.UploadFile else Icons.Rounded.Download
    }
    val statusColor = when (transfer.status) {
        TransferStatus.COMPLETED -> MaterialTheme.colorScheme.primary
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
                        (if (transfer.direction == TransferDirection.SEND) "发送给 " else "来自 ") + transfer.peerName,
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
                        Icon(Icons.Rounded.Cancel, contentDescription = "取消")
                    }
                }
            }
            if (active || transfer.status == TransferStatus.FAILED) {
                Spacer(Modifier.height(10.dp))
                LinearProgressIndicator(
                    progress = { done.toFloat() / total.toFloat() },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun IncomingDialog(prompt: IncomingPrompt, onAccept: () -> Unit, onDecline: () -> Unit) {
    val files = prompt.request.files.values.toList()
    AlertDialog(
        onDismissRequest = onDecline,
        properties = DialogProperties(dismissOnClickOutside = false),
        icon = { Icon(Icons.Rounded.Download, contentDescription = null) },
        title = { Text("接收 ${files.size} 个文件") },
        text = {
            Column {
                Text(
                    "来自 ${prompt.request.sender.alias}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))
                Column(
                    Modifier
                        .heightIn(max = 240.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    files.sortedBy { it.fileName.lowercase() }.forEach { file ->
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
        confirmButton = { Button(onClick = onAccept) { Text("接收") } },
        dismissButton = { TextButton(onClick = onDecline) { Text("拒绝") } },
    )
}

@Composable
private fun TransferDetailDialog(transfer: TransferSession, onDismiss: () -> Unit, onCancel: () -> Unit) {
    val active = transfer.status == TransferStatus.ACTIVE || transfer.status == TransferStatus.WAITING ||
        transfer.status == TransferStatus.PREPARING
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text((if (transfer.direction == TransferDirection.SEND) "发送给 " else "来自 ") + transfer.peerName) },
        text = {
            Column(
                Modifier
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                Text(transferSummary(transfer), color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(14.dp))
                transfer.files.forEach { file ->
                    TransferFileRow(file)
                    Spacer(Modifier.height(12.dp))
                }
                if (transfer.error != null) {
                    Text(transfer.error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } },
        dismissButton = if (active) {
            { TextButton(onClick = onCancel) { Text("取消传输") } }
        } else null,
    )
}

@Composable
private fun TransferFileRow(file: TransferFile) {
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
            Text(
                when (file.status) {
                    TransferFileStatus.DONE -> "完成"
                    TransferFileStatus.FAILED -> "失败"
                    else -> "${(fraction * 100).toInt()}%"
                },
                style = MaterialTheme.typography.labelSmall,
                color = if (file.status == TransferFileStatus.FAILED) MaterialTheme.colorScheme.error
                else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(4.dp))
        LinearProgressIndicator(
            progress = { fraction },
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(2.dp))
        Text(
            "${formatBytes(file.progress)} / ${formatBytes(file.size)}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsScreen(
    alias: String,
    pin: String,
    quickSave: Boolean,
    fingerprint: String,
    port: Int,
    onBack: () -> Unit,
    onAliasChange: (String) -> Unit,
    onPinChange: (String) -> Unit,
    onQuickSaveChange: (Boolean) -> Unit,
) {
    var aliasDraft by rememberSaveable(alias) { mutableStateOf(alias) }
    var pinDraft by rememberSaveable(pin) { mutableStateOf(pin) }
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("设置") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Rounded.ArrowBack, contentDescription = "返回")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
            )
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("设备信息", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    OutlinedTextField(
                        value = aliasDraft,
                        onValueChange = { aliasDraft = it },
                        label = { Text("设备名称") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { onAliasChange(aliasDraft) }) { Text("保存名称") }
                        Text(
                            "${context.packageName} · v0.1.0",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.align(Alignment.CenterVertically),
                        )
                    }
                    HorizontalDivider()
                    Text("证书指纹", style = MaterialTheme.typography.labelLarge)
                    Text(
                        fingerprint.chunked(8).joinToString(" ").take(140),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    TextButton(onClick = { clipboard.setText(AnnotatedString(fingerprint)) }) {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("复制指纹")
                    }
                }
            }

            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Lock, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("接收 PIN", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    }
                    Text(
                        "设置后，发送方需要输入 PIN 才能向你发送文件。留空表示不启用。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = pinDraft,
                        onValueChange = { pinDraft = it.filter(Char::isDigit).take(6) },
                        label = { Text("6 位数字 PIN") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedButton(onClick = { onPinChange(pinDraft) }) { Text("保存 PIN") }
                }
            }

            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("接收", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("自动保存", style = MaterialTheme.typography.bodyLarge)
                            Text(
                                "文件保存到 下载/UltraSend",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(checked = quickSave, onCheckedChange = onQuickSaveChange)
                    }
                    Text(
                        "端口 $port · 协议 2.2 · 双向 TLS",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

private fun transferSummary(transfer: TransferSession): String {
    val total = transfer.files.sumOf { it.size }
    val done = transfer.files.sumOf { it.progress }
    return when (transfer.status) {
        TransferStatus.PREPARING -> "正在建立连接…"
        TransferStatus.WAITING -> "等待确认…"
        TransferStatus.ACTIVE -> "传输中 · ${formatBytes(done)} / ${formatBytes(total)}"
        TransferStatus.COMPLETED -> "已完成 · ${formatBytes(total)}"
        TransferStatus.DECLINED -> transfer.error ?: "对方已拒绝"
        TransferStatus.CANCELLED -> "已取消"
        TransferStatus.FAILED -> transfer.error ?: "传输失败"
    }
}

internal fun formatBytes(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    val units = arrayOf("KB", "MB", "GB", "TB")
    var value = bytes.toDouble()
    var index = -1
    while (value >= 1024 && index < units.lastIndex) {
        value /= 1024
        index++
    }
    return String.format(Locale.US, if (value >= 100 || index == 0) "%.0f %s" else "%.1f %s", value, units[index])
}