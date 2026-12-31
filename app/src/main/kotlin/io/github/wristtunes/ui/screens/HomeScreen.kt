package io.github.wristtunes.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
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
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.CircularProgressIndicator
import androidx.wear.compose.material3.FilledTonalButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.ListHeaderDefaults
import androidx.wear.compose.material3.LocalContentColor
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ProgressIndicatorDefaults
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.SurfaceTransformation
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.lazy.rememberTransformationSpec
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
    onOpenUpdates: () -> Unit = onOpenSettings,
    onOpenAuth: () -> Unit,
    onCancelDownloads: () -> Unit
) {
    val listState = rememberTransformingLazyColumnState()
    val transformationSpec = rememberTransformationSpec()

    ScreenScaffold(scrollState = listState) { contentPadding ->
        TransformingLazyColumn(
            state = listState,
            contentPadding = contentPadding,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            item(key = "home_header") {
                ListHeader(
                    transformation = SurfaceTransformation(transformationSpec),
                    modifier = Modifier.m3ItemModifier(this, transformationSpec, ListHeaderDefaults.minimumTopListContentPadding)
                ) {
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
                            style = MaterialTheme.typography.titleMedium,
                            color = WristTunesPalette.Primary,
                            maxLines = 1
                        )
                    }
                }
            }

            if (playbackState.hasActiveItem) {
                item(key = "now_playing") {
                    Button(
                        onClick = onOpenPlayer,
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
                                    .size(32.dp)
                                    .clip(RoundedCornerShape(8.dp)),
                                contentAlignment = Alignment.Center
                            ) {
                                if (playbackState.artworkModel != null) {
                                    ArtworkThumb(
                                        model = playbackState.artworkModel,
                                        contentDescription = null,
                                        size = 32.dp,
                                        fallbackIcon = if (playbackState.isPlaying) {
                                            Icons.Rounded.GraphicEq
                                        } else {
                                            Icons.Rounded.Pause
                                        }
                                    )
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.BottomEnd)
                                            .size(14.dp)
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
                                            modifier = Modifier.size(9.dp)
                                        )
                                    }
                                } else {
                                    Icon(
                                        imageVector = if (playbackState.isPlaying) {
                                            Icons.Rounded.GraphicEq
                                        } else {
                                            Icons.Rounded.Pause
                                        },
                                        contentDescription = "Now Playing",
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                            }
                        },
                        transformation = SurfaceTransformation(transformationSpec),
                        modifier = Modifier.m3ItemModifier(this, transformationSpec, ButtonDefaults.minimumVerticalListContentPadding)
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
                                modifier = Modifier.size(24.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                CircularProgressIndicator(
                                    progress = { syncCopy.progress },
                                    colors = ProgressIndicatorDefaults.colors(
                                        indicatorColor = WristTunesPalette.Secondary,
                                        trackColor = WristTunesPalette.SurfaceElevated
                                    ),
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(24.dp)
                                )
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Cancel downloads",
                                    tint = WristTunesPalette.Secondary,
                                    modifier = Modifier.size(12.dp)
                                )
                            }
                        },
                        transformation = SurfaceTransformation(transformationSpec),
                        modifier = Modifier.m3ItemModifier(this, transformationSpec, ButtonDefaults.minimumVerticalListContentPadding)
                    )
                }
            }

            // Downloaded is ALWAYS accessible first and works 100% offline.
            item(key = "downloaded") {
                FilledTonalButton(
                    onClick = onOpenDownloaded,
                    label = { Text("Downloaded", maxLines = 2, overflow = TextOverflow.Ellipsis) },
                    secondaryLabel = {
                        Text(
                            text = if (offlineTrackCount > 0) "$offlineTrackCount offline" else "Offline ready",
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    icon = {
                        Box(modifier = Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.DownloadDone,
                                contentDescription = null,
                                tint = WristTunesPalette.Primary,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    },
                    transformation = SurfaceTransformation(transformationSpec),
                    modifier = Modifier.m3ItemModifier(this, transformationSpec, ButtonDefaults.minimumVerticalListContentPadding)
                )
            }

            if (!settings.hasServerCredentials) {
                item(key = "connect_server") {
                    FilledTonalButton(
                        onClick = onOpenAuth,
                        label = { Text("Connect Server", maxLines = 2, overflow = TextOverflow.Ellipsis) },
                        secondaryLabel = {
                            Text(
                                text = "Link code or URL",
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        icon = {
                            Box(modifier = Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.Link,
                                    contentDescription = null,
                                    tint = WristTunesPalette.Secondary,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        },
                        transformation = SurfaceTransformation(transformationSpec),
                        modifier = Modifier.m3ItemModifier(this, transformationSpec, ButtonDefaults.minimumVerticalListContentPadding)
                    )
                }
            }

            item(key = "search") {
                FilledTonalButton(
                    onClick = onOpenSearch,
                    label = { Text("Search", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    secondaryLabel = {
                        Text(
                            text = if (settings.hasServerCredentials) "Library & voice" else "Offline tracks",
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    icon = {
                        Box(modifier = Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Search,
                                contentDescription = null,
                                tint = WristTunesPalette.Primary,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    },
                    transformation = SurfaceTransformation(transformationSpec),
                    modifier = Modifier.m3ItemModifier(this, transformationSpec, ButtonDefaults.minimumVerticalListContentPadding)
                )
            }

            item(key = "radios") {
                FilledTonalButton(
                    onClick = onOpenRadios,
                    enabled = settings.hasServerCredentials,
                    label = { Text("Radios & Mixes", maxLines = 2, overflow = TextOverflow.Ellipsis) },
                    secondaryLabel = {
                        Text(
                            text = "Mixes & stations",
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    icon = {
                        Box(modifier = Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Radio,
                                contentDescription = null,
                                tint = if (settings.hasServerCredentials) {
                                    WristTunesPalette.Secondary
                                } else {
                                    LocalContentColor.current
                                },
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    },
                    transformation = SurfaceTransformation(transformationSpec),
                    modifier = Modifier.m3ItemModifier(this, transformationSpec, ButtonDefaults.minimumVerticalListContentPadding)
                )
            }

            item(key = "playlists") {
                FilledTonalButton(
                    onClick = onOpenPlaylists,
                    enabled = settings.hasServerCredentials,
                    label = { Text("Playlists", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    icon = {
                        Box(modifier = Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                                contentDescription = null,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    },
                    transformation = SurfaceTransformation(transformationSpec),
                    modifier = Modifier.m3ItemModifier(this, transformationSpec, ButtonDefaults.minimumVerticalListContentPadding)
                )
            }

            item(key = "recently_played") {
                FilledTonalButton(
                    onClick = onOpenRecentlyPlayed,
                    label = { Text("Recently Played", maxLines = 2, overflow = TextOverflow.Ellipsis) },
                    icon = {
                        Box(modifier = Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.History,
                                contentDescription = null,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    },
                    transformation = SurfaceTransformation(transformationSpec),
                    modifier = Modifier.m3ItemModifier(this, transformationSpec, ButtonDefaults.minimumVerticalListContentPadding)
                )
            }

            item(key = "recently_added") {
                FilledTonalButton(
                    onClick = onOpenRecentlyAdded,
                    enabled = settings.hasServerCredentials,
                    label = { Text("Recently Added", maxLines = 2, overflow = TextOverflow.Ellipsis) },
                    icon = {
                        Box(modifier = Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Album,
                                contentDescription = null,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    },
                    transformation = SurfaceTransformation(transformationSpec),
                    modifier = Modifier.m3ItemModifier(this, transformationSpec, ButtonDefaults.minimumVerticalListContentPadding)
                )
            }

            item(key = "artists") {
                FilledTonalButton(
                    onClick = onOpenArtists,
                    enabled = settings.hasServerCredentials,
                    label = { Text("Artists", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    icon = {
                        Box(modifier = Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Person,
                                contentDescription = null,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    },
                    transformation = SurfaceTransformation(transformationSpec),
                    modifier = Modifier.m3ItemModifier(this, transformationSpec, ButtonDefaults.minimumVerticalListContentPadding)
                )
            }

            item(key = "settings") {
                FilledTonalButton(
                    onClick = onOpenSettings,
                    label = { Text("Settings", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    secondaryLabel = {
                        Text(
                            text = if (settings.hasServerCredentials) {
                                settings.streamQuality.compactLabel
                            } else {
                                "Offline mode"
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    icon = {
                        Box(modifier = Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Settings,
                                contentDescription = null,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    },
                    transformation = SurfaceTransformation(transformationSpec),
                    modifier = Modifier.m3ItemModifier(this, transformationSpec, ButtonDefaults.minimumVerticalListContentPadding)
                )
            }

            if (availableUpdate != null) {
                item(key = "update_available") {
                    FilledTonalButton(
                        onClick = onOpenUpdates,
                        label = {
                            Text(
                                text = "Update v${availableUpdate.versionName}",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        secondaryLabel = {
                            Text(
                                text = "Tap to update",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        icon = {
                            Box(modifier = Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.SystemUpdate,
                                    contentDescription = null,
                                    tint = WristTunesPalette.Primary,
                                    modifier = Modifier.size(22.dp)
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
}
