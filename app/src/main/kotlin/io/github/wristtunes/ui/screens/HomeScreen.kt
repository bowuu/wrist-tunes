package io.github.wristtunes.ui.screens

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material.Chip
import androidx.wear.compose.material.ChipDefaults
import androidx.wear.compose.material.Icon
import androidx.wear.compose.material.MaterialTheme
import androidx.wear.compose.material.Text
import com.google.android.horologist.compose.layout.ScalingLazyColumn
import com.google.android.horologist.compose.layout.ScreenScaffold
import com.google.android.horologist.compose.layout.rememberResponsiveColumnState
import com.google.android.horologist.compose.material.ListHeaderDefaults
import com.google.android.horologist.compose.material.ResponsiveListHeader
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
    onOpenPlaylists: () -> Unit,
    onOpenRecentlyAdded: () -> Unit,
    onOpenArtists: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenAuth: () -> Unit,
    onCancelDownloads: () -> Unit
) {
    val columnState = rememberResponsiveColumnState()

    ScreenScaffold(scrollState = columnState) {
        ScalingLazyColumn(columnState = columnState) {
            item {
                ResponsiveListHeader(contentPadding = ListHeaderDefaults.firstItemPadding()) {
                    Text(
                        text = "WristTunes",
                        style = MaterialTheme.typography.title3,
                        color = WristTunesPalette.Primary
                    )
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
                            Text(
                                text = if (playbackState.isPlaying) {
                                    "Now Playing"
                                } else {
                                    "Paused"
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        icon = {
                            Icon(
                                imageVector = Icons.Rounded.GraphicEq,
                                contentDescription = "Now Playing",
                                modifier = Modifier.size(22.dp)
                            )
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
                                maxLines = 1
                            )
                        },
                        icon = {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Cancel downloads",
                                tint = WristTunesPalette.Secondary
                            )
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
                        label = { Text("Connect Server", maxLines = 1) },
                        secondaryLabel = { Text("Link via PIN or URL", maxLines = 1) },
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
                    onClick = onOpenRecentlyAdded,
                    modifier = Modifier.fillMaxWidth(),
                    enabled = settings.hasServerCredentials,
                    label = { Text("Recently Added", maxLines = 1) },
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
                                settings.streamQuality.label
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
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        secondaryLabel = { Text("Tap for Settings", maxLines = 1) },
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
