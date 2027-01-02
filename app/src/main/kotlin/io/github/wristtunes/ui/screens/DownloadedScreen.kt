package io.github.wristtunes.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberOverscrollEffect
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.MusicNote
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.EdgeButton
import androidx.wear.compose.material3.EdgeButtonSize
import androidx.wear.compose.material3.FilledTonalButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.ListHeaderDefaults
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.SurfaceTransformation
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.lazy.rememberTransformationSpec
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
    val listState = rememberTransformingLazyColumnState()
    val transformationSpec = rememberTransformationSpec()
    val overscrollEffect = rememberOverscrollEffect()
    val view = LocalView.current
    val isAmbient = rememberIsAmbient()
    val isCompactRound = LocalConfiguration.current.screenWidthDp < 200
    val isLargeFont = LocalDensity.current.fontScale >= 1.15f
    var confirmClearAll by remember { mutableStateOf(false) }
    var pendingDeleteCollection by remember { mutableStateOf<OfflineCollectionEntity?>(null) }

    ScreenScaffold(
        scrollState = listState,
        overscrollEffect = overscrollEffect,
        edgeButton = if (collections.isNotEmpty()) {
            {
                EdgeButton(
                    onClick = {
                        performWatchHaptic(view, isAmbient)
                        onPlayAllOffline()
                    },
                    buttonSize = EdgeButtonSize.Medium
                ) {
                    Text("Play All", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        } else {
            {}
        }
    ) { contentPadding ->
        TransformingLazyColumn(
            state = listState,
            contentPadding = contentPadding,
            verticalArrangement = Arrangement.spacedBy(ListRowMetrics.ItemSpacing)
        ) {
            item(key = "hdr") {
                ListHeader(
                    transformation = SurfaceTransformation(transformationSpec),
                    modifier = Modifier.m3ItemModifier(this, transformationSpec, ListHeaderDefaults.minimumTopListContentPadding)
                ) {
                    Text("Downloaded", maxLines = 1)
                }
            }

            item(key = "storage_summary") {
                Column(
                    modifier = Modifier.m3ContentModifier(this, transformationSpec, 2.dp)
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
                        style = MaterialTheme.typography.bodySmall,
                        color = WristTunesPalette.Primary,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = if (storage.trackCount > 0) {
                            "${FormatUtils.formatTrackCount(storage.trackCount)} · Plays offline"
                        } else {
                            "Plays offline"
                        },
                        style = MaterialTheme.typography.bodyExtraSmall,
                        color = WristTunesPalette.OnSurfaceMuted,
                        textAlign = TextAlign.Center,
                        maxLines = 1
                    )
                }
            }

            if (downloadState.isDownloading) {
                item(key = "active_sync") {
                    val syncCopy = OfflineSyncPillFormatter.format(downloadState)
                    FilledTonalButton(
                        onClick = onCancelDownloads,
                        label = {
                            Text(
                                text = syncCopy.title,
                                style = ListRowMetrics.TitleStyle,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        secondaryLabel = {
                            Text(
                                text = syncCopy.subtitle,
                                style = ListRowMetrics.SubtitleStyle,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        icon = {
                            Box(
                                modifier = Modifier.size(ListRowMetrics.MenuIconBoxSize),
                                contentAlignment = Alignment.Center
                            ) {
                                SmallCircularProgress(
                                    progress = syncCopy.progress,
                                    modifier = Modifier.size(ListRowMetrics.MenuIconBoxSize)
                                )
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Cancel downloads",
                                    tint = WristTunesPalette.Primary,
                                    modifier = Modifier.size(12.dp)
                                )
                            }
                        },
                        transformation = SurfaceTransformation(transformationSpec),
                        modifier = Modifier.m3ItemModifier(this, transformationSpec, ButtonDefaults.minimumVerticalListContentPadding)
                    )
                }
            }

            if (collections.isEmpty()) {
                item(key = "empty") {
                    EmptyStateItem("No downloads yet. Save a playlist or album.")
                }
            } else {
                items(
                    items = collections,
                    key = { it.collectionKey },
                    contentType = { "collection" }
                ) { item ->
                    val fallbackIcon = when (item.type) {
                        "album" -> Icons.Rounded.Album
                        "playlist" -> Icons.AutoMirrored.Rounded.QueueMusic
                        else -> Icons.Rounded.MusicNote
                    }
                    val localThumb = remember(item.localThumbPath) {
                        item.localThumbPath?.takeIf { it.isNotBlank() }?.let(::File)
                    }

                    val hasCustomSubtitle = item.subtitle.isNotBlank() &&
                        !item.subtitle.endsWith(" tracks", ignoreCase = true) &&
                        !item.subtitle.endsWith(" track", ignoreCase = true)
                    val showSyncButton = canSync && (item.type == "playlist" || item.type == "album")
                    val stackCompactActions = isCompactRound && isLargeFont && showSyncButton
                    val actionTouchSize = if (isCompactRound) 32.dp else 36.dp
                    val actionCircleSize = if (isCompactRound) 26.dp else 28.dp

                    if (stackCompactActions) {
                        Column(
                            modifier = Modifier.m3ContentModifier(this, transformationSpec, 4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            FilledTonalButton(
                                onClick = { onOpenCollection(item) },
                                modifier = Modifier.fillMaxWidth(),
                                contentPadding = ListRowMetrics.TrackRowContentPadding,
                                label = {
                                    Text(
                                        text = item.title,
                                        style = ListRowMetrics.TitleStyle,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                secondaryLabel = {
                                    if (hasCustomSubtitle) {
                                        SecondaryMetaRow(
                                            primaryText = item.subtitle,
                                            trailingText = FormatUtils.formatCount(item.trackCount),
                                            style = ListRowMetrics.SubtitleStyle,
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    } else {
                                        Text(
                                            text = FormatUtils.formatTrackCount(item.trackCount),
                                            style = ListRowMetrics.SubtitleStyle,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                },
                                icon = {
                                    ArtworkThumb(
                                        model = localThumb,
                                        contentDescription = null,
                                        size = 24.dp,
                                        fallbackIcon = fallbackIcon
                                    )
                                }
                            )
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(width = 48.dp, height = 32.dp)
                                        .clip(CircleShape)
                                        .background(WristTunesPalette.Surface)
                                        .clickable(role = Role.Button) {
                                            performWatchHaptic(view, isAmbient)
                                            onSyncCollection(item)
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Sync,
                                        contentDescription = "Sync ${item.title}",
                                        tint = WristTunesPalette.Primary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .size(width = 48.dp, height = 32.dp)
                                        .clip(CircleShape)
                                        .background(WristTunesPalette.Surface)
                                        .clickable(role = Role.Button) {
                                            performWatchHaptic(view, isAmbient)
                                            pendingDeleteCollection = item
                                        },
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
                    } else {
                        Row(
                            modifier = Modifier.m3ContentModifier(this, transformationSpec, 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            FilledTonalButton(
                                onClick = { onOpenCollection(item) },
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(
                                    start = if (isCompactRound) 6.dp else 8.dp,
                                    end = if (isCompactRound) 4.dp else 6.dp,
                                    top = 6.dp,
                                    bottom = 6.dp
                                ),
                                label = {
                                    Text(
                                        text = item.title,
                                        style = ListRowMetrics.TitleStyle,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                secondaryLabel = {
                                    if (hasCustomSubtitle) {
                                        SecondaryMetaRow(
                                            primaryText = item.subtitle,
                                            trailingText = FormatUtils.formatCount(item.trackCount),
                                            style = ListRowMetrics.SubtitleStyle,
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    } else {
                                        Text(
                                            text = FormatUtils.formatTrackCount(item.trackCount),
                                            style = ListRowMetrics.SubtitleStyle,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                },
                                icon = {
                                    ArtworkThumb(
                                        model = localThumb,
                                        contentDescription = null,
                                        size = if (isCompactRound) 24.dp else ListRowMetrics.TrackArtworkSize,
                                        fallbackIcon = fallbackIcon
                                    )
                                }
                            )
                            if (showSyncButton) {
                                Spacer(modifier = Modifier.width(2.dp))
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
                }

                item(key = "delete_all") {
                    FilledTonalButton(
                        onClick = { confirmClearAll = true },
                        label = {
                            Text(
                                text = "Delete All",
                                style = ListRowMetrics.TitleStyle,
                                maxLines = 1,
                                color = WristTunesPalette.Error
                            )
                        },
                        icon = {
                            Box(modifier = Modifier.size(ListRowMetrics.MenuIconBoxSize), contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteForever,
                                    contentDescription = null,
                                    tint = WristTunesPalette.Error,
                                    modifier = Modifier.size(ListRowMetrics.MenuIconSize)
                                )
                            }
                        },
                        transformation = SurfaceTransformation(transformationSpec),
                        modifier = Modifier.m3ItemModifier(this, transformationSpec, ButtonDefaults.minimumVerticalListContentPadding)
                    )
                }
            }
        }
    }

    val toDelete = pendingDeleteCollection
    WatchConfirmAlertDialog(
        show = toDelete != null,
        title = "Remove ${toDelete?.title.orEmpty()}?",
        message = "Removes unshared offline tracks.",
        destructive = true,
        onConfirm = {
            val key = toDelete?.collectionKey
            pendingDeleteCollection = null
            if (key != null) onDeleteCollection(key)
        },
        onDismiss = { pendingDeleteCollection = null }
    )

    WatchConfirmAlertDialog(
        show = confirmClearAll,
        title = "Delete all downloads?",
        message = "Removes all offline tracks.",
        destructive = true,
        onConfirm = {
            confirmClearAll = false
            onDeleteAll()
        },
        onDismiss = { confirmClearAll = false }
    )
}
