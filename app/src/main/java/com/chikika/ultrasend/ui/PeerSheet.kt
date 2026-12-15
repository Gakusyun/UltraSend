@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3WindowSizeClassApi::class)

package com.chikika.ultrasend.ui
import androidx.compose.material3.windowsizeclass.ExperimentalMaterial3WindowSizeClassApi
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.chikika.ultrasend.R
import com.chikika.ultrasend.core.PeerDevice

@Composable
internal fun PeerSheet(
    peers: List<PeerDevice>,
    hasContent: Boolean,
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
        val sortedPeers = remember(peers, favorites) {
            peers.sortedWith(
                compareByDescending<PeerDevice> { it.fingerprint.uppercase() in favorites }
                    .thenBy { it.alias.lowercase() }
            )
        }
        sortedPeers.forEach { peer ->
            DeviceListItem(
                peer = peer,
                favorite = peer.fingerprint.uppercase() in favorites,
                onClick = { if (hasContent) onPeer(peer) },
                onToggleFavorite = { onToggleFavorite(peer) },
                showHost = false,
                sendIconDescription = null,
                singleLineAlias = false,
                modifier = Modifier.padding(vertical = 4.dp),
            )
        }
        if (hasFiles) {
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
}
