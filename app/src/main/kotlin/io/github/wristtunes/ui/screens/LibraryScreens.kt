package io.github.wristtunes.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SortByAlpha
import androidx.compose.material.icons.rounded.Star
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.Job
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.focus.FocusRequester
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn as FoundationScalingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.foundation.rotary.RotaryScrollableDefaults
import androidx.wear.compose.foundation.rotary.rotaryScrollable
import androidx.wear.compose.material.PositionIndicator
import androidx.wear.compose.material.dialog.Dialog
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.itemsIndexed
import androidx.wear.compose.material.Button
import androidx.wear.compose.material.ButtonDefaults
import androidx.wear.compose.material.Chip
import androidx.wear.compose.material.ChipDefaults
import androidx.wear.compose.material.CircularProgressIndicator
import androidx.wear.compose.material.CompactButton
import androidx.wear.compose.material.CompactChip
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
import io.github.wristtunes.data.model.PlaylistSorter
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
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.roundToInt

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
                                    contentDescription = playlist.title,
                                    size = 40.dp,
                                    fallbackIcon = Icons.AutoMirrored.Rounded.QueueMusic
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
                                                    imageVector = Icons.Rounded.Shuffle,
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
                                        contentDescription = album.title,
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
                            imageVector = Icons.Rounded.Shuffle,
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
                                        contentDescription = artist.title,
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
            if (show) runCatching { focusRequester.requestFocus() }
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
    onDownloadTrack: ((MediaTrack) -> Unit)? = null,
    onDeleteTrack: ((MediaTrack) -> Unit)? = null,
    onTrackLongClick: ((MediaTrack) -> Unit)? = null,
    ratingOverrides: Map<String, Float> = emptyMap(),
    isPinned: Boolean = false,
    onTogglePin: (() -> Unit)? = null
) {
    val columnState = rememberResponsiveColumnState()
    var revealedRowKey by remember(title) { mutableStateOf<String?>(null) }

    LaunchedEffect(columnState.state.isScrollInProgress) {
        if (columnState.state.isScrollInProgress && revealedRowKey != null) {
            revealedRowKey = null
        }
    }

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
                        item { EmptyStateItem("No tracks available.") }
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
                                        imageVector = Icons.Rounded.Shuffle,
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
                                        modifier = Modifier.size(42.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (downloadState.isDownloading) {
                                            CircularProgressIndicator(
                                                progress = downloadState.activeProgress.coerceIn(0f, 1f),
                                                indicatorColor = WristTunesPalette.Primary,
                                                trackColor = WristTunesPalette.SurfaceElevated,
                                                strokeWidth = 2.dp,
                                                modifier = Modifier.size(42.dp)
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
                                            modifier = Modifier.size(if (downloadState.isDownloading) 36.dp else 42.dp)
                                        ) {
                                            Icon(
                                                imageVector = if (allLoadedDownloaded) {
                                                    Icons.Rounded.CheckCircle
                                                } else {
                                                    Icons.Rounded.Download
                                                },
                                                contentDescription = if (allLoadedDownloaded) "Synced" else "Download All",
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
                                    text = "${FormatUtils.formatCount(tracks.size)} of ${FormatUtils.formatCount(pagination.totalCount)} · Swipe or hold",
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
                            val rowKey = "${track.ratingKey}_$index"
                            val isSaved = track.ratingKey in downloadedKeys || track.isOfflineAvailable
                            val localThumbFile = remember(track.localThumbPath) {
                                track.localThumbPath?.takeIf { it.isNotBlank() }?.let(::File)
                            }
                            val thumbModel: Any? = when {
                                localThumbFile != null -> localThumbFile
                                isOfflineMode -> null
                                else -> artworkUrlProvider(track.thumbPath)
                            }

                            val hasAction = (isOfflineMode && onDeleteTrack != null) ||
                                (!isOfflineMode && onDownloadTrack != null)

                            SwipeableTrackRow(
                                rowKey = rowKey,
                                track = track,
                                thumbModel = thumbModel,
                                isSaved = isSaved,
                                isOfflineMode = isOfflineMode,
                                hasTrailingAction = hasAction,
                                isRevealed = revealedRowKey == rowKey,
                                onRevealChange = { revealed ->
                                    revealedRowKey = if (revealed) {
                                        rowKey
                                    } else if (revealedRowKey == rowKey) {
                                        null
                                    } else {
                                        revealedRowKey
                                    }
                                },
                                onPlayClick = { onPlayTrack(tracks, index) },
                                ratingState = io.github.wristtunes.data.model.TrackRatingState.fromUserRating(
                                    ratingOverrides[track.ratingKey] ?: track.userRating
                                ),
                                onLongPress = if (onTrackLongClick != null) {
                                    { onTrackLongClick(track) }
                                } else {
                                    null
                                },
                                onActionClick = {
                                    revealedRowKey = null
                                    if (isOfflineMode && onDeleteTrack != null) {
                                        onDeleteTrack(track)
                                    } else if (!isSaved && onDownloadTrack != null) {
                                        onDownloadTrack(track)
                                    }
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
private fun SwipeableTrackRow(
    rowKey: String,
    track: MediaTrack,
    thumbModel: Any?,
    isSaved: Boolean,
    isOfflineMode: Boolean,
    hasTrailingAction: Boolean,
    isRevealed: Boolean,
    onRevealChange: (Boolean) -> Unit,
    onPlayClick: () -> Unit,
    ratingState: io.github.wristtunes.data.model.TrackRatingState = io.github.wristtunes.data.model.TrackRatingState.UNRATED,
    onLongPress: (() -> Unit)? = null,
    onActionClick: () -> Unit
) {
    val density = LocalDensity.current
    val revealWidthPx = remember(density) { with(density) { 52.dp.toPx() } }
    val rawOffset = remember(rowKey) { mutableFloatStateOf(0f) }
    val settleAnim = remember(rowKey) { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val settleJobRef = remember(rowKey) { AtomicReference<Job?>(null) }

    fun animateOffsetTo(target: Float) {
        val nextJob = scope.launch {
            settleAnim.snapTo(rawOffset.floatValue)
            settleAnim.animateTo(target, animationSpec = tween(durationMillis = 160)) {
                rawOffset.floatValue = value
            }
        }
        settleJobRef.getAndSet(nextJob)?.cancel()
    }

    LaunchedEffect(isRevealed, hasTrailingAction, revealWidthPx) {
        val target = if (isRevealed && hasTrailingAction) -revealWidthPx else 0f
        if (rawOffset.floatValue != target) {
            animateOffsetTo(target)
        }
    }

    val showAction by remember(hasTrailingAction, revealWidthPx) {
        derivedStateOf { hasTrailingAction && (-rawOffset.floatValue / revealWidthPx) > 0.02f }
    }

    Box(modifier = Modifier.fillMaxWidth()) {
        if (showAction) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 4.dp)
                    .graphicsLayer {
                        alpha = (-rawOffset.floatValue / revealWidthPx).coerceIn(0f, 1f)
                    }
            ) {
                if (isOfflineMode) {
                    CompactButton(
                        onClick = {
                            if (hasTrailingAction && (-rawOffset.floatValue / revealWidthPx) > 0.25f) {
                                onActionClick()
                            }
                        },
                        colors = ButtonDefaults.secondaryButtonColors()
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Delete,
                            contentDescription = "Delete",
                            tint = WristTunesPalette.Error,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                } else {
                    CompactButton(
                        onClick = {
                            if (hasTrailingAction && (-rawOffset.floatValue / revealWidthPx) > 0.25f) {
                                onActionClick()
                            }
                        },
                        colors = ButtonDefaults.secondaryButtonColors()
                    ) {
                        Icon(
                            imageVector = if (isSaved) Icons.Rounded.CheckCircle else Icons.Rounded.Download,
                            contentDescription = if (isSaved) "Downloaded" else "Download",
                            tint = if (isSaved) WristTunesPalette.Primary else WristTunesPalette.OnSurface,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }

        // Handle only left-swipes when closed so Wear OS right-swipe back navigation and
        // vertical ScalingLazyColumn scrolling remain completely unblocked.
        val swipeModifier = if (hasTrailingAction) {
            Modifier.pointerInput(rowKey, isRevealed, revealWidthPx) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val velocityTracker = VelocityTracker()
                    velocityTracker.addPosition(down.uptimeMillis, down.position)
                    var claimedLeftOrClose = false
                    val dragChange = awaitHorizontalTouchSlopOrCancellation(down.id) { change, overSlop ->
                        val movingLeft = overSlop < 0f
                        val canCloseRight = overSlop > 0f && (isRevealed || rawOffset.floatValue < -1f)
                        if (movingLeft || canCloseRight) {
                            claimedLeftOrClose = true
                            change.consume()
                        }
                    }
                    if (!claimedLeftOrClose || dragChange == null) {
                        return@awaitEachGesture
                    }
                    settleJobRef.getAndSet(null)?.cancel()
                    velocityTracker.addPosition(dragChange.uptimeMillis, dragChange.position)
                    val initialDelta = dragChange.positionChange().x
                    if (initialDelta < 0f || rawOffset.floatValue < 0f) {
                        rawOffset.floatValue = (rawOffset.floatValue + initialDelta).coerceIn(-revealWidthPx, 0f)
                    }
                    horizontalDrag(dragChange.id) { change ->
                        val delta = change.positionChange().x
                        if (delta < 0f || rawOffset.floatValue < 0f) {
                            change.consume()
                            velocityTracker.addPosition(change.uptimeMillis, change.position)
                            rawOffset.floatValue = (rawOffset.floatValue + delta).coerceIn(-revealWidthPx, 0f)
                        }
                    }
                    val velocityX = velocityTracker.calculateVelocity().x
                    val shouldOpen = rawOffset.floatValue < -revealWidthPx * 0.35f || velocityX < -300f
                    onRevealChange(shouldOpen)
                    animateOffsetTo(if (shouldOpen) -revealWidthPx else 0f)
                }
            }
        } else {
            Modifier
        }

        val duration = FormatUtils.formatDuration(track.durationMs)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp)
                .offset { IntOffset(rawOffset.floatValue.roundToInt(), 0) }
                .clip(RoundedCornerShape(50))
                .background(WristTunesPalette.Surface)
                .then(swipeModifier)
                .combinedClickable(
                    role = Role.Button,
                    onClick = {
                        if (rawOffset.floatValue < -1f || isRevealed) {
                            onRevealChange(false)
                            animateOffsetTo(0f)
                        } else {
                            onPlayClick()
                        }
                    },
                    onLongClick = onLongPress ?: if (hasTrailingAction) {
                        { onRevealChange(!isRevealed) }
                    } else {
                        null
                    }
                )
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ArtworkThumb(
                model = thumbModel,
                contentDescription = track.title,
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
                        io.github.wristtunes.data.model.TrackRatingState.LIKED -> {
                            Icon(
                                imageVector = Icons.Rounded.Star,
                                contentDescription = "Liked",
                                tint = WristTunesPalette.Primary,
                                modifier = Modifier.size(11.dp)
                            )
                            Spacer(modifier = Modifier.width(3.dp))
                        }
                        io.github.wristtunes.data.model.TrackRatingState.DISLIKED -> {
                            SlashedStarIcon(
                                contentDescription = "Disliked",
                                tint = WristTunesPalette.OnSurfaceMuted,
                                modifier = Modifier.size(11.dp)
                            )
                            Spacer(modifier = Modifier.width(3.dp))
                        }
                        io.github.wristtunes.data.model.TrackRatingState.UNRATED -> Unit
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
}
