package io.github.wristtunes.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.SortByAlpha
import androidx.compose.material.icons.rounded.Star
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn as FoundationScalingLazyColumn
import androidx.wear.compose.foundation.lazy.ScalingLazyListAnchorType
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.itemsIndexed
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.foundation.rotary.RotaryScrollableDefaults
import androidx.wear.compose.foundation.rotary.rotaryScrollable
import androidx.wear.compose.material.Button
import androidx.wear.compose.material.ButtonDefaults
import androidx.wear.compose.material.Chip
import androidx.wear.compose.material.ChipDefaults
import androidx.wear.compose.material.CircularProgressIndicator
import androidx.wear.compose.material.CompactChip
import androidx.wear.compose.material.Icon
import androidx.wear.compose.material.MaterialTheme
import androidx.wear.compose.material.PositionIndicator
import androidx.wear.compose.material.Text
import androidx.wear.compose.material.dialog.Dialog
import com.google.android.horologist.compose.layout.ScalingLazyColumn
import com.google.android.horologist.compose.layout.ScreenScaffold
import com.google.android.horologist.compose.layout.rememberResponsiveColumnState
import com.google.android.horologist.compose.material.ListHeaderDefaults
import com.google.android.horologist.compose.material.ResponsiveListHeader
import io.github.wristtunes.data.model.MediaAlbum
import io.github.wristtunes.data.model.MediaArtist
import io.github.wristtunes.data.model.MediaPlaylist
import io.github.wristtunes.data.model.MediaTrack
import io.github.wristtunes.data.model.PlaylistSorter
import io.github.wristtunes.data.model.TrackRatingState
import io.github.wristtunes.data.offline.DownloadQueueState
import io.github.wristtunes.ui.state.TrackListPaginationState
import io.github.wristtunes.ui.state.UiLoadState
import io.github.wristtunes.ui.theme.WristTunesPalette
import io.github.wristtunes.ui.util.AlphabetIndexer
import io.github.wristtunes.ui.util.AlphabetJumpTarget
import io.github.wristtunes.ui.util.FormatUtils
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import java.io.File

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PlaylistsScreen(
    state: UiLoadState<List<MediaPlaylist>>,
    artworkUrlProvider: (String?) -> String?,
    onRetry: () -> Unit,
    onPlaylistClick: (MediaPlaylist) -> Unit,
    pinnedKeys: Set<String> = emptySet(),
    onTogglePin: (MediaPlaylist) -> Unit = {}
) {
    val columnState = rememberResponsiveColumnState()
    val haptics = LocalHapticFeedback.current
    val sortedPlaylists = remember(state, pinnedKeys) {
        if (state is UiLoadState.Loaded) PlaylistSorter.sort(state.data, pinnedKeys) else emptyList()
    }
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
                    if (sortedPlaylists.isEmpty()) {
                        item { EmptyStateItem("No audio playlists found.") }
                    } else {
                        items(sortedPlaylists, key = { it.ratingKey }) { playlist ->
                            val isPinned = playlist.ratingKey in pinnedKeys
                            val borderMod = if (isPinned) {
                                Modifier.border(
                                    width = 1.dp,
                                    color = WristTunesPalette.Primary.copy(alpha = 0.42f),
                                    shape = RoundedCornerShape(50)
                                )
                            } else {
                                Modifier
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 56.dp)
                                    .clip(RoundedCornerShape(50))
                                    .background(
                                        if (isPinned) WristTunesPalette.SurfaceElevated else WristTunesPalette.Surface
                                    )
                                    .then(borderMod)
                                    .combinedClickable(
                                        role = Role.Button,
                                        onClick = { onPlaylistClick(playlist) },
                                        onLongClick = {
                                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                            onTogglePin(playlist)
                                        }
                                    )
                                    .padding(horizontal = 14.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                ArtworkThumb(
                                    model = artworkUrlProvider(playlist.thumbPath),
                                    contentDescription = null,
                                    size = 40.dp,
                                    fallbackIcon = Icons.AutoMirrored.Rounded.QueueMusic,
                                    containerColor = if (isPinned) {
                                        Color.Black.copy(alpha = 0.48f)
                                    } else {
                                        WristTunesPalette.SurfaceElevated
                                    },
                                    fallbackIconTint = if (isPinned) {
                                        WristTunesPalette.OnSurface.copy(alpha = 0.92f)
                                    } else {
                                        WristTunesPalette.OnSurfaceMuted
                                    }
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = playlist.title,
                                        style = MaterialTheme.typography.button,
                                        color = WristTunesPalette.OnSurface,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        if (isPinned) {
                                            Icon(
                                                imageVector = Icons.Rounded.PushPin,
                                                contentDescription = "Pinned",
                                                tint = WristTunesPalette.Primary,
                                                modifier = Modifier.size(14.dp)
                                            )
                                            Spacer(modifier = Modifier.width(4.dp))
                                        }
                                        Text(
                                            text = FormatUtils.formatTrackCount(playlist.trackCount),
                                            style = MaterialTheme.typography.caption2,
                                            color = WristTunesPalette.OnSurfaceMuted,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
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

@Composable
fun AlbumsScreen(
    headerTitle: String,
    state: UiLoadState<List<MediaAlbum>>,
    artworkUrlProvider: (String?) -> String?,
    onRetry: () -> Unit,
    onAlbumClick: (MediaAlbum) -> Unit,
    onShuffleCollection: ((List<MediaAlbum>) -> Unit)? = null,
    onPlayCollection: ((List<MediaAlbum>) -> Unit)? = null
) {
    val columnState = rememberResponsiveColumnState()
    val scope = rememberCoroutineScope()
    var showJumpDialog by remember { mutableStateOf(false) }
    val hasActionRow = onShuffleCollection != null || onPlayCollection != null
    val albumJumpTargets = remember(state, hasActionRow) {
        val loaded = (state as? UiLoadState.Loaded)?.data ?: return@remember emptyList()
        if (loaded.size < AlphabetIndexer.MIN_ITEMS_FOR_JUMP) {
            emptyList()
        } else {
            val offset = 1 + (if (hasActionRow) 1 else 0) + 1
            AlphabetIndexer.buildTargets(loaded.map { it.title }, headerOffset = offset)
        }
    }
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
                        if (hasActionRow) {
                            item {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 4.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (onShuffleCollection != null) {
                                        Chip(
                                            onClick = { onShuffleCollection(state.data) },
                                            label = {
                                                Text("Shuffle", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            },
                                            icon = {
                                                Icon(
                                                    imageVector = PlayerIcons.Shuffle,
                                                    contentDescription = "Shuffle",
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            },
                                            colors = ChipDefaults.primaryChipColors(),
                                            modifier = Modifier.heightIn(min = 42.dp)
                                        )
                                    }
                                    if (onPlayCollection != null) {
                                        Button(
                                            onClick = { onPlayCollection(state.data) },
                                            colors = ButtonDefaults.secondaryButtonColors(),
                                            modifier = Modifier.size(42.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.PlayArrow,
                                                contentDescription = "Play All",
                                                modifier = Modifier.size(22.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        if (albumJumpTargets.isNotEmpty()) {
                            item(key = "album_jump_az") {
                                CompactChip(
                                    onClick = { showJumpDialog = true },
                                    label = { Text("Jump A–Z", maxLines = 1) },
                                    icon = {
                                        Icon(
                                            imageVector = Icons.Rounded.SortByAlpha,
                                            contentDescription = "Jump to letter",
                                            tint = WristTunesPalette.Primary,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    },
                                    colors = ChipDefaults.secondaryChipColors()
                                )
                            }
                        }
                        items(state.data, key = { it.ratingKey }) { album ->
                            Chip(
                                onClick = { onAlbumClick(album) },
                                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                                label = {
                                    Text(album.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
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
                                        contentDescription = null,
                                        size = 40.dp,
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
    AlphabetJumpDialog(
        show = showJumpDialog,
        targets = albumJumpTargets,
        onSelect = { target ->
            showJumpDialog = false
            scope.launch { columnState.state.scrollToItem(target.itemIndex) }
        },
        onDismiss = { showJumpDialog = false }
    )
}

@Composable
fun ArtistsScreen(
    state: UiLoadState<List<MediaArtist>>,
    artworkUrlProvider: (String?) -> String?,
    onRetry: () -> Unit,
    onArtistClick: (MediaArtist) -> Unit,
    onShuffleAllLibrary: () -> Unit = {}
) {
    val columnState = rememberResponsiveColumnState()
    val scope = rememberCoroutineScope()
    var showJumpDialog by remember { mutableStateOf(false) }
    val jumpTargets = remember(state) {
        val loaded = (state as? UiLoadState.Loaded)?.data ?: return@remember emptyList()
        if (loaded.size < AlphabetIndexer.MIN_ITEMS_FOR_JUMP) {
            emptyList()
        } else {
            AlphabetIndexer.buildTargets(loaded.map { it.title }, headerOffset = 3)
        }
    }
    ScreenScaffold(scrollState = columnState) {
        ScalingLazyColumn(columnState = columnState) {
            item {
                ResponsiveListHeader(contentPadding = ListHeaderDefaults.firstItemPadding()) {
                    Text("Artists")
                }
            }
            item(key = "shuffle_all_library") {
                Chip(
                    onClick = onShuffleAllLibrary,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp),
                    label = {
                        Text("Shuffle All", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    },
                    secondaryLabel = {
                        Text("Full library mix", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    },
                    icon = {
                        Icon(
                            imageVector = PlayerIcons.Shuffle,
                            contentDescription = "Shuffle all library tracks"
                        )
                    },
                    colors = ChipDefaults.primaryChipColors()
                )
            }
            if (jumpTargets.isNotEmpty()) {
                item(key = "artist_jump_az") {
                    CompactChip(
                        onClick = { showJumpDialog = true },
                        label = { Text("Jump A–Z", maxLines = 1) },
                        icon = {
                            Icon(
                                imageVector = Icons.Rounded.SortByAlpha,
                                contentDescription = "Jump to letter",
                                tint = WristTunesPalette.Primary,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        colors = ChipDefaults.secondaryChipColors()
                    )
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
                                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                                label = {
                                    Text(artist.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                },
                                icon = {
                                    ArtworkThumb(
                                        model = artworkUrlProvider(artist.thumbPath),
                                        contentDescription = null,
                                        size = 40.dp,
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
    AlphabetJumpDialog(
        show = showJumpDialog,
        targets = jumpTargets,
        onSelect = { target ->
            showJumpDialog = false
            scope.launch { columnState.state.scrollToItem(target.itemIndex) }
        },
        onDismiss = { showJumpDialog = false }
    )
}

@Composable
private fun AlphabetJumpDialog(
    show: Boolean,
    targets: List<AlphabetJumpTarget>,
    onSelect: (AlphabetJumpTarget) -> Unit,
    onDismiss: () -> Unit
) {
    if (!show || targets.isEmpty()) return
    Dialog(showDialog = show, onDismissRequest = onDismiss) {
        val listState = rememberScalingLazyListState(initialCenterItemIndex = 0)
        val focusRequester = remember { FocusRequester() }
        LaunchedEffect(show) {
            if (show) {
                try {
                    focusRequester.requestFocus()
                } catch (_: IllegalStateException) {
                    // Focus target not attached yet.
                }
            }
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(WristTunesPalette.Background)
        ) {
            FoundationScalingLazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .rotaryScrollable(
                        behavior = RotaryScrollableDefaults.behavior(scrollableState = listState),
                        focusRequester = focusRequester
                    ),
                autoCentering = null,
                anchorType = ScalingLazyListAnchorType.ItemStart,
                rotaryScrollableBehavior = null,
                contentPadding = PaddingValues(top = 24.dp, bottom = 36.dp, start = 16.dp, end = 16.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                item(key = "hdr") {
                    Text(
                        text = "Jump to Letter",
                        style = MaterialTheme.typography.title3,
                        color = WristTunesPalette.Primary,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(bottom = 4.dp)
                    )
                }
                items(targets, key = { it.label }) { target ->
                    Chip(
                        onClick = { onSelect(target) },
                        modifier = Modifier.fillMaxWidth(),
                        label = {
                            Text(
                                text = target.label,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth()
                            )
                        },
                        colors = ChipDefaults.secondaryChipColors()
                    )
                }
            }
            PositionIndicator(scalingLazyListState = listState)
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
    onShufflePlay: (tracks: List<MediaTrack>) -> Unit = { tracks ->
        if (tracks.isNotEmpty()) onPlayTrack(tracks.shuffled(), 0)
    },
    pagination: TrackListPaginationState = TrackListPaginationState(),
    downloadState: DownloadQueueState = DownloadQueueState(),
    onLoadMore: () -> Unit = {},
    onDownloadAll: ((List<MediaTrack>) -> Unit)? = null,
    isCollectionSynced: Boolean = false,
    onSyncChanges: ((List<MediaTrack>) -> Unit)? = null,
    onTrackLongClick: ((MediaTrack) -> Unit)? = null,
    ratingOverrides: Map<String, Float> = emptyMap(),
    isPinned: Boolean = false,
    onTogglePin: (() -> Unit)? = null
) {
    val columnState = rememberResponsiveColumnState()

    LaunchedEffect(columnState, state, pagination.hasMore, pagination.isLoadingMore, pagination.loadMoreError) {
        val loadedCount = (state as? UiLoadState.Loaded)?.data?.size ?: return@LaunchedEffect
        if (!pagination.hasMore || pagination.isLoadingMore || pagination.loadMoreError != null) {
            return@LaunchedEffect
        }
        snapshotFlow {
            val layout = columnState.state.layoutInfo
            layout.visibleItemsInfo.lastOrNull()?.index ?: 0
        }
            .distinctUntilChanged()
            .collect { lastVisible ->
                // Account for header + action row (+ optional count caption) -> trigger ~8 items early.
                if (lastVisible >= loadedCount - 6) {
                    onLoadMore()
                }
            }
    }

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
                        item { EmptyStateItem("No tracks found.") }
                    } else {
                        item {
                            val showDownloadAction = !isOfflineMode && onDownloadAll != null
                            val allLoadedDownloaded = isCollectionSynced ||
                                (tracks.isNotEmpty() && tracks.all { it.ratingKey in downloadedKeys || it.isOfflineAvailable })
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                // Prominent primary-accented Shuffle button.
                                Button(
                                    onClick = { onShufflePlay(tracks) },
                                    colors = ButtonDefaults.primaryButtonColors(),
                                    modifier = Modifier.size(46.dp)
                                ) {
                                    Icon(
                                        imageVector = PlayerIcons.Shuffle,
                                        contentDescription = "Shuffle",
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                                Button(
                                    onClick = { onPlayTrack(tracks, 0) },
                                    colors = ButtonDefaults.secondaryButtonColors(),
                                    modifier = Modifier.size(42.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.PlayArrow,
                                        contentDescription = "Play All",
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                                if (showDownloadAction) {
                                    Box(
                                        modifier = Modifier.size(48.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (downloadState.isDownloading) {
                                            CircularProgressIndicator(
                                                progress = downloadState.activeProgress.coerceIn(0f, 1f),
                                                indicatorColor = WristTunesPalette.Primary,
                                                trackColor = WristTunesPalette.SurfaceElevated,
                                                strokeWidth = 2.dp,
                                                modifier = Modifier.size(46.dp)
                                            )
                                        }
                                        Button(
                                            onClick = {
                                                if (allLoadedDownloaded && onSyncChanges != null) {
                                                    onSyncChanges(tracks)
                                                } else {
                                                    onDownloadAll(tracks)
                                                }
                                            },
                                            colors = ButtonDefaults.secondaryButtonColors(),
                                            modifier = Modifier.size(if (downloadState.isDownloading) 38.dp else 42.dp)
                                        ) {
                                            Icon(
                                                imageVector = if (allLoadedDownloaded) {
                                                    Icons.Rounded.CheckCircle
                                                } else {
                                                    Icons.Rounded.Download
                                                },
                                                contentDescription = if (allLoadedDownloaded) {
                                                    "Synced, tap to sync changes"
                                                } else {
                                                    "Download All"
                                                },
                                                tint = if (allLoadedDownloaded) {
                                                    WristTunesPalette.Primary
                                                } else {
                                                    WristTunesPalette.OnSurface
                                                },
                                                modifier = Modifier.size(19.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        if (onTogglePin != null) {
                            item(key = "pin_toggle") {
                                CompactChip(
                                    onClick = onTogglePin,
                                    label = {
                                        Text(
                                            text = if (isPinned) "Pinned" else "Pin to top",
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    },
                                    icon = {
                                        Icon(
                                            imageVector = Icons.Rounded.PushPin,
                                            contentDescription = if (isPinned) "Unpin playlist" else "Pin playlist",
                                            tint = if (isPinned) WristTunesPalette.Primary else WristTunesPalette.OnSurfaceMuted,
                                            modifier = Modifier.size(14.dp)
                                        )
                                    },
                                    colors = ChipDefaults.secondaryChipColors()
                                )
                            }
                        }

                        if (pagination.totalCount != null && pagination.totalCount > tracks.size) {
                            item {
                                Text(
                                    text = "${FormatUtils.formatCount(tracks.size)}/${FormatUtils.formatCount(pagination.totalCount)} · Hold track",
                                    style = MaterialTheme.typography.caption3,
                                    color = WristTunesPalette.OnSurfaceMuted,
                                    textAlign = TextAlign.Center,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 2.dp)
                                )
                            }
                        }

                        itemsIndexed(tracks, key = { idx, t -> "${t.ratingKey}_$idx" }) { index, track ->
                            val isSaved = track.ratingKey in downloadedKeys || track.isOfflineAvailable
                            val localThumbFile = remember(track.localThumbPath) {
                                track.localThumbPath?.takeIf { it.isNotBlank() }?.let(::File)
                            }
                            val thumbModel: Any? = when {
                                localThumbFile != null -> localThumbFile
                                isOfflineMode -> null
                                else -> artworkUrlProvider(track.thumbPath)
                            }

                            TrackRow(
                                track = track,
                                thumbModel = thumbModel,
                                isSaved = isSaved,
                                isOfflineMode = isOfflineMode,
                                onPlayClick = { onPlayTrack(tracks, index) },
                                ratingState = TrackRatingState.fromUserRating(
                                    ratingOverrides[track.ratingKey] ?: track.userRating
                                ),
                                onLongPress = if (onTrackLongClick != null) {
                                    { onTrackLongClick(track) }
                                } else {
                                    null
                                }
                            )
                        }

                        if (pagination.isLoadingMore) {
                            item(key = "pagination_loading") {
                                LoadingStateItem("Loading more...")
                            }
                        } else if (pagination.loadMoreError != null) {
                            item(key = "pagination_error") {
                                ErrorStateItem(
                                    message = pagination.loadMoreError,
                                    actionLabel = "Load more",
                                    onAction = onLoadMore
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TrackRow(
    track: MediaTrack,
    thumbModel: Any?,
    isSaved: Boolean,
    isOfflineMode: Boolean,
    onPlayClick: () -> Unit,
    ratingState: TrackRatingState = TrackRatingState.UNRATED,
    onLongPress: (() -> Unit)? = null
) {
    val haptics = LocalHapticFeedback.current
    val duration = FormatUtils.formatDuration(track.durationMs)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clip(RoundedCornerShape(50))
            .background(WristTunesPalette.Surface)
            .combinedClickable(
                role = Role.Button,
                onClick = onPlayClick,
                onLongClick = onLongPress?.let { handler ->
                    {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        handler()
                    }
                }
            )
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ArtworkThumb(
            model = thumbModel,
            contentDescription = null,
            size = 28.dp
        )
        Spacer(modifier = Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = track.title,
                style = MaterialTheme.typography.button,
                color = WristTunesPalette.OnSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                when (ratingState) {
                    TrackRatingState.LIKED -> {
                        Icon(
                            imageVector = Icons.Rounded.Star,
                            contentDescription = "Liked",
                            tint = WristTunesPalette.Primary,
                            modifier = Modifier.size(11.dp)
                        )
                        Spacer(modifier = Modifier.width(3.dp))
                    }
                    TrackRatingState.DISLIKED -> {
                        SlashedStarIcon(
                            contentDescription = "Disliked",
                            tint = WristTunesPalette.OnSurfaceMuted,
                            modifier = Modifier.size(11.dp)
                        )
                        Spacer(modifier = Modifier.width(3.dp))
                    }
                    TrackRatingState.UNRATED -> Unit
                }
                if (isSaved && !isOfflineMode) {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = "Offline",
                        tint = WristTunesPalette.Primary,
                        modifier = Modifier.size(12.dp)
                    )
                    Spacer(modifier = Modifier.width(3.dp))
                }
                Text(
                    text = "${track.artist} · $duration",
                    style = MaterialTheme.typography.caption2,
                    color = WristTunesPalette.OnSurfaceMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
