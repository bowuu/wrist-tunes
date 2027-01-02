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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.FilledTonalButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.ListHeaderDefaults
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.SurfaceTransformation
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.lazy.rememberTransformationSpec
import io.github.wristtunes.R
import io.github.wristtunes.data.model.AccentColor
import io.github.wristtunes.data.model.AppSettings
import io.github.wristtunes.data.offline.DownloadQueueState
import io.github.wristtunes.data.update.AvailableUpdate
import io.github.wristtunes.playback.PlaybackUiState
import io.github.wristtunes.ui.theme.WristTunesPalette

internal object HomeIconPalette {
    const val DISABLED_ALPHA = 0.38f
    const val GOLD_ICON_ARGB = 0xFFFBBF24L
    const val SETTINGS_ICON_ARGB = 0xFFB8C1CCL

    private val BROWSING_ICON_COLORS = longArrayOf(
        AccentColor.EMERALD.primaryArgb,       // 0: Downloaded (#2ECC71)
        AccentColor.CORAL.primaryArgb,         // 1: Playlists (#FF6E40)
        AccentColor.SKY.primaryArgb,           // 2: Radios & Mixes (#38BDF8)
        GOLD_ICON_ARGB,                        // 3: Search (#FBBF24)
        AccentColor.VIOLET.primaryArgb,        // 4: Recently Played (#A78BFA)
        AccentColor.AQUA.primaryArgb,          // 5: Recently Added (#2DD4BF)
        AccentColor.AUTUMN_ORANGE.primaryArgb  // 6: Artists (#FF7A00)
    )

    /**
     * Maps Home music-browsing pills (in display order) to a high-contrast interleaved
     * warm/cool 7-color palette with zero duplicate colors across adjacent rows.
     */
    fun browsingIconArgb(browsingIndex: Int): Long =
        BROWSING_ICON_COLORS[browsingIndex.mod(BROWSING_ICON_COLORS.size)]

    fun tintFor(argb: Long, enabled: Boolean = true): Color =
        Color(argb).let { if (enabled) it else it.copy(alpha = DISABLED_ALPHA) }
}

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
            verticalArrangement = Arrangement.spacedBy(ListRowMetrics.ItemSpacing)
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
                                style = ListRowMetrics.TitleStyle,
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
                                style = ListRowMetrics.SubtitleStyle,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        icon = {
                            Box(
                                modifier = Modifier
                                    .size(32.dp)
                                    .clip(RoundedCornerShape(ListRowMetrics.ArtworkCornerRadius)),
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

            // Downloaded is ALWAYS accessible first and works 100% offline.
            item(key = "downloaded") {
                FilledTonalButton(
                    onClick = onOpenDownloaded,
                    label = {
                        Text(
                            text = "Downloaded",
                            style = ListRowMetrics.TitleStyle,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    secondaryLabel = {
                        Text(
                            text = if (offlineTrackCount > 0) "$offlineTrackCount offline" else "Offline ready",
                            style = ListRowMetrics.SubtitleStyle,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    icon = {
                        Box(modifier = Modifier.size(ListRowMetrics.MenuIconBoxSize), contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.DownloadDone,
                                contentDescription = null,
                                tint = HomeIconPalette.tintFor(HomeIconPalette.browsingIconArgb(0)),
                                modifier = Modifier.size(ListRowMetrics.MenuIconSize)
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
                        label = {
                            Text(
                                text = "Connect Server",
                                style = ListRowMetrics.TitleStyle,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        secondaryLabel = {
                            Text(
                                text = "Link code or URL",
                                style = ListRowMetrics.SubtitleStyle,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        icon = {
                            Box(modifier = Modifier.size(ListRowMetrics.MenuIconBoxSize), contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.Link,
                                    contentDescription = null,
                                    modifier = Modifier.size(ListRowMetrics.MenuIconSize)
                                )
                            }
                        },
                        transformation = SurfaceTransformation(transformationSpec),
                        modifier = Modifier.m3ItemModifier(this, transformationSpec, ButtonDefaults.minimumVerticalListContentPadding)
                    )
                }
            }

            item(key = "playlists") {
                FilledTonalButton(
                    onClick = onOpenPlaylists,
                    enabled = settings.hasServerCredentials,
                    label = {
                        Text(
                            text = "Playlists",
                            style = ListRowMetrics.TitleStyle,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    icon = {
                        Box(modifier = Modifier.size(ListRowMetrics.MenuIconBoxSize), contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                                contentDescription = null,
                                tint = HomeIconPalette.tintFor(
                                    HomeIconPalette.browsingIconArgb(1),
                                    enabled = settings.hasServerCredentials
                                ),
                                modifier = Modifier.size(ListRowMetrics.MenuIconSize)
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
                    label = {
                        Text(
                            text = "Radios & Mixes",
                            style = ListRowMetrics.TitleStyle,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    secondaryLabel = {
                        Text(
                            text = "Mixes & stations",
                            style = ListRowMetrics.SubtitleStyle,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    icon = {
                        Box(modifier = Modifier.size(ListRowMetrics.MenuIconBoxSize), contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Radio,
                                contentDescription = null,
                                tint = HomeIconPalette.tintFor(
                                    HomeIconPalette.browsingIconArgb(2),
                                    enabled = settings.hasServerCredentials
                                ),
                                modifier = Modifier.size(ListRowMetrics.MenuIconSize)
                            )
                        }
                    },
                    transformation = SurfaceTransformation(transformationSpec),
                    modifier = Modifier.m3ItemModifier(this, transformationSpec, ButtonDefaults.minimumVerticalListContentPadding)
                )
            }

            item(key = "search") {
                FilledTonalButton(
                    onClick = onOpenSearch,
                    label = {
                        Text(
                            text = "Search",
                            style = ListRowMetrics.TitleStyle,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    secondaryLabel = {
                        Text(
                            text = if (settings.hasServerCredentials) "Library & voice" else "Offline tracks",
                            style = ListRowMetrics.SubtitleStyle,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    icon = {
                        Box(modifier = Modifier.size(ListRowMetrics.MenuIconBoxSize), contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Search,
                                contentDescription = null,
                                tint = HomeIconPalette.tintFor(HomeIconPalette.browsingIconArgb(3)),
                                modifier = Modifier.size(ListRowMetrics.MenuIconSize)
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
                    label = {
                        Text(
                            text = "Recently Played",
                            style = ListRowMetrics.TitleStyle,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    icon = {
                        Box(modifier = Modifier.size(ListRowMetrics.MenuIconBoxSize), contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.History,
                                contentDescription = null,
                                tint = HomeIconPalette.tintFor(HomeIconPalette.browsingIconArgb(4)),
                                modifier = Modifier.size(ListRowMetrics.MenuIconSize)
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
                    label = {
                        Text(
                            text = "Recently Added",
                            style = ListRowMetrics.TitleStyle,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    icon = {
                        Box(modifier = Modifier.size(ListRowMetrics.MenuIconBoxSize), contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Album,
                                contentDescription = null,
                                tint = HomeIconPalette.tintFor(
                                    HomeIconPalette.browsingIconArgb(5),
                                    enabled = settings.hasServerCredentials
                                ),
                                modifier = Modifier.size(ListRowMetrics.MenuIconSize)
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
                    label = {
                        Text(
                            text = "Artists",
                            style = ListRowMetrics.TitleStyle,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    icon = {
                        Box(modifier = Modifier.size(ListRowMetrics.MenuIconBoxSize), contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Person,
                                contentDescription = null,
                                tint = HomeIconPalette.tintFor(
                                    HomeIconPalette.browsingIconArgb(6),
                                    enabled = settings.hasServerCredentials
                                ),
                                modifier = Modifier.size(ListRowMetrics.MenuIconSize)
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
                    label = {
                        Text(
                            text = "Settings",
                            style = ListRowMetrics.TitleStyle,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    secondaryLabel = {
                        Text(
                            text = if (settings.hasServerCredentials) {
                                settings.streamQuality.compactLabel
                            } else {
                                "Offline mode"
                            },
                            style = ListRowMetrics.SubtitleStyle,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    icon = {
                        Box(modifier = Modifier.size(ListRowMetrics.MenuIconBoxSize), contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Settings,
                                contentDescription = null,
                                tint = HomeIconPalette.tintFor(HomeIconPalette.SETTINGS_ICON_ARGB),
                                modifier = Modifier.size(ListRowMetrics.MenuIconSize)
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
                                style = ListRowMetrics.TitleStyle,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        secondaryLabel = {
                            Text(
                                text = "Tap to update",
                                style = ListRowMetrics.SubtitleStyle,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        icon = {
                            Box(modifier = Modifier.size(ListRowMetrics.MenuIconBoxSize), contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.SystemUpdate,
                                    contentDescription = null,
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
}
