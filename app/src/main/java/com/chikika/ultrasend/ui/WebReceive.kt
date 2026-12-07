@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.chikika.ultrasend.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.chikika.ultrasend.R
import com.chikika.ultrasend.WebReceiveState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Entry card on the home screen: other devices send files through a browser. */
@Composable
internal fun WebReceiveCard(active: Boolean, onClick: () -> Unit) {
    val container by animateColorAsState(
        targetValue = if (active) {
            MaterialTheme.colorScheme.secondaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh
        },
        animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec<Color>(),
        label = "receiveCardColor",
    )
    val content = if (active) {
        MaterialTheme.colorScheme.onSecondaryContainer
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    ListItem(
        onClick = onClick,
        leadingContent = {
            Surface(
                color = if (active) {
                    MaterialTheme.colorScheme.primary
                } else {
                    content.copy(alpha = 0.12f)
                },
                shape = CircleShape,
                modifier = Modifier.size(38.dp),
            ) {
                Icon(
                    Icons.Rounded.Download,
                    contentDescription = null,
                    tint = if (active) MaterialTheme.colorScheme.onPrimary else content,
                    modifier = Modifier.padding(9.dp),
                )
            }
        },
        content = {
            Text(
                stringResource(if (active) R.string.web_receive_banner else R.string.web_receive_entry),
                style = MaterialTheme.typography.titleSmallEmphasized,
            )
        },
        supportingContent = {
            Text(
                stringResource(if (active) R.string.web_receive_banner_desc else R.string.web_receive_entry_desc),
                style = MaterialTheme.typography.bodySmall,
            )
        },
        colors = ListItemDefaults.colors(
            containerColor = container,
            contentColor = content,
            supportingContentColor = content,
        ),
        shapes = ListItemDefaults.shapes(shape = MaterialTheme.shapes.large),
        modifier = Modifier.fillMaxWidth(),
    )
}

/** Bottom-sheet content for the receive link: idle until the user starts it. */
@Composable
internal fun WebReceiveContent(
    state: WebReceiveState?,
    autoAccept: Boolean,
    pinEnabled: Boolean,
    onAutoAcceptChange: (Boolean) -> Unit,
    onStart: () -> Unit,
    onCopy: (String) -> Unit,
    onStop: () -> Unit,
) {
    var qr by remember(state?.url) {
        mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null)
    }
    LaunchedEffect(state?.url) {
        val url = state?.url
        qr = if (url == null) null else withContext(Dispatchers.Default) { generateQrCode(url) }
    }
    Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 28.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                Icons.Rounded.Download,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.width(10.dp))
            Text(
                stringResource(R.string.web_receive_title),
                style = MaterialTheme.typography.titleLarge,
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            stringResource(R.string.web_receive_entry_desc),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(16.dp))

        val motionScheme = MaterialTheme.motionScheme
        AnimatedContent(
            targetState = state,
            transitionSpec = {
                (
                    fadeIn(animationSpec = motionScheme.defaultEffectsSpec<Float>()) +
                        scaleIn(initialScale = 0.94f, animationSpec = motionScheme.defaultSpatialSpec<Float>())
                    ) togetherWith fadeOut(animationSpec = motionScheme.fastEffectsSpec<Float>())
            },
            label = "receive-link",
        ) { active ->
            Column {
                if (active != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Surface(
                            color = androidx.compose.ui.graphics.Color.White,
                            shape = MaterialTheme.shapes.largeIncreased,
                            modifier = Modifier.size(156.dp),
                        ) {
                            val bitmap = qr
                            if (bitmap != null) {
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
                                    active.url,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontFamily = FontFamily.Monospace,
                                )
                            }
                            Spacer(Modifier.height(12.dp))
                            SecurityRow(pinRequired = active.pinRequired)
                        }
                    }
                    if (!active.reachableOverWifi) {
                        Spacer(Modifier.height(10.dp))
                        Text(
                            stringResource(R.string.web_share_no_wifi),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                } else {
                    SecurityRow(pinRequired = pinEnabled)
                }

                Spacer(Modifier.height(18.dp))
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                stringResource(R.string.web_receive_auto_accept),
                                style = MaterialTheme.typography.bodyLarge,
                            )
                            Text(
                                stringResource(R.string.web_receive_auto_accept_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(checked = autoAccept, onCheckedChange = onAutoAcceptChange)
                    }
                }
                if (active != null) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        stringResource(R.string.link_expiry_hint),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.height(18.dp))
                if (active == null) {
                    Button(onClick = onStart, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.web_receive_start))
                    }
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(onClick = { onCopy(active.url) }, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.web_share_copy))
                        }
                        OutlinedButton(onClick = onStop, modifier = Modifier.weight(1f)) {
                            Text(stringResource(R.string.web_receive_stop))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SecurityRow(pinRequired: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            if (pinRequired) Icons.Rounded.Lock else Icons.Rounded.LockOpen,
            contentDescription = null,
            modifier = Modifier.size(16.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.width(6.dp))
        Text(
            stringResource(if (pinRequired) R.string.web_receive_pin_note else R.string.web_receive_no_pin),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
