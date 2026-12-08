@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3WindowSizeClassApi::class)

package com.chikika.ultrasend.ui
import androidx.compose.material3.windowsizeclass.ExperimentalMaterial3WindowSizeClassApi
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chikika.ultrasend.BuildConfig
import com.chikika.ultrasend.R
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SettingsScreen(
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
                if (themeMode != "light") {
                    HorizontalDivider()
                    SettingsSwitchRow(
                        title = stringResource(R.string.settings_oled),
                        description = stringResource(R.string.settings_oled_desc),
                        checked = oled,
                        onCheckedChange = onOledChange,
                    )
                }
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
                    stringResource(
                        R.string.settings_version,
                        context.packageName,
                        BuildConfig.VERSION_NAME,
                        BuildConfig.VERSION_CODE,
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    stringResource(R.string.settings_protocol, port),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                // The fingerprint belongs to the TLS identity, which is only
                // generated while the service is on. Hide it otherwise.
                if (serverRunning) {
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

@Composable
private fun SettingsChoiceRow(
    label: String,
    options: List<Pair<String, String>>,
    selected: String,
    onSelect: (String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge)
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            options.forEachIndexed { index, (key, text) ->
                SegmentedButton(
                    selected = selected == key,
                    onClick = { onSelect(key) },
                    shape = SegmentedButtonDefaults.itemShape(index = index, count = options.size),
                    label = { Text(text, maxLines = 1) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

internal fun languageLabel(tag: String, context: Context): String = when (tag) {
    "" -> context.getString(R.string.language_system)
    "en" -> "English"
    "zh-CN" -> "简体中文"
    else -> tag
}
