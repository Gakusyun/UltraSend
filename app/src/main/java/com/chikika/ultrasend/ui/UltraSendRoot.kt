@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3WindowSizeClassApi::class)

package com.chikika.ultrasend.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FloatingActionButtonMenu
import androidx.compose.material3.FloatingActionButtonMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SheetValue
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.ToggleFloatingActionButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.material3.windowsizeclass.ExperimentalMaterial3WindowSizeClassApi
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.chikika.ultrasend.BuildConfig
import com.chikika.ultrasend.R
import com.chikika.ultrasend.ServerState
import com.chikika.ultrasend.UltraSendApp
import com.chikika.ultrasend.WebShareState
import com.chikika.ultrasend.core.PeerDevice
import com.chikika.ultrasend.data.IncomingPrompt
import com.chikika.ultrasend.data.PinPrompt
import com.chikika.ultrasend.data.TransferDirection
import com.chikika.ultrasend.data.TransferError
import com.chikika.ultrasend.data.TransferFile
import com.chikika.ultrasend.data.TransferFileStatus
import com.chikika.ultrasend.data.TransferSession
import com.chikika.ultrasend.data.TransferStatus
import com.chikika.ultrasend.util.formatBytes
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class Screen { Home, Settings, History }

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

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
    val history by container.history.entries.collectAsStateWithLifecycle()
    val favorites by container.favorites.favorites.collectAsStateWithLifecycle()
    val sharedUris by container.pendingShare.collectAsStateWithLifecycle()

    var showSettings by rememberSaveable { mutableStateOf(false) }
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

    fun sendTo(peer: PeerDevice, uris: List<Uri>) {
        if (uris.isEmpty()) return
        container.transfers.send(peer, uris)
        scope.launch { snackbarHostState.showSnackbar(context.getString(R.string.snack_sending_to, peer.alias)) }
    }

    LaunchedEffect(sharedUris) {
        if (sharedUris.isNotEmpty()) {
            pendingUris = sharedUris.map { it.toString() }
            showPeerSheet = true
            container.consumeSharedUris()
        }
    }

    LaunchedEffect(webShare?.url) {
        if (webShare != null) showWebShare = true
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.size > 20) {
            scope.launch { snackbarHostState.showSnackbar(context.getString(R.string.snack_files_truncated, 20)) }
        }
        val picked = uris.take(20)
        if (picked.isEmpty()) return@rememberLauncherForActivityResult
        val peer = targetFingerprint?.let { fp -> peers.firstOrNull { it.fingerprint == fp } }
        val mode = pickMode
        targetFingerprint = null
        pickMode = PickMode.PEER
        when {
            mode == PickMode.WEB -> container.startWebShare(picked) { ok ->
                scope.launch {
                    if (!ok) snackbarHostState.showSnackbar(context.getString(R.string.snack_web_share_failed))
                }
            }
            peer != null -> sendTo(peer, picked)
            else -> {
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
                    entries = history,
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
                    scope.launch { snackbarHostState.showSnackbar(context.getString(R.string.snack_searching)) }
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
                                scope.launch {
                                    snackbarHostState.showSnackbar(
                                        context.getString(if (ok) R.string.snack_device_added else R.string.snack_connect_failed)
                                    )
                                }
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
        val sheetState = rememberBottomSheetState(
            initialValue = SheetValue.Hidden,
            enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        )
        ModalBottomSheet(
            onDismissRequest = { showPeerSheet = false },
            sheetState = sheetState,
        ) {
            PeerSheet(
                peers = peers,
                hasFiles = pendingUris.isNotEmpty(),
                favorites = favorites,
                onToggleFavorite = { container.favorites.toggle(it.fingerprint) },
                onPeer = { peer ->
                    showPeerSheet = false
                    sendTo(peer, pendingUris.map(Uri::parse))
                    pendingUris = emptyList()
                },
                onBrowserShare = {
                    showPeerSheet = false
                    container.startWebShare(pendingUris.map(Uri::parse)) { ok ->
                        scope.launch {
                            if (!ok) snackbarHostState.showSnackbar(context.getString(R.string.snack_web_share_failed))
                        }
                    }
                    pendingUris = emptyList()
                },
            )
        }
    }

    incoming?.let { prompt ->
        IncomingDialog(
            prompt = prompt,
            onAccept = { container.transfers.acceptIncoming(prompt.request.sessionId) },
            onDecline = { container.transfers.declineIncoming(prompt.request.sessionId) },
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
        val sheetState = rememberBottomSheetState(
            initialValue = SheetValue.Hidden,
            enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        )
        ModalBottomSheet(
            onDismissRequest = { showWebShare = false },
            sheetState = sheetState,
        ) {
            WebShareContent(
                state = webShare!!,
                onCopy = { url ->
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                    clipboard.setPrimaryClip(android.content.ClipData.newPlainText("UltraSend", url))
                    scope.launch { snackbarHostState.showSnackbar(context.getString(R.string.snack_link_copied)) }
                },
                onStop = {
                    container.stopWebShare()
                    showWebShare = false
                },
            )
        }
    }

    if (showWebReceive) {
        val sheetState = rememberBottomSheetState(
            initialValue = SheetValue.Hidden,
            enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        )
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
                onCopy = { url ->
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                    clipboard.setPrimaryClip(android.content.ClipData.newPlainText("UltraSend", url))
                    scope.launch { snackbarHostState.showSnackbar(context.getString(R.string.snack_link_copied)) }
                },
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
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun HomeScreen(
    alias: String,
    peers: List<PeerDevice>,
    transfers: kotlinx.coroutines.flow.StateFlow<List<TransferSession>>,
    serverState: ServerState,
    webShare: WebShareState?,
    onOpenSettings: () -> Unit,
    onRefresh: () -> Unit,
    onPickFiles: () -> Unit,
    onPickForBrowser: () -> Unit,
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
    snackbarHostState: SnackbarHostState,
) {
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
                item { EmptyDevices() }
            } else {
                val sorted = peers.sortedWith(
                    compareByDescending<PeerDevice> { it.fingerprint.uppercase() in favorites }
                        .thenBy { it.alias.lowercase() }
                )
                items(sorted, key = { it.fingerprint }) { peer ->
                    DeviceRow(
                        peer = peer,
                        favorite = peer.fingerprint.uppercase() in favorites,
                        onToggleFavorite = { onToggleFavorite(peer) },
                        onClick = { onSendToPeer(peer) },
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
    Column(
        Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.extraLargeIncreased)
            .background(colors.primaryContainer)
            .padding(horizontal = 24.dp, vertical = 20.dp)
    ) {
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
                style = MaterialTheme.typography.headlineSmall.copy(fontSize = 28.sp),
                color = colors.onPrimaryContainer,
            )
        }
    }
}

/** LocalSend-style short address: only the last segment, e.g. #9 #80 #6. */
private fun addressSuffix(address: String): String {
    val delimiter = if ('.' in address) '.' else ':'
    return "#" + address.substringAfterLast(delimiter, address).take(4)
}

@Composable
private fun WebShareBanner(webShare: WebShareState, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.tertiaryContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(
                Icons.Rounded.Public,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onTertiaryContainer,
            )
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(R.string.web_share_banner),
                    style = MaterialTheme.typography.titleSmallEmphasized,
                )
                Text(
                    pluralStringResource(R.plurals.web_share_file_count, webShare.fileCount, webShare.fileCount),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                )
            }
            Text(
                stringResource(R.string.web_share_banner_desc),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onTertiaryContainer,
            )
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
private fun EmptyDevices() {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 36.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        LoadingIndicator(modifier = Modifier.size(56.dp))
        Spacer(Modifier.height(12.dp))
        Text(
            stringResource(R.string.empty_devices_title),
            style = MaterialTheme.typography.titleSmall,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(4.dp))
        Text(
            stringResource(R.string.empty_devices_hint),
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
private fun TransferDetailHost(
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

@Composable
private fun DeviceRow(
    peer: PeerDevice,
    favorite: Boolean,
    onToggleFavorite: () -> Unit,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier
                    .weight(1f)
                    .padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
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
                        "${peer.deviceModel ?: stringResource(R.string.unknown_device)} · ${peer.host}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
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
            Icon(
                Icons.AutoMirrored.Rounded.Send,
                contentDescription = stringResource(R.string.action_send),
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
    val active = transfer.status == TransferStatus.ACTIVE || transfer.status == TransferStatus.PREPARING ||
        transfer.status == TransferStatus.WAITING || transfer.status == TransferStatus.WAITING_PIN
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
            if (active || transfer.status == TransferStatus.FAILED) {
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

@Composable
private fun IncomingDialog(prompt: IncomingPrompt, onAccept: () -> Unit, onDecline: () -> Unit) {
    val files = prompt.request.files.values.toList()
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
        confirmButton = { Button(onClick = onAccept) { Text(stringResource(R.string.action_accept)) } },
        dismissButton = { TextButton(onClick = onDecline) { Text(stringResource(R.string.action_decline)) } },
    )
}

@Composable
private fun PinDialog(prompt: PinPrompt, onSubmit: (String) -> Unit, onDismiss: () -> Unit) {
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
private fun TransferDetailDialog(transfer: TransferSession, onDismiss: () -> Unit, onCancel: () -> Unit) {
    val context = LocalContext.current
    val active = transfer.status == TransferStatus.ACTIVE || transfer.status == TransferStatus.WAITING ||
        transfer.status == TransferStatus.PREPARING || transfer.status == TransferStatus.WAITING_PIN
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
private fun PeerSheet(
    peers: List<PeerDevice>,
    hasFiles: Boolean,
    favorites: Set<String>,
    onToggleFavorite: (PeerDevice) -> Unit,
    onPeer: (PeerDevice) -> Unit,
    onBrowserShare: () -> Unit,
) {
    Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 24.dp)) {
        Text(
            stringResource(R.string.send_to_title),
            style = MaterialTheme.typography.titleLarge,
        )
        Spacer(Modifier.height(12.dp))
        if (peers.isEmpty()) {
            Text(
                stringResource(R.string.empty_devices_title),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 12.dp),
            )
        }
        peers.sortedWith(
            compareByDescending<PeerDevice> { it.fingerprint.uppercase() in favorites }.thenBy { it.alias.lowercase() }
        ).forEach { peer ->
            Surface(
                onClick = { if (hasFiles) onPeer(peer) },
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
                        Text(
                            peer.deviceModel ?: stringResource(R.string.unknown_device),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = { onToggleFavorite(peer) }) {
                        Icon(
                            if (peer.fingerprint.uppercase() in favorites) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                            contentDescription = stringResource(
                                if (peer.fingerprint.uppercase() in favorites) {
                                    R.string.action_unfavorite
                                } else {
                                    R.string.action_favorite
                                }
                            ),
                            tint = if (peer.fingerprint.uppercase() in favorites) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                    Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                }
            }
        }
        HorizontalDivider(Modifier.padding(vertical = 12.dp))
        Surface(
            onClick = onBrowserShare,
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.tertiaryContainer,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.12f),
                    shape = CircleShape,
                    modifier = Modifier.size(46.dp),
                ) {
                    Icon(
                        Icons.Rounded.Public,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier.padding(12.dp),
                    )
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        stringResource(R.string.web_share_entry),
                        style = MaterialTheme.typography.titleMediumEmphasized,
                    )
                    Text(
                        stringResource(R.string.web_share_entry_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                    )
                }
            }
        }
    }
}

@Composable
private fun WebShareContent(state: WebShareState, onCopy: (String) -> Unit, onStop: () -> Unit) {
    var qr by remember(state.pairUrl) {
        mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null)
    }
    LaunchedEffect(state.pairUrl) {
        qr = withContext(Dispatchers.Default) { generateQrCode(state.pairUrl) }
    }
    Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 28.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                Icons.Rounded.Public,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.width(10.dp))
            Text(
                stringResource(R.string.web_share_title),
                style = MaterialTheme.typography.titleLarge,
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            stringResource(R.string.web_share_desc),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(16.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Surface(
                color = androidx.compose.ui.graphics.Color.White,
                shape = MaterialTheme.shapes.largeIncreased,
                modifier = Modifier.size(156.dp),
            ) {
                qr?.let { bitmap: androidx.compose.ui.graphics.ImageBitmap ->
                    Image(
                        bitmap = bitmap,
                        contentDescription = stringResource(R.string.web_share_scan),
                        modifier = Modifier.padding(10.dp),
                    )
                }
            }
            Spacer(Modifier.width(18.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(R.string.web_share_host),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                SelectionContainer {
                    Text(
                        state.url,
                        style = MaterialTheme.typography.bodyMedium,
                        fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                    )
                }
                Spacer(Modifier.height(14.dp))
                Text(
                    stringResource(R.string.web_share_code_label),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    state.code,
                    style = MaterialTheme.typography.displaySmall,
                    letterSpacing = 6.sp,
                    fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                )
            }
        }
        if (!state.reachableOverWifi) {
            Spacer(Modifier.height(10.dp))
            Text(
                stringResource(R.string.web_share_no_wifi),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            pluralStringResource(R.plurals.web_share_file_count, state.fileCount, state.fileCount),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            stringResource(R.string.link_expiry_hint),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(18.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(onClick = { onCopy(state.pairUrl) }, modifier = Modifier.weight(1f)) {
                Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.web_share_copy))
            }
            OutlinedButton(onClick = onStop, modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.web_share_stop))
            }
        }
    }
}

internal fun generateQrCode(text: String, size: Int = 256): androidx.compose.ui.graphics.ImageBitmap? {
    return runCatching {
        val hints = mapOf(
            EncodeHintType.MARGIN to 1,
            EncodeHintType.CHARACTER_SET to "UTF-8",
        )
        val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, hints)
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val black = android.graphics.Color.BLACK
        val white = android.graphics.Color.WHITE
        val pixels = IntArray(size * size)
        var i = 0
        for (y in 0 until size) {
            for (x in 0 until size) {
                pixels[i++] = if (matrix.get(x, y)) black else white
            }
        }
        bitmap.setPixels(pixels, 0, size, 0, 0, size, size)
        bitmap.asImageBitmap()
    }.getOrNull()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsScreen(
    alias: String,
    pin: String,
    quickSave: Boolean,
    fingerprint: String,
    port: Int,
    serverRunning: Boolean,
    language: String,
    oled: Boolean,
    themeMode: String,
    autoAcceptFavorites: Boolean,
    deviceModel: String,
    deviceType: String,
    onBack: () -> Unit,
    onAliasChange: (String) -> Unit,
    onModelChange: (String) -> Unit,
    onDeviceTypeChange: (String) -> Unit,
    onTogglePin: (Boolean) -> Unit,
    onQuickSaveChange: (Boolean) -> Unit,
    onAutoAcceptFavoritesChange: (Boolean) -> Unit,
    onToggleService: (Boolean) -> Unit,
    onLanguageChange: (String) -> Unit,
    onOledChange: (Boolean) -> Unit,
    onThemeModeChange: (String) -> Unit,
) {
    var aliasDraft by rememberSaveable(alias) { mutableStateOf(alias) }
    var modelDraft by rememberSaveable(deviceModel) { mutableStateOf(deviceModel) }
    var showLanguages by remember { mutableStateOf(false) }
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.settings_back))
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
                .pointerInput(Unit) {
                    detectTapGestures(onTap = { focusManager.clearFocus() })
                }
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            SettingsCard(title = stringResource(R.string.settings_device)) {
                OutlinedTextField(
                    value = aliasDraft,
                    onValueChange = { aliasDraft = it },
                    label = { Text(stringResource(R.string.settings_device_name)) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .onFocusChanged { if (!it.isFocused) onAliasChange(aliasDraft) },
                )
                OutlinedTextField(
                    value = modelDraft,
                    onValueChange = { modelDraft = it },
                    label = { Text(stringResource(R.string.settings_device_model)) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .onFocusChanged { if (!it.isFocused) onModelChange(modelDraft) },
                )
                SettingsChoiceRow(
                    label = stringResource(R.string.settings_device_type),
                    options = listOf(
                        "mobile" to stringResource(R.string.device_type_mobile),
                        "desktop" to stringResource(R.string.device_type_desktop),
                        "web" to stringResource(R.string.device_type_web),
                        "server" to stringResource(R.string.device_type_server),
                    ),
                    selected = deviceType,
                    onSelect = onDeviceTypeChange,
                )
            }

            SettingsCard(title = stringResource(R.string.settings_receive)) {
                SettingsSwitchRow(
                    title = stringResource(R.string.settings_service),
                    description = stringResource(R.string.settings_service_desc),
                    checked = serverRunning,
                    onCheckedChange = onToggleService,
                )
                HorizontalDivider()
                SettingsSwitchRow(
                    title = stringResource(R.string.settings_auto_save),
                    description = stringResource(R.string.settings_auto_save_desc),
                    checked = quickSave,
                    onCheckedChange = onQuickSaveChange,
                )
                HorizontalDivider()
                SettingsSwitchRow(
                    title = stringResource(R.string.settings_auto_accept_favorites),
                    description = stringResource(R.string.settings_auto_accept_favorites_desc),
                    checked = autoAcceptFavorites,
                    onCheckedChange = onAutoAcceptFavoritesChange,
                )
                HorizontalDivider()
                SettingsSwitchRow(
                    title = stringResource(R.string.settings_pin_title),
                    description = stringResource(R.string.settings_pin_desc),
                    checked = pin.isNotEmpty(),
                    onCheckedChange = onTogglePin,
                )
                if (pin.isNotEmpty()) {
                    Text(
                        pin,
                        style = MaterialTheme.typography.displaySmall,
                        letterSpacing = 6.sp,
                        fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                    )
                }
            }

            SettingsCard(title = stringResource(R.string.settings_appearance)) {
                SettingsChoiceRow(
                    label = stringResource(R.string.settings_theme),
                    options = listOf(
                        "system" to stringResource(R.string.theme_system),
                        "light" to stringResource(R.string.theme_light),
                        "dark" to stringResource(R.string.theme_dark),
                    ),
                    selected = themeMode,
                    onSelect = onThemeModeChange,
                )
                HorizontalDivider()
                SettingsSwitchRow(
                    title = stringResource(R.string.settings_oled),
                    description = stringResource(R.string.settings_oled_desc),
                    checked = oled,
                    onCheckedChange = onOledChange,
                )
            }

            SettingsCard(title = stringResource(R.string.settings_language)) {
                Surface(
                    onClick = { showLanguages = true },
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            languageLabel(language, context),
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.weight(1f),
                        )
                        Icon(
                            Icons.Rounded.ChevronRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            SettingsCard(title = stringResource(R.string.settings_about)) {
                Text(
                    stringResource(R.string.settings_version, context.packageName, BuildConfig.VERSION_NAME),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    stringResource(R.string.settings_protocol, port),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                HorizontalDivider()
                Text(
                    stringResource(R.string.settings_fingerprint),
                    style = MaterialTheme.typography.labelLarge,
                )
                Text(
                    fingerprint.chunked(8).joinToString(" "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TextButton(onClick = {
                    scope.launch {
                        clipboard.setClipEntry(ClipEntry(android.content.ClipData.newPlainText("UltraSend", fingerprint)))
                    }
                }) {
                    Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.action_copy_fingerprint))
                }
            }
        }
    }

    if (showLanguages) {
        val options = listOf(
            "" to context.getString(R.string.language_system),
            "en" to "English",
            "zh-CN" to "简体中文",
        )
        AlertDialog(
            onDismissRequest = { showLanguages = false },
            title = { Text(stringResource(R.string.settings_language)) },
            text = {
                Column {
                    options.forEach { (tag, label) ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(MaterialTheme.shapes.medium)
                                .clickable {
                                    showLanguages = false
                                    onLanguageChange(tag)
                                }
                                .padding(vertical = 10.dp, horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(
                                selected = language == tag,
                                onClick = {
                                    showLanguages = false
                                    onLanguageChange(tag)
                                },
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(label, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showLanguages = false }) {
                    Text(stringResource(R.string.action_close))
                }
            },
        )
    }
}

@Composable
private fun SettingsCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                title,
                style = MaterialTheme.typography.titleMediumEmphasized,
            )
            content()
        }
    }
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(
                description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SettingsChoiceRow(
    label: String,
    options: List<Pair<String, String>>,
    selected: String,
    onSelect: (String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge)
        // Custom segmented control: M3's SegmentedButton pins its selection
        // check to the left edge, which makes the selected item look off-centre.
        // Animate the container and the check so taps are not instant swaps.
        Row(
            Modifier
                .fillMaxWidth()
                .clip(MaterialTheme.shapes.large),
        ) {
            options.forEachIndexed { index, (key, text) ->
                val isSelected = selected == key
                val container by animateColorAsState(
                    targetValue = if (isSelected) {
                        MaterialTheme.colorScheme.secondaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHigh
                    },
                    animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec<Color>(),
                    label = "choice-container-$key",
                )
                val content by animateColorAsState(
                    targetValue = if (isSelected) {
                        MaterialTheme.colorScheme.onSecondaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec<Color>(),
                    label = "choice-content-$key",
                )
                Surface(
                    onClick = { onSelect(key) },
                    shape = SegmentedButtonDefaults.itemShape(index = index, count = options.size),
                    color = container,
                    contentColor = content,
                    modifier = Modifier.weight(1f),
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .padding(vertical = 12.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            AnimatedVisibility(
                                visible = isSelected,
                                enter = fadeIn(),
                                exit = fadeOut(),
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        Icons.Rounded.Check,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(Modifier.width(6.dp))
                                }
                            }
                            Text(text, maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}


@Composable
private fun transferTitle(transfer: TransferSession): String {
    return if (transfer.direction == TransferDirection.SEND) {
        stringResource(R.string.transfer_to, transfer.peerName)
    } else {
        stringResource(R.string.transfer_from, transfer.peerName)
    }
}

@Composable
private fun transferSummary(transfer: TransferSession): String {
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
        TransferStatus.DECLINED -> transfer.error?.let { errorText(it) } ?: stringResource(R.string.transfer_declined)
        TransferStatus.CANCELLED -> transfer.error?.let { errorText(it) } ?: stringResource(R.string.transfer_cancelled)
        TransferStatus.FAILED -> transfer.error?.let { errorText(it) } ?: stringResource(R.string.transfer_failed)
    }
}

@Composable
private fun errorText(error: TransferError): String = stringResource(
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

internal fun languageLabel(tag: String, context: Context): String = when (tag) {
    "" -> context.getString(R.string.language_system)
    "en" -> "English"
    "zh-CN" -> "简体中文"
    else -> tag
}


private enum class PickMode { PEER, WEB }
