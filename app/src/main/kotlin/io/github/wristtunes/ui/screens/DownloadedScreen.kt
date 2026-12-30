package io.github.wristtunes.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.material.Button
import androidx.wear.compose.material.ButtonDefaults
import androidx.wear.compose.material.Chip
import androidx.wear.compose.material.ChipDefaults
import androidx.wear.compose.material.CircularProgressIndicator
import androidx.wear.compose.material.Icon
import androidx.wear.compose.material.MaterialTheme
import androidx.wear.compose.material.Text
import androidx.wear.compose.material.dialog.Alert
import androidx.wear.compose.material.dialog.Dialog
import com.google.android.horologist.compose.layout.ScalingLazyColumn
import com.google.android.horologist.compose.layout.ScreenScaffold
import com.google.android.horologist.compose.layout.rememberResponsiveColumnState
import com.google.android.horologist.compose.material.ListHeaderDefaults
import com.google.android.horologist.compose.material.ResponsiveListHeader
import io.github.wristtunes.data.offline.DownloadQueueState
import io.github.wristtunes.data.offline.OfflineCollectionEntity
import io.github.wristtunes.ui.state.OfflineStorageUiState
import io.github.wristtunes.ui.theme.WristTunesPalette
import io.github.wristtunes.ui.util.FormatUtils
import java.io.File

@Composable
fun DownloadedScreen(
    collections: List<OfflineCollectionEntity>,
    storage: OfflineStorageUiState,
    downloadState: DownloadQueueState = DownloadQueueState(),
    canSync: Boolean = false,
    onPlayAllOffline: () -> Unit,
    onOpenCollection: (OfflineCollectionEntity) -> Unit,
    onSyncCollection: (OfflineCollectionEntity) -> Unit = {},
    onCancelDownloads: () -> Unit = {},
    onDeleteCollection: (String) -> Unit,
    onDeleteAll: () -> Unit
) {
    val columnState = rememberResponsiveColumnState()
    val view = LocalView.current
    val isAmbient = rememberIsAmbient()
    val isCompactRound = LocalConfiguration.current.screenWidthDp < 200
    var confirmClearAll by remember { mutableStateOf(false) }
    var pendingDeleteCollection by remember { mutableStateOf<OfflineCollectionEntity?>(null) }

    ScreenScaffold(scrollState = columnState) {
        ScalingLazyColumn(columnState = columnState) {
            item {
                ResponsiveListHeader(contentPadding = ListHeaderDefaults.firstItemPadding()) {
                    Text("Downloaded")
                }
            }

            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = buildString {
                            append(FormatUtils.formatBytes(storage.usedBytes))
                            if (storage.limit.limitBytes != null) {
                                append(" / ${storage.limit.shortLabel}")
                            }
                            append(" · ${FormatUtils.formatBytes(storage.availableBytes)} free")
                        },
                        style = MaterialTheme.typography.caption2,
                        color = WristTunesPalette.Primary,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = "Plays offline",
                        style = MaterialTheme.typography.caption3,
                        color = WristTunesPalette.OnSurfaceMuted,
                        textAlign = TextAlign.Center,
                        maxLines = 1
                    )
                }
            }

            if (downloadState.isDownloading) {
                item(key = "active_sync") {
                    val syncCopy = OfflineSyncPillFormatter.format(downloadState)
                    Chip(
                        onClick = onCancelDownloads,
                        modifier = Modifier.fillMaxWidth(),
                        label = {
                            Text(
                                text = syncCopy.title,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        secondaryLabel = {
                            Text(
                                text = syncCopy.subtitle,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        icon = {
                            Box(
                                modifier = Modifier.size(28.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                CircularProgressIndicator(
                                    progress = syncCopy.progress,
                                    indicatorColor = WristTunesPalette.Secondary,
                                    trackColor = WristTunesPalette.SurfaceElevated,
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(26.dp)
                                )
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Cancel downloads",
                                    tint = WristTunesPalette.Secondary,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        },
                        colors = ChipDefaults.secondaryChipColors()
                    )
                }
            }

            if (collections.isEmpty()) {
                item {
                    EmptyStateItem(
                        "No downloads yet. Save a playlist or album."
                    )
                }
            } else {
                item {
                    Chip(
                        onClick = onPlayAllOffline,
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Play All Offline", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        secondaryLabel = {
                            Text(
                                text = FormatUtils.formatTrackCount(storage.trackCount),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        icon = { Icon(Icons.Rounded.PlayArrow, contentDescription = null) },
                        colors = ChipDefaults.primaryChipColors()
                    )
                }

                items(collections, key = { it.collectionKey }) { item ->
                    val fallbackIcon = when (item.type) {
                        "album" -> Icons.Rounded.Album
                        "playlist" -> Icons.AutoMirrored.Rounded.QueueMusic
                        else -> Icons.Rounded.MusicNote
                    }
                    val localThumb = remember(item.localThumbPath) {
                        item.localThumbPath?.takeIf { it.isNotBlank() }?.let(::File)
                    }

                    val subtitleText = if (
                        item.subtitle.isBlank() ||
                        item.subtitle.endsWith(" tracks", ignoreCase = true) ||
                        item.subtitle.endsWith(" track", ignoreCase = true)
                    ) {
                        FormatUtils.formatTrackCount(item.trackCount)
                    } else {
                        "${item.subtitle} · ${item.trackCount}"
                    }
                    val actionTouchSize = if (isCompactRound) 32.dp else 36.dp
                    val actionCircleSize = if (isCompactRound) 28.dp else 32.dp

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Chip(
                            onClick = { onOpenCollection(item) },
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(start = 10.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                            label = {
                                Text(item.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            },
                            secondaryLabel = {
                                Text(
                                    text = subtitleText,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            icon = {
                                ArtworkThumb(
                                    model = localThumb,
                                    contentDescription = null,
                                    size = 28.dp,
                                    fallbackIcon = fallbackIcon
                                )
                            },
                            colors = ChipDefaults.secondaryChipColors()
                        )
                        if (canSync && (item.type == "playlist" || item.type == "album")) {
                            Spacer(modifier = Modifier.width(3.dp))
                            Box(
                                modifier = Modifier
                                    .size(actionTouchSize)
                                    .clip(CircleShape)
                                    .clickable(role = Role.Button) {
                                        performWatchHaptic(view, isAmbient)
                                        onSyncCollection(item)
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(actionCircleSize)
                                        .clip(CircleShape)
                                        .background(WristTunesPalette.Surface),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Sync,
                                        contentDescription = "Sync ${item.title}",
                                        tint = WristTunesPalette.Primary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                        Spacer(modifier = Modifier.width(2.dp))
                        Box(
                            modifier = Modifier
                                .size(actionTouchSize)
                                .clip(CircleShape)
                                .clickable(role = Role.Button) {
                                    performWatchHaptic(view, isAmbient)
                                    pendingDeleteCollection = item
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(actionCircleSize)
                                    .clip(CircleShape)
                                    .background(WristTunesPalette.Surface),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Delete,
                                    contentDescription = "Delete ${item.title}",
                                    tint = WristTunesPalette.Error,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }

                item {
                    Spacer(modifier = Modifier.height(4.dp))
                    Chip(
                        onClick = { confirmClearAll = true },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Delete All", maxLines = 1, color = WristTunesPalette.Error) },
                        icon = {
                            Icon(
                                imageVector = Icons.Rounded.DeleteForever,
                                contentDescription = null,
                                tint = WristTunesPalette.Error
                            )
                        },
                        colors = ChipDefaults.secondaryChipColors()
                    )
                }
            }
        }
    }

    val toDelete = pendingDeleteCollection
    Dialog(showDialog = toDelete != null, onDismissRequest = { pendingDeleteCollection = null }) {
        Alert(
            title = {
                Text(
                    text = "Remove ${toDelete?.title.orEmpty()}?",
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            },
            negativeButton = {
                Button(
                    onClick = { pendingDeleteCollection = null },
                    colors = ButtonDefaults.secondaryButtonColors()
                ) {
                    Text("No")
                }
            },
            positiveButton = {
                Button(
                    onClick = {
                        val key = toDelete?.collectionKey
                        pendingDeleteCollection = null
                        if (key != null) onDeleteCollection(key)
                    },
                    colors = ButtonDefaults.buttonColors(backgroundColor = WristTunesPalette.Error)
                ) {
                    Text("Remove", color = WristTunesPalette.OnError)
                }
            }
        ) {
            Text(
                text = "Removes unshared offline tracks.",
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.caption2,
                color = WristTunesPalette.OnSurfaceMuted
            )
        }
    }

    Dialog(showDialog = confirmClearAll, onDismissRequest = { confirmClearAll = false }) {
        Alert(
            title = { Text("Delete all downloads?", textAlign = TextAlign.Center) },
            negativeButton = {
                Button(
                    onClick = { confirmClearAll = false },
                    colors = ButtonDefaults.secondaryButtonColors()
                ) {
                    Text("No")
                }
            },
            positiveButton = {
                Button(
                    onClick = {
                        confirmClearAll = false
                        onDeleteAll()
                    },
                    colors = ButtonDefaults.buttonColors(backgroundColor = WristTunesPalette.Error)
                ) {
                    Text("Yes", color = WristTunesPalette.OnError)
                }
            }
        ) {
            Text(
                text = "Removes all offline tracks.",
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.caption2,
                color = WristTunesPalette.OnSurfaceMuted
            )
        }
    }
}
