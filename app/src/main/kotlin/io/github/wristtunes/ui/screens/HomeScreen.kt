package io.github.wristtunes.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material.Chip
import androidx.wear.compose.material.ChipDefaults
import androidx.wear.compose.material.CircularProgressIndicator
import androidx.wear.compose.material.Icon
import androidx.wear.compose.material.MaterialTheme
import androidx.wear.compose.material.Text
import com.google.android.horologist.compose.layout.ScalingLazyColumn
import com.google.android.horologist.compose.layout.ScreenScaffold
import com.google.android.horologist.compose.layout.rememberResponsiveColumnState
import com.google.android.horologist.compose.material.ListHeaderDefaults
import com.google.android.horologist.compose.material.ResponsiveListHeader
import io.github.wristtunes.R
import io.github.wristtunes.data.model.AppSettings
import io.github.wristtunes.data.offline.DownloadQueueState
import io.github.wristtunes.data.update.AvailableUpdate
import io.github.wristtunes.playback.PlaybackUiState
import io.github.wristtunes.ui.theme.WristTunesPalette

@Composable
fun HomeScreen(
    settings: AppSettings,
    playbackState: PlaybackUiState,
    downloadState: DownloadQueueState,
    offlineTrackCount: Int,
    availableUpdate: AvailableUpdate?,
    onOpenPlayer: () -> Unit,
    onOpenDownloaded: () -> Unit,
    onOpenRadios: () -> Unit,
    onOpenPlaylists: () -> Unit,
    onOpenRecentlyPlayed: () -> Unit = {},
    onOpenRecentlyAdded: () -> Unit,
    onOpenArtists: () -> Unit,
    onOpenSearch: () -> Unit = {},
    onOpenSettings: () -> Unit,
    onOpenAuth: () -> Unit,
    onCancelDownloads: () -> Unit
) {
    val columnState = rememberResponsiveColumnState()

    ScreenScaffold(scrollState = columnState) {
        ScalingLazyColumn(columnState = columnState) {
            item {
                ResponsiveListHeader(contentPadding = ListHeaderDefaults.firstItemPadding()) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_stat_wristtunes),
                            contentDescription = null,
                            tint = WristTunesPalette.Primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "WristTunes",
                            style = MaterialTheme.typography.title3,
                            color = WristTunesPalette.Primary
                        )
                    }
                }
            }

            if (playbackState.hasActiveItem) {
                item {
                    Chip(
                        onClick = onOpenPlayer,
                        modifier = Modifier.fillMaxWidth(),
                        label = {
                            Text(
                                text = playbackState.title,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        secondaryLabel = {
                            val sub = buildString {
                                append(if (playbackState.isPlaying) "Playing" else "Paused")
                                if (playbackState.artist.isNotBlank()) {
                                    append(" · ${playbackState.artist}")
                                }
                            }
                            Text(
                                text = sub,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        icon = {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(RoundedCornerShape(8.dp)),
                                contentAlignment = Alignment.Center
                            ) {
                                if (playbackState.artworkModel != null) {
                                    ArtworkThumb(
                                        model = playbackState.artworkModel,
                                        contentDescription = playbackState.title,
                                        size = 34.dp,
                                        fallbackIcon = if (playbackState.isPlaying) {
                                            Icons.Rounded.GraphicEq
                                        } else {
                                            Icons.Rounded.Pause
                                        }
                                    )
                                }
                                if (playbackState.artworkModel == null) {
                                    Icon(
                                        imageVector = if (playbackState.isPlaying) {
                                            Icons.Rounded.GraphicEq
                                        } else {
                                            Icons.Rounded.Pause
                                        },
                                        contentDescription = "Now Playing",
                                        modifier = Modifier.size(22.dp)
                                    )
                                } else {
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.BottomEnd)
                                            .size(15.dp)
                                            .clip(CircleShape)
                                            .background(WristTunesPalette.Primary),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = if (playbackState.isPlaying) {
                                                Icons.Rounded.GraphicEq
                                            } else {
                                                Icons.Rounded.Pause
                                            },
                                            contentDescription = if (playbackState.isPlaying) "Playing" else "Paused",
                                            tint = WristTunesPalette.OnPrimary,
                                            modifier = Modifier.size(10.dp)
                                        )
                                    }
                                }
                            }
                        },
                        colors = ChipDefaults.primaryChipColors()
                    )
                }
            }

            if (downloadState.isDownloading) {
                item {
                    val total = downloadState.totalCount.coerceAtLeast(1)
                    val currentIdx = (downloadState.completedCount + 1).coerceAtMost(total)
                    val pct = (downloadState.activeProgress * 100).toInt()
                    Chip(
                        onClick = onCancelDownloads,
                        modifier = Modifier.fillMaxWidth(),
                        label = {
                            Text(
                                text = "Syncing $currentIdx/$total",
                                maxLines = 1
                            )
                        },
                        secondaryLabel = {
                            Text(
                                text = "$pct% · Tap to cancel",
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        icon = {
                            Box(
                                modifier = Modifier.size(28.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                CircularProgressIndicator(
                                    progress = downloadState.activeProgress.coerceIn(0f, 1f),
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

            // Downloaded is ALWAYS accessible first and works 100% offline.
            item {
                Chip(
                    onClick = onOpenDownloaded,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Downloaded", maxLines = 1) },
                    secondaryLabel = {
                        Text(
                            text = if (offlineTrackCount > 0) "$offlineTrackCount offline" else "Offline ready",
                            maxLines = 1
                        )
                    },
                    icon = {
                        Icon(
                            imageVector = Icons.Rounded.DownloadDone,
                            contentDescription = null,
                            tint = WristTunesPalette.Primary
                        )
                    },
                    colors = ChipDefaults.secondaryChipColors()
                )
            }

            if (!settings.hasServerCredentials) {
                item {
                    Chip(
                        onClick = onOpenAuth,
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Connect Server", maxLines = 2, overflow = TextOverflow.Ellipsis) },
                        secondaryLabel = {
                            Text(
                                text = "Link via PIN or URL",
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        icon = {
                            Icon(
                                imageVector = Icons.Rounded.Link,
                                contentDescription = null,
                                tint = WristTunesPalette.Secondary
                            )
                        },
                        colors = ChipDefaults.secondaryChipColors()
                    )
                }
            }

            item {
                Chip(
                    onClick = onOpenSearch,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Search", maxLines = 1) },
                    secondaryLabel = {
                        Text(
                            text = if (settings.hasServerCredentials) "Library & voice" else "Offline tracks",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    icon = {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = null,
                            tint = WristTunesPalette.Primary
                        )
                    },
                    colors = ChipDefaults.secondaryChipColors()
                )
            }

            item {
                Chip(
                    onClick = onOpenRadios,
                    modifier = Modifier.fillMaxWidth(),
                    enabled = settings.hasServerCredentials,
                    label = { Text("Radios & Mixes", maxLines = 2, overflow = TextOverflow.Ellipsis) },
                    secondaryLabel = {
                        Text(
                            text = "Sonic & stations",
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    icon = {
                        Icon(
                            imageVector = Icons.Rounded.Radio,
                            contentDescription = null,
                            tint = WristTunesPalette.Secondary
                        )
                    },
                    colors = ChipDefaults.secondaryChipColors()
                )
            }

            item {
                Chip(
                    onClick = onOpenPlaylists,
                    modifier = Modifier.fillMaxWidth(),
                    enabled = settings.hasServerCredentials,
                    label = { Text("Playlists", maxLines = 1) },
                    icon = { Icon(Icons.AutoMirrored.Rounded.QueueMusic, contentDescription = null) },
                    colors = ChipDefaults.secondaryChipColors()
                )
            }

            item {
                Chip(
                    onClick = onOpenRecentlyPlayed,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Recently Played", maxLines = 2, overflow = TextOverflow.Ellipsis) },
                    icon = { Icon(Icons.Rounded.History, contentDescription = null) },
                    colors = ChipDefaults.secondaryChipColors()
                )
            }

            item {
                Chip(
                    onClick = onOpenRecentlyAdded,
                    modifier = Modifier.fillMaxWidth(),
                    enabled = settings.hasServerCredentials,
                    label = { Text("Recently Added", maxLines = 2, overflow = TextOverflow.Ellipsis) },
                    icon = { Icon(Icons.Rounded.Album, contentDescription = null) },
                    colors = ChipDefaults.secondaryChipColors()
                )
            }

            item {
                Chip(
                    onClick = onOpenArtists,
                    modifier = Modifier.fillMaxWidth(),
                    enabled = settings.hasServerCredentials,
                    label = { Text("Artists", maxLines = 1) },
                    icon = { Icon(Icons.Rounded.Person, contentDescription = null) },
                    colors = ChipDefaults.secondaryChipColors()
                )
            }

            item {
                Chip(
                    onClick = onOpenSettings,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Settings", maxLines = 1) },
                    secondaryLabel = {
                        Text(
                            text = if (settings.hasServerCredentials) {
                                settings.streamQuality.compactLabel
                            } else {
                                "Offline mode"
                            },
                            maxLines = 1
                        )
                    },
                    icon = { Icon(Icons.Rounded.Settings, contentDescription = null) },
                    colors = ChipDefaults.secondaryChipColors()
                )
            }

            if (availableUpdate != null) {
                item {
                    Chip(
                        onClick = onOpenSettings,
                        modifier = Modifier.fillMaxWidth(),
                        label = {
                            Text(
                                text = "Update v${availableUpdate.versionName}",
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        secondaryLabel = {
                            Text(
                                text = "Tap for Settings",
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        icon = {
                            Icon(
                                imageVector = Icons.Rounded.SystemUpdate,
                                contentDescription = null,
                                tint = WristTunesPalette.Primary
                            )
                        },
                        colors = ChipDefaults.secondaryChipColors()
                    )
                }
            }
        }
    }
}
