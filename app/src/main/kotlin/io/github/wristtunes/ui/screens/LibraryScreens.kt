package io.github.wristtunes.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.itemsIndexed
import androidx.wear.compose.material.Button
import androidx.wear.compose.material.ButtonDefaults
import androidx.wear.compose.material.Chip
import androidx.wear.compose.material.ChipDefaults
import androidx.wear.compose.material.CompactButton
import androidx.wear.compose.material.Icon
import androidx.wear.compose.material.MaterialTheme
import androidx.wear.compose.material.Text
import com.google.android.horologist.compose.layout.ScalingLazyColumn
import com.google.android.horologist.compose.layout.ScreenScaffold
import com.google.android.horologist.compose.layout.rememberResponsiveColumnState
import com.google.android.horologist.compose.material.ListHeaderDefaults
import com.google.android.horologist.compose.material.ResponsiveListHeader
import io.github.wristtunes.data.model.MediaAlbum
import io.github.wristtunes.data.model.MediaArtist
import io.github.wristtunes.data.model.MediaPlaylist
import io.github.wristtunes.data.model.MediaTrack
import io.github.wristtunes.ui.state.UiLoadState
import io.github.wristtunes.ui.theme.WristTunesPalette
import io.github.wristtunes.ui.util.FormatUtils
import java.io.File

@Composable
fun PlaylistsScreen(
    state: UiLoadState<List<MediaPlaylist>>,
    artworkUrlProvider: (String?) -> String?,
    onRetry: () -> Unit,
    onPlaylistClick: (MediaPlaylist) -> Unit
) {
    val columnState = rememberResponsiveColumnState()
    ScreenScaffold(scrollState = columnState) {
        ScalingLazyColumn(columnState = columnState) {
            item {
                ResponsiveListHeader(contentPadding = ListHeaderDefaults.firstItemPadding()) {
                    Text("Playlists")
                }
            }
            when (state) {
                UiLoadState.Idle, UiLoadState.Loading -> item { LoadingStateItem() }
                is UiLoadState.Error -> item { ErrorStateItem(state.message, onAction = onRetry) }
                is UiLoadState.Loaded -> {
                    if (state.data.isEmpty()) {
                        item { EmptyStateItem("No audio playlists found.") }
                    } else {
                        items(state.data, key = { it.ratingKey }) { playlist ->
                            Chip(
                                onClick = { onPlaylistClick(playlist) },
                                modifier = Modifier.fillMaxWidth(),
                                label = {
                                    Text(playlist.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                },
                                secondaryLabel = {
                                    Text("${playlist.trackCount} tracks", maxLines = 1)
                                },
                                icon = {
                                    ArtworkThumb(
                                        model = artworkUrlProvider(playlist.thumbPath),
                                        contentDescription = playlist.title,
                                        fallbackIcon = Icons.AutoMirrored.Rounded.QueueMusic
                                    )
                                },
                                colors = ChipDefaults.secondaryChipColors()
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun AlbumsScreen(
    headerTitle: String,
    state: UiLoadState<List<MediaAlbum>>,
    artworkUrlProvider: (String?) -> String?,
    onRetry: () -> Unit,
    onAlbumClick: (MediaAlbum) -> Unit
) {
    val columnState = rememberResponsiveColumnState()
    ScreenScaffold(scrollState = columnState) {
        ScalingLazyColumn(columnState = columnState) {
            item {
                ResponsiveListHeader(contentPadding = ListHeaderDefaults.firstItemPadding()) {
                    Text(headerTitle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            when (state) {
                UiLoadState.Idle, UiLoadState.Loading -> item { LoadingStateItem() }
                is UiLoadState.Error -> item { ErrorStateItem(state.message, onAction = onRetry) }
                is UiLoadState.Loaded -> {
                    if (state.data.isEmpty()) {
                        item { EmptyStateItem("No albums found.") }
                    } else {
                        items(state.data, key = { it.ratingKey }) { album ->
                            Chip(
                                onClick = { onAlbumClick(album) },
                                modifier = Modifier.fillMaxWidth(),
                                label = {
                                    Text(album.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                },
                                secondaryLabel = {
                                    val sub = buildString {
                                        append(album.artistName)
                                        if (album.year != null) append(" · ${album.year}")
                                    }
                                    Text(sub, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                },
                                icon = {
                                    ArtworkThumb(
                                        model = artworkUrlProvider(album.thumbPath),
                                        contentDescription = album.title,
                                        fallbackIcon = Icons.Rounded.Album
                                    )
                                },
                                colors = ChipDefaults.secondaryChipColors()
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ArtistsScreen(
    state: UiLoadState<List<MediaArtist>>,
    artworkUrlProvider: (String?) -> String?,
    onRetry: () -> Unit,
    onArtistClick: (MediaArtist) -> Unit
) {
    val columnState = rememberResponsiveColumnState()
    ScreenScaffold(scrollState = columnState) {
        ScalingLazyColumn(columnState = columnState) {
            item {
                ResponsiveListHeader(contentPadding = ListHeaderDefaults.firstItemPadding()) {
                    Text("Artists")
                }
            }
            when (state) {
                UiLoadState.Idle, UiLoadState.Loading -> item { LoadingStateItem() }
                is UiLoadState.Error -> item { ErrorStateItem(state.message, onAction = onRetry) }
                is UiLoadState.Loaded -> {
                    if (state.data.isEmpty()) {
                        item { EmptyStateItem("No artists found.") }
                    } else {
                        items(state.data, key = { it.ratingKey }) { artist ->
                            Chip(
                                onClick = { onArtistClick(artist) },
                                modifier = Modifier.fillMaxWidth(),
                                label = {
                                    Text(artist.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                },
                                icon = {
                                    ArtworkThumb(
                                        model = artworkUrlProvider(artist.thumbPath),
                                        contentDescription = artist.title,
                                        fallbackIcon = Icons.Rounded.Person
                                    )
                                },
                                colors = ChipDefaults.secondaryChipColors()
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun TrackListScreen(
    title: String,
    state: UiLoadState<List<MediaTrack>>,
    downloadedKeys: Set<String>,
    isOfflineMode: Boolean,
    artworkUrlProvider: (String?) -> String?,
    onRetry: () -> Unit,
    onPlayTrack: (tracks: List<MediaTrack>, index: Int) -> Unit,
    onDownloadAll: ((List<MediaTrack>) -> Unit)? = null,
    onDownloadTrack: ((MediaTrack) -> Unit)? = null,
    onDeleteTrack: ((MediaTrack) -> Unit)? = null
) {
    val columnState = rememberResponsiveColumnState()
    ScreenScaffold(scrollState = columnState) {
        ScalingLazyColumn(columnState = columnState) {
            item {
                ResponsiveListHeader(contentPadding = ListHeaderDefaults.firstItemPadding()) {
                    Text(title, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }

            when (state) {
                UiLoadState.Idle, UiLoadState.Loading -> item { LoadingStateItem() }
                is UiLoadState.Error -> item { ErrorStateItem(state.message, onAction = onRetry) }
                is UiLoadState.Loaded -> {
                    val tracks = state.data
                    if (tracks.isEmpty()) {
                        item { EmptyStateItem("No tracks available.") }
                    } else {
                        item {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Button(
                                    onClick = { onPlayTrack(tracks, 0) },
                                    colors = ButtonDefaults.primaryButtonColors(),
                                    modifier = Modifier.size(48.dp)
                                ) {
                                    Icon(Icons.Rounded.PlayArrow, contentDescription = "Play All")
                                }
                                if (!isOfflineMode && onDownloadAll != null) {
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Button(
                                        onClick = { onDownloadAll(tracks) },
                                        colors = ButtonDefaults.secondaryButtonColors(),
                                        modifier = Modifier.size(48.dp)
                                    ) {
                                        Icon(Icons.Rounded.Download, contentDescription = "Download All")
                                    }
                                }
                            }
                        }

                        itemsIndexed(tracks, key = { idx, t -> "${t.ratingKey}_$idx" }) { index, track ->
                            val isSaved = track.ratingKey in downloadedKeys || track.isOfflineAvailable
                            val localThumbFile = remember(track.localThumbPath) {
                                track.localThumbPath?.takeIf { File(it).exists() }?.let(::File)
                            }
                            val thumbModel: Any? = when {
                                localThumbFile != null -> localThumbFile
                                isOfflineMode -> null
                                else -> artworkUrlProvider(track.thumbPath)
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Chip(
                                    onClick = { onPlayTrack(tracks, index) },
                                    modifier = Modifier.weight(1f),
                                    label = {
                                        Text(
                                            text = track.title,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    },
                                    secondaryLabel = {
                                        val duration = FormatUtils.formatDuration(track.durationMs)
                                        Text(
                                            text = "${track.artist} · $duration",
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    },
                                    icon = {
                                        ArtworkThumb(
                                            model = thumbModel,
                                            contentDescription = track.title,
                                            size = 28.dp
                                        )
                                    },
                                    colors = ChipDefaults.secondaryChipColors()
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                if (isOfflineMode && onDeleteTrack != null) {
                                    CompactButton(
                                        onClick = { onDeleteTrack(track) },
                                        colors = ButtonDefaults.secondaryButtonColors()
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Delete,
                                            contentDescription = "Delete",
                                            tint = WristTunesPalette.Error,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                } else if (onDownloadTrack != null) {
                                    CompactButton(
                                        onClick = { if (!isSaved) onDownloadTrack(track) },
                                        colors = ButtonDefaults.secondaryButtonColors()
                                    ) {
                                        Icon(
                                            imageVector = if (isSaved) {
                                                Icons.Rounded.CheckCircle
                                            } else {
                                                Icons.Rounded.Download
                                            },
                                            contentDescription = if (isSaved) "Downloaded" else "Download",
                                            tint = if (isSaved) {
                                                WristTunesPalette.Primary
                                            } else {
                                                WristTunesPalette.OnSurface
                                            },
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
