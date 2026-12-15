@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3WindowSizeClassApi::class)

package com.chikika.ultrasend.ui
import androidx.compose.material3.windowsizeclass.ExperimentalMaterial3WindowSizeClassApi
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetValue
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.material3.windowsizeclass.calculateWindowSizeClass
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.chikika.ultrasend.R
import com.chikika.ultrasend.UltraSendApp
import com.chikika.ultrasend.core.PeerDevice
import kotlinx.coroutines.launch

private enum class Screen { Home, Settings, History }

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun rememberSheetState() = rememberBottomSheetState(
    initialValue = SheetValue.Hidden,
    enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UltraSendRoot() {
    val context = LocalContext.current
    val container = remember { UltraSendApp.container(context) }
    val peers by container.peers.collectAsStateWithLifecycle()
    val incoming by container.transfers.incoming.collectAsStateWithLifecycle()
    val pinPrompt by container.transfers.pinPrompt.collectAsStateWithLifecycle()
    val serverState by container.serverState.collectAsStateWithLifecycle()
    val fingerprint by container.fingerprint.collectAsStateWithLifecycle()
    val alias by container.settings.alias.collectAsStateWithLifecycle()
    val language by container.settings.language.collectAsStateWithLifecycle()
    val oled by container.settings.oled.collectAsStateWithLifecycle()
    val themeMode by container.settings.themeMode.collectAsStateWithLifecycle()
    val autoAcceptFavorites by container.settings.autoAcceptFavorites.collectAsStateWithLifecycle()
    val deviceModel by container.settings.deviceModel.collectAsStateWithLifecycle()
    val deviceType by container.settings.deviceType.collectAsStateWithLifecycle()
    val pin by container.settings.pin.collectAsStateWithLifecycle()
    val quickSave by container.settings.quickSave.collectAsStateWithLifecycle()
    val webShare by container.webShare.collectAsStateWithLifecycle()
    val webSharePending by container.webSharePending.collectAsStateWithLifecycle()
    val webReceive by container.webReceive.collectAsStateWithLifecycle()
    val browserUploadPending by container.browserUploadPending.collectAsStateWithLifecycle()
    val autoAcceptBrowser by container.settings.autoAcceptBrowser.collectAsStateWithLifecycle()
    val favorites by container.favorites.favorites.collectAsStateWithLifecycle()
    val peerLogs by container.peerLogs.collectAsStateWithLifecycle()
    val sharedUris by container.pendingShare.collectAsStateWithLifecycle()
    val sharedText by container.pendingSharedText.collectAsStateWithLifecycle()

    var showSettings by rememberSaveable { mutableStateOf(false) }
    var showTextInput by rememberSaveable { mutableStateOf(false) }
    var pendingText by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingUris by rememberSaveable { mutableStateOf<List<String>>(emptyList()) }
    var showPeerSheet by remember { mutableStateOf(false) }
    var targetFingerprint by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedTransferId by remember { mutableStateOf<String?>(null) }
    var showAddDialog by remember { mutableStateOf(false) }
    var showWebShare by remember { mutableStateOf(false) }
    var showWebReceive by rememberSaveable { mutableStateOf(false) }
    var showHistory by rememberSaveable { mutableStateOf(false) }
    var pickMode by rememberSaveable { mutableStateOf(PickMode.PEER) }
    var addHost by rememberSaveable { mutableStateOf("") }
    var addPort by rememberSaveable { mutableStateOf("53317") }
    var selectedPeer by remember { mutableStateOf<PeerDevice?>(null) }
    var showVerify by rememberSaveable { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    fun openHistoryFile(file: com.chikika.ultrasend.data.HistoryFile) {
        val uri = file.savedUri?.let(Uri::parse) ?: return
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, file.mime)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        runCatching { context.startActivity(intent) }
            .onFailure { Toast.makeText(context, R.string.no_app_for_file, Toast.LENGTH_SHORT).show() }
    }

    fun showSnackbar(message: String) {
        scope.launch { snackbarHostState.showSnackbar(message) }
    }

    fun clipboardManager(): android.content.ClipboardManager =
        context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager

    fun copyLink(url: String) {
        clipboardManager().setPrimaryClip(android.content.ClipData.newPlainText("UltraSend", url))
        showSnackbar(context.getString(R.string.snack_link_copied))
    }

    fun copyText(text: String) {
        clipboardManager().setPrimaryClip(android.content.ClipData.newPlainText("UltraSend", text))
        showSnackbar(context.getString(R.string.snack_text_copied))
    }

    fun readClipboardText(): String? = runCatching {
        clipboardManager().primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()
    }.getOrNull()?.takeIf { it.isNotBlank() }

    fun openTextLink(url: String) {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching {
            context.startActivity(Intent.createChooser(intent, context.getString(R.string.action_open)))
        }.onFailure { showSnackbar(context.getString(R.string.snack_cannot_open_link)) }
    }

    fun startTextFlow(text: String) {
        if (text.isBlank()) return
        pendingUris = emptyList()
        pendingText = text.take(MAX_PENDING_TEXT_CHARS)
        showPeerSheet = true
    }

    fun sendTo(peer: PeerDevice, uris: List<Uri>) {
        if (uris.isEmpty()) return
        container.transfers.send(peer, uris)
        showSnackbar(context.getString(R.string.snack_sending_to, peer.alias))
    }

    fun sendTextTo(peer: PeerDevice, text: String) {
        container.transfers.sendText(peer, text)
        showSnackbar(context.getString(R.string.snack_sending_to, peer.alias))
    }

    LaunchedEffect(sharedUris) {
        if (sharedUris.isNotEmpty()) {
            pendingText = null
            pendingUris = sharedUris.map { it.toString() }
            showPeerSheet = true
            container.consumeSharedUris()
        }
    }

    LaunchedEffect(sharedText) {
        if (!sharedText.isNullOrBlank()) {
            startTextFlow(sharedText!!)
            container.consumeSharedText()
        }
    }

    LaunchedEffect(webShare?.url) {
        if (webShare != null) showWebShare = true
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.size > 20) {
            showSnackbar(context.getString(R.string.snack_files_truncated, 20))
        }
        val picked = uris.take(20)
        if (picked.isEmpty()) return@rememberLauncherForActivityResult
        val peer = targetFingerprint?.let { fp -> peers.firstOrNull { it.fingerprint == fp } }
        val mode = pickMode
        targetFingerprint = null
        pickMode = PickMode.PEER
        when {
            mode == PickMode.WEB -> container.startWebShare(picked) { ok ->
                if (!ok) showSnackbar(context.getString(R.string.snack_web_share_failed))
            }
            peer != null -> sendTo(peer, picked)
            else -> {
                pendingText = null
                pendingUris = picked.map { it.toString() }
                showPeerSheet = true
            }
        }
    }

    val screen = when {
        showSettings -> Screen.Settings
        showHistory -> Screen.History
        else -> Screen.Home
    }
    val widthClass = context.findActivity()?.let { calculateWindowSizeClass(it) }?.widthSizeClass

    // Shared composable for both the compact and the adaptive layouts.
    val screenContent: @Composable () -> Unit = {
        val motionScheme = MaterialTheme.motionScheme
        // Shared-axis style transition: the new screen is on screen from the first
        // frame (it slides in), so taps feel instant while the motion stays smooth.
        AnimatedContent(
            targetState = screen,
            transitionSpec = {
                val forward = targetState.ordinal > initialState.ordinal
                val enter = if (forward) {
                    slideInHorizontally(animationSpec = motionScheme.defaultSpatialSpec<IntOffset>()) { it / 3 }
                } else {
                    slideInHorizontally(animationSpec = motionScheme.defaultSpatialSpec<IntOffset>()) { -it / 3 }
                } + fadeIn(animationSpec = motionScheme.defaultEffectsSpec<Float>())
                val exit = if (forward) {
                    slideOutHorizontally(animationSpec = motionScheme.fastSpatialSpec<IntOffset>()) { -it / 6 }
                } else {
                    slideOutHorizontally(animationSpec = motionScheme.fastSpatialSpec<IntOffset>()) { it / 6 }
                } + fadeOut(animationSpec = motionScheme.fastEffectsSpec<Float>())
                enter togetherWith exit
            },
            label = "screen",
        ) { target ->
        when (target) {
            Screen.Settings -> {
                BackHandler { showSettings = false }
                SettingsScreen(
                    alias = alias,
                    pin = pin,
                    quickSave = quickSave,
                    fingerprint = fingerprint,
                    port = serverState.port,
                    serverRunning = serverState.running,
                    language = language,
                    oled = oled,
                    themeMode = themeMode,
                    autoAcceptFavorites = autoAcceptFavorites,
                    deviceModel = deviceModel,
                    deviceType = deviceType,
                    onBack = { showSettings = false },
                    onAliasChange = container.settings::setAlias,
                    onModelChange = container.settings::setDeviceModel,
                    onDeviceTypeChange = container.settings::setDeviceType,
                    onLanguageChange = { tag ->
                        container.settings.setLanguage(tag)
                        (context as? android.app.Activity)?.recreate()
                    },
                    onOledChange = container.settings::setOled,
                    onThemeModeChange = container.settings::setThemeMode,
                    onAutoAcceptFavoritesChange = container.settings::setAutoAcceptFavorites,
                    onTogglePin = { enabled ->
                        if (enabled) container.settings.enablePin() else container.settings.disablePin()
                    },
                    onQuickSaveChange = container.settings::setQuickSave,
                    onToggleService = container::setServiceEnabled,
                )
            }
            Screen.History -> {
                BackHandler { showHistory = false }
                HistoryScreen(
                    entries = container.history.entries,
                    onLoad = container.history::ensureLoaded,
                    onBack = { showHistory = false },
                    onClear = { container.history.clear() },
                    onOpenFile = ::openHistoryFile,
                )
            }
            Screen.Home -> HomeScreen(
                alias = alias,
                peers = peers,
                transfers = container.transfers.transfers,
                serverState = serverState,
                webShare = webShare,
                onOpenSettings = { showSettings = true },
                onRefresh = {
                    container.announce()
                    showSnackbar(context.getString(R.string.snack_searching))
                },
                onPickFiles = {
                    targetFingerprint = null
                    pickMode = PickMode.PEER
                    picker.launch(arrayOf("*/*"))
                },
                onPickForBrowser = {
                    targetFingerprint = null
                    pickMode = PickMode.WEB
                    picker.launch(arrayOf("*/*"))
                },
                onSendText = { showTextInput = true },
                onSendClipboard = {
                    val text = readClipboardText()
                    if (text == null) {
                        showSnackbar(context.getString(R.string.snack_clipboard_empty))
                    } else {
                        startTextFlow(text)
                    }
                },
                onSendToPeer = { peer ->
                    targetFingerprint = peer.fingerprint
                    picker.launch(arrayOf("*/*"))
                },
                onShowTransfer = { selectedTransferId = it },
                onCancelTransfer = container::cancelTransfer,
                onAddDevice = { showAddDialog = true },
                onShowWebShare = { showWebShare = true },
                onReceiveViaLink = { showWebReceive = true },
                webReceiveActive = webReceive != null,
                onOpenHistory = { showHistory = true },
                favorites = favorites,
                onToggleFavorite = { container.favorites.toggle(it.fingerprint) },
                onDeviceInfo = { selectedPeer = it },
                snackbarHostState = snackbarHostState,
            )
        }
    }
    }

    when (widthClass) {
        WindowWidthSizeClass.Expanded -> {
            Row(Modifier.fillMaxSize()) {
                NavigationRail(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                ) {
                    NavigationRailItem(
                        selected = screen == Screen.Home,
                        onClick = { showSettings = false; showHistory = false },
                        icon = { Icon(Icons.Rounded.Home, contentDescription = null) },
                        label = { Text(stringResource(R.string.nav_home)) },
                    )
                    NavigationRailItem(
                        selected = screen == Screen.History,
                        onClick = { showSettings = false; showHistory = true },
                        icon = { Icon(Icons.Rounded.History, contentDescription = null) },
                        label = { Text(stringResource(R.string.history_title)) },
                    )
                    NavigationRailItem(
                        selected = screen == Screen.Settings,
                        onClick = { showSettings = true; showHistory = false },
                        icon = { Icon(Icons.Rounded.Settings, contentDescription = null) },
                        label = { Text(stringResource(R.string.action_settings)) },
                    )
                }
                Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.TopCenter) {
                    Box(Modifier.fillMaxHeight().widthIn(max = 1040.dp)) { screenContent() }
                }
            }
        }
        WindowWidthSizeClass.Medium -> {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                Box(Modifier.fillMaxHeight().widthIn(max = 1040.dp)) { screenContent() }
            }
        }
        else -> screenContent()
    }

    val detailPeer = selectedPeer
    if (detailPeer != null) {
        BackHandler {
            if (showVerify) showVerify = false else selectedPeer = null
        }
        val motionScheme = MaterialTheme.motionScheme
        AnimatedContent(
            targetState = showVerify,
            transitionSpec = {
                val enter = slideInHorizontally(
                    animationSpec = motionScheme.defaultSpatialSpec<IntOffset>()
                ) { it / 3 } + fadeIn(animationSpec = motionScheme.defaultEffectsSpec<Float>())
                val exit = slideOutHorizontally(
                    animationSpec = motionScheme.fastSpatialSpec<IntOffset>()
                ) { -it / 6 } + fadeOut(animationSpec = motionScheme.fastEffectsSpec<Float>())
                enter togetherWith exit
            },
            label = "peer_detail",
        ) { verifying ->
            if (verifying) {
                VerifyScreen(
                    myFingerprint = fingerprint,
                    peerFingerprint = detailPeer.fingerprint,
                    onBack = { showVerify = false },
                )
            } else {
                DeviceDetailsScreen(
                    peer = detailPeer,
                    favorite = detailPeer.fingerprint.uppercase() in favorites,
                    logs = peerLogs[detailPeer.fingerprint].orEmpty(),
                    onBack = { selectedPeer = null },
                    onToggleFavorite = { container.favorites.toggle(detailPeer.fingerprint) },
                    onVerify = { showVerify = true },
                )
            }
        }
    }

    if (showAddDialog) {
        AlertDialog(
            onDismissRequest = { showAddDialog = false },
            title = { Text(stringResource(R.string.add_device_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        stringResource(R.string.add_device_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = addHost,
                        onValueChange = { addHost = it.trim() },
                        label = { Text(stringResource(R.string.field_ip)) },
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = addPort,
                        onValueChange = { addPort = it.filter(Char::isDigit).take(5) },
                        label = { Text(stringResource(R.string.field_port)) },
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
                                showSnackbar(
                                    context.getString(if (ok) R.string.snack_device_added else R.string.snack_connect_failed)
                                )
                            }
                        }
                    }
                ) { Text(stringResource(R.string.action_add)) }
            },
            dismissButton = {
                TextButton(onClick = { showAddDialog = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }

    if (showPeerSheet) {
        val sheetState = rememberSheetState()
        ModalBottomSheet(
            onDismissRequest = { showPeerSheet = false },
            sheetState = sheetState,
        ) {
            PeerSheet(
                peers = peers,
                hasContent = pendingUris.isNotEmpty() || pendingText != null,
                hasFiles = pendingUris.isNotEmpty(),
                favorites = favorites,
                onToggleFavorite = { container.favorites.toggle(it.fingerprint) },
                onPeer = { peer ->
                    showPeerSheet = false
                    val text = pendingText
                    if (text != null) {
                        sendTextTo(peer, text)
                        pendingText = null
                    } else {
                        sendTo(peer, pendingUris.map(Uri::parse))
                        pendingUris = emptyList()
                    }
                },
                onBrowserShare = {
                    showPeerSheet = false
                    container.startWebShare(pendingUris.map(Uri::parse)) { ok ->
                        if (!ok) showSnackbar(context.getString(R.string.snack_web_share_failed))
                    }
                    pendingUris = emptyList()
                    pendingText = null
                },
            )
        }
    }

    incoming?.let { prompt ->
        IncomingHost(
            prompt = prompt,
            myFingerprint = fingerprint,
            onAccept = {
                if (prompt.message != null) {
                    // The text came through `preview`; accept zero files so the
                    // server answers 204 and nothing is written to Downloads.
                    container.transfers.respondToIncoming(prompt.request.sessionId, emptySet())
                } else {
                    container.transfers.acceptIncoming(prompt.request.sessionId)
                }
            },
            onDecline = { container.transfers.declineIncoming(prompt.request.sessionId) },
            onCopy = ::copyText,
            onOpen = ::openTextLink,
        )
    }

    pinPrompt?.let { prompt ->
        PinDialog(
            prompt = prompt,
            onSubmit = { container.transfers.submitPin(it) },
            onDismiss = { container.transfers.cancelPin() },
        )
    }

    if (webShare != null && webSharePending.isNotEmpty()) {
        val request = webSharePending.first()
        AlertDialog(
            onDismissRequest = { container.denyBrowser(request.clientId) },
            title = { Text(stringResource(R.string.web_access_title)) },
            text = { Text(stringResource(R.string.web_access_text)) },
            confirmButton = {
                Button(onClick = { container.approveBrowser(request.clientId) }) {
                    Text(stringResource(R.string.web_access_allow))
                }
            },
            dismissButton = {
                TextButton(onClick = { container.denyBrowser(request.clientId) }) {
                    Text(stringResource(R.string.web_access_deny))
                }
            },
        )
    }

    TransferDetailHost(
        transfers = container.transfers.transfers,
        selectedId = selectedTransferId,
        onDismiss = { selectedTransferId = null },
        onCancel = container::cancelTransfer,
    )

    if (showWebShare && webShare != null) {
        val sheetState = rememberSheetState()
        ModalBottomSheet(
            onDismissRequest = { showWebShare = false },
            sheetState = sheetState,
        ) {
            WebShareContent(
                state = webShare!!,
                onCopy = ::copyLink,
                onStop = {
                    container.stopWebShare()
                    showWebShare = false
                },
            )
        }
    }

    if (showWebReceive) {
        val sheetState = rememberSheetState()
        ModalBottomSheet(
            onDismissRequest = { showWebReceive = false },
            sheetState = sheetState,
        ) {
            WebReceiveContent(
                state = webReceive,
                autoAccept = autoAcceptBrowser,
                pinEnabled = pin.isNotEmpty(),
                onAutoAcceptChange = container.settings::setAutoAcceptBrowser,
                onStart = { container.startWebReceive() },
                onCopy = ::copyLink,
                onStop = { container.stopWebReceive() },
            )
        }
    }

    browserUploadPending.firstOrNull()?.let { request ->
        AlertDialog(
            onDismissRequest = { container.denyBrowserUpload(request.id) },
            title = { Text(stringResource(R.string.web_receive_approval_title)) },
            text = {
                Text(
                    stringResource(
                        R.string.web_receive_approval_text,
                        context.getString(R.string.browser_peer),
                        request.name,
                    )
                )
            },
            confirmButton = {
                Button(onClick = { container.approveBrowserUpload(request.id) }) {
                    Text(stringResource(R.string.action_accept))
                }
            },
            dismissButton = {
                TextButton(onClick = { container.denyBrowserUpload(request.id) }) {
                    Text(stringResource(R.string.action_decline))
                }
            },
        )
    }
    if (showTextInput) {
        MessageInputDialog(
            onConfirm = { text ->
                showTextInput = false
                startTextFlow(text)
            },
            onDismiss = { showTextInput = false },
        )
    }
}

private enum class PickMode { PEER, WEB }

/** Keeps saved Compose state small even if a large text is shared. */
private const val MAX_PENDING_TEXT_CHARS = 64 * 1024
