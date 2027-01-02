package io.github.wristtunes.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.itemsIndexed
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.CompactButton
import androidx.wear.compose.material3.Dialog
import androidx.wear.compose.material3.FilledTonalButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.ListHeaderDefaults
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.SurfaceTransformation
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.lazy.rememberTransformationSpec
import io.github.wristtunes.data.model.MediaAlbum
import io.github.wristtunes.data.model.MediaArtist
import io.github.wristtunes.data.model.MediaPlaylist
import io.github.wristtunes.data.model.MediaTrack
import io.github.wristtunes.data.model.PlaylistSorter
import io.github.wristtunes.data.model.TrackRatingState
import io.github.wristtunes.data.offline.DownloadQueueState
import io.github.wristtunes.ui.state.CollectionActionType
import io.github.wristtunes.ui.state.TrackListPaginationState
import io.github.wristtunes.ui.state.UiLoadState
import io.github.wristtunes.ui.theme.WristTunesPalette
import io.github.wristtunes.ui.util.AlphabetIndexer
import io.github.wristtunes.ui.util.AlphabetJumpTarget
import io.github.wristtunes.ui.util.FormatUtils
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import java.io.File

@Composable
fun PlaylistsScreen(
    state: UiLoadState<List<MediaPlaylist>>,
    artworkUrlProvider: (String?) -> String?,
    onRetry: () -> Unit,
    onPlaylistClick: (MediaPlaylist) -> Unit,
    pinnedKeys: Set<String> = emptySet(),
    onTogglePin: (MediaPlaylist) -> Unit = {}
) {
    val listState = rememberTransformingLazyColumnState()
    val transformationSpec = rememberTransformationSpec()
    val haptics = LocalHapticFeedback.current
    val sortedPlaylists = remember(state, pinnedKeys) {
        if (state is UiLoadState.Loaded) PlaylistSorter.sort(state.data, pinnedKeys) else emptyList()
    }
    ScreenScaffold(scrollState = listState) { contentPadding ->
        TransformingLazyColumn(
            state = listState,
            contentPadding = contentPadding,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            item(key = "hdr") {
                ListHeader(
                    transformation = SurfaceTransformation(transformationSpec),
                    modifier = Modifier.m3ItemModifier(this, transformationSpec, ListHeaderDefaults.minimumTopListContentPadding)
                ) {
                    Text("Playlists", maxLines = 1)
                }
            }
            when (state) {
                UiLoadState.Idle, UiLoadState.Loading -> item(key = "loading") { LoadingStateItem() }
                is UiLoadState.Error -> item(key = "error") { ErrorStateItem(state.message, onAction = onRetry) }
                is UiLoadState.Loaded -> {
                    if (sortedPlaylists.isEmpty()) {
                        item(key = "empty") { EmptyStateItem("No playlists found.") }
                    } else {
                        items(
                            items = sortedPlaylists,
                            key = { it.ratingKey },
                            contentType = { "playlist" }
                        ) { playlist ->
                            val isPinned = playlist.ratingKey in pinnedKeys
                            FilledTonalButton(
                                onClick = { onPlaylistClick(playlist) },
                                onLongClick = {
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    onTogglePin(playlist)
                                },
                                colors = if (isPinned) {
                                    ButtonDefaults.filledTonalButtonColors(
                                        containerColor = WristTunesPalette.SurfaceElevated,
                                        contentColor = WristTunesPalette.OnSurface,
                                        secondaryContentColor = WristTunesPalette.OnSurfaceMuted,
                                        iconColor = WristTunesPalette.Primary
                                    )
                                } else {
                                    ButtonDefaults.filledTonalButtonColors()
                                },
                                border = if (isPinned) {
                                    BorderStroke(1.dp, WristTunesPalette.Primary.copy(alpha = 0.48f))
                                } else {
                                    null
                                },
                                contentPadding = ListRowMetrics.TrackRowContentPadding,
                                icon = {
                                    ArtworkThumb(
                                        model = artworkUrlProvider(playlist.thumbPath),
                                        contentDescription = null,
                                        size = ListRowMetrics.CollectionArtworkSize,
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
                                },
                                label = {
                                    Text(
                                        text = playlist.title,
                                        style = ListRowMetrics.TitleStyle,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                secondaryLabel = {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        if (isPinned) {
                                            Icon(
                                                imageVector = Icons.Rounded.PushPin,
                                                contentDescription = "Pinned",
                                                tint = WristTunesPalette.Primary,
                                                modifier = Modifier.size(12.dp)
                                            )
                                            Spacer(modifier = Modifier.width(ListRowMetrics.MetaIconGap))
                                        }
                                        Text(
                                            text = FormatUtils.formatTrackCount(playlist.trackCount),
                                            style = ListRowMetrics.SubtitleStyle,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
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
    onPlayCollection: ((List<MediaAlbum>) -> Unit)? = null,
    loadingAction: CollectionActionType? = null
) {
    val listState = rememberTransformingLazyColumnState()
    val transformationSpec = rememberTransformationSpec()
    val view = LocalView.current
    val isAmbient = rememberIsAmbient()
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
    ScreenScaffold(scrollState = listState) { contentPadding ->
        TransformingLazyColumn(
            state = listState,
            contentPadding = contentPadding,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            item(key = "hdr") {
                ListHeader(
                    transformation = SurfaceTransformation(transformationSpec),
                    modifier = Modifier.m3ItemModifier(this, transformationSpec, ListHeaderDefaults.minimumTopListContentPadding)
                ) {
                    Text(headerTitle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            when (state) {
                UiLoadState.Idle, UiLoadState.Loading -> item(key = "loading") { LoadingStateItem() }
                is UiLoadState.Error -> item(key = "error") { ErrorStateItem(state.message, onAction = onRetry) }
                is UiLoadState.Loaded -> {
                    if (state.data.isEmpty()) {
                        item(key = "empty") { EmptyStateItem("No albums found.") }
                    } else {
                        if (hasActionRow) {
                            item(key = "album_actions") {
                                val isCompactRound = LocalConfiguration.current.screenWidthDp < 200
                                val circleSize = if (isCompactRound) 36.dp else 40.dp
                                val buttonGap = if (isCompactRound) 8.dp else 10.dp
                                Row(
                                    modifier = Modifier
                                        .m3ContentModifier(this, transformationSpec, 2.dp)
                                        .padding(vertical = 2.dp),
                                    horizontalArrangement = Arrangement.spacedBy(buttonGap, Alignment.CenterHorizontally),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (onShuffleCollection != null) {
                                        val isShuffleBusy = loadingAction == CollectionActionType.SHUFFLE
                                        Box(
                                            modifier = Modifier
                                                .size(circleSize)
                                                .clip(CircleShape)
                                                .background(WristTunesPalette.Primary)
                                                .clickable(enabled = !isShuffleBusy, role = Role.Button) {
                                                    performWatchHaptic(view, isAmbient)
                                                    onShuffleCollection(state.data)
                                                },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            if (isShuffleBusy) {
                                                SmallIndeterminateSpinner(
                                                    indicatorColor = WristTunesPalette.OnPrimary,
                                                    trackColor = WristTunesPalette.OnPrimary.copy(alpha = 0.28f),
                                                    strokeWidth = 2.dp,
                                                    modifier = Modifier.size(19.dp)
                                                )
                                            } else {
                                                Icon(
                                                    imageVector = PlayerIcons.Shuffle,
                                                    contentDescription = "Shuffle",
                                                    tint = WristTunesPalette.OnPrimary,
                                                    modifier = Modifier.size(19.dp)
                                                )
                                            }
                                        }
                                    }
                                    if (onPlayCollection != null) {
                                        val isPlayBusy = loadingAction == CollectionActionType.PLAY
                                        Box(
                                            modifier = Modifier
                                                .size(circleSize)
                                                .clip(CircleShape)
                                                .background(WristTunesPalette.SurfaceElevated)
                                                .clickable(enabled = !isPlayBusy, role = Role.Button) {
                                                    performWatchHaptic(view, isAmbient)
                                                    onPlayCollection(state.data)
                                                },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            if (isPlayBusy) {
                                                SmallIndeterminateSpinner(
                                                    indicatorColor = WristTunesPalette.Primary,
                                                    strokeWidth = 2.dp,
                                                    modifier = Modifier.size(19.dp)
                                                )
                                            } else {
                                                Icon(
                                                    imageVector = Icons.Rounded.PlayArrow,
                                                    contentDescription = "Play All",
                                                    tint = WristTunesPalette.OnSurface,
                                                    modifier = Modifier.size(21.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        if (albumJumpTargets.isNotEmpty()) {
                            item(key = "album_jump_az") {
                                Box(
                                    modifier = Modifier.m3ContentModifier(this, transformationSpec, 2.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    CompactButton(
                                        onClick = { showJumpDialog = true },
                                        colors = ButtonDefaults.filledTonalButtonColors(),
                                        label = { Text("Jump A–Z", maxLines = 1) },
                                        icon = {
                                            Icon(
                                                imageVector = Icons.Rounded.SortByAlpha,
                                                contentDescription = "Jump to letter",
                                                tint = WristTunesPalette.Primary,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    )
                                }
                            }
                        }
                        items(
                            items = state.data,
                            key = { it.ratingKey },
                            contentType = { "album" }
                        ) { album ->
                            FilledTonalButton(
                                onClick = { onAlbumClick(album) },
                                contentPadding = ListRowMetrics.TrackRowContentPadding,
                                label = {
                                    Text(
                                        text = album.title,
                                        style = ListRowMetrics.TitleStyle,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                secondaryLabel = {
                                    SecondaryMetaRow(
                                        primaryText = album.artistName,
                                        trailingText = album.year?.toString(),
                                        style = ListRowMetrics.SubtitleStyle
                                    )
                                },
                                icon = {
                                    ArtworkThumb(
                                        model = artworkUrlProvider(album.thumbPath),
                                        contentDescription = null,
                                        size = ListRowMetrics.CollectionArtworkSize,
                                        fallbackIcon = Icons.Rounded.Album
                                    )
                                },
                                transformation = SurfaceTransformation(transformationSpec),
                                modifier = Modifier.m3ItemModifier(this, transformationSpec, ButtonDefaults.minimumVerticalListContentPadding)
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
            scope.launch { listState.scrollToItem(target.itemIndex) }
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
    onShuffleAllLibrary: () -> Unit = {},
    isShuffleAllLoading: Boolean = false
) {
    val listState = rememberTransformingLazyColumnState()
    val transformationSpec = rememberTransformationSpec()
    val view = LocalView.current
    val isAmbient = rememberIsAmbient()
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
    ScreenScaffold(scrollState = listState) { contentPadding ->
        TransformingLazyColumn(
            state = listState,
            contentPadding = contentPadding,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            item(key = "hdr") {
                ListHeader(
                    transformation = SurfaceTransformation(transformationSpec),
                    modifier = Modifier.m3ItemModifier(this, transformationSpec, ListHeaderDefaults.minimumTopListContentPadding)
                ) {
                    Text("Artists", maxLines = 1)
                }
            }
            item(key = "shuffle_all_library") {
                Button(
                    onClick = onShuffleAllLibrary,
                    enabled = !isShuffleAllLoading,
                    label = {
                        Text(
                            text = if (isShuffleAllLoading) "Shuffling…" else "Shuffle All",
                            style = ListRowMetrics.TitleStyle,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    secondaryLabel = {
                        Text(
                            text = "Full library mix",
                            style = ListRowMetrics.SubtitleStyle,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    icon = {
                        Box(modifier = Modifier.size(ListRowMetrics.MenuIconBoxSize), contentAlignment = Alignment.Center) {
                            if (isShuffleAllLoading) {
                                SmallIndeterminateSpinner(
                                    indicatorColor = WristTunesPalette.OnPrimary,
                                    trackColor = WristTunesPalette.OnPrimary.copy(alpha = 0.28f),
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(18.dp)
                                )
                            } else {
                                Icon(
                                    imageVector = PlayerIcons.Shuffle,
                                    contentDescription = "Shuffle all library tracks",
                                    modifier = Modifier.size(ListRowMetrics.MenuIconSize)
                                )
                            }
                        }
                    },
                    transformation = SurfaceTransformation(transformationSpec),
                    modifier = Modifier.m3ItemModifier(this, transformationSpec, ButtonDefaults.minimumVerticalListContentPadding)
                )
            }
            if (jumpTargets.isNotEmpty()) {
                item(key = "artist_jump_az") {
                    Box(
                        modifier = Modifier.m3ContentModifier(this, transformationSpec, 2.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CompactButton(
                            onClick = { showJumpDialog = true },
                            colors = ButtonDefaults.filledTonalButtonColors(),
                            label = { Text("Jump A–Z", maxLines = 1) },
                            icon = {
                                Icon(
                                    imageVector = Icons.Rounded.SortByAlpha,
                                    contentDescription = "Jump to letter",
                                    tint = WristTunesPalette.Primary,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        )
                    }
                }
            }
            when (state) {
                UiLoadState.Idle, UiLoadState.Loading -> item(key = "loading") { LoadingStateItem() }
                is UiLoadState.Error -> item(key = "error") { ErrorStateItem(state.message, onAction = onRetry) }
                is UiLoadState.Loaded -> {
                    if (state.data.isEmpty()) {
                        item(key = "empty") { EmptyStateItem("No artists found.") }
                    } else {
                        items(
                            items = state.data,
                            key = { it.ratingKey },
                            contentType = { "artist" }
                        ) { artist ->
                            FilledTonalButton(
                                onClick = { onArtistClick(artist) },
                                contentPadding = ListRowMetrics.TrackRowContentPadding,
                                label = {
                                    Text(
                                        text = artist.title,
                                        style = ListRowMetrics.TitleStyle,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                icon = {
                                    ArtworkThumb(
                                        model = artworkUrlProvider(artist.thumbPath),
                                        contentDescription = null,
                                        size = ListRowMetrics.CollectionArtworkSize,
                                        fallbackIcon = Icons.Rounded.Person
                                    )
                                },
                                transformation = SurfaceTransformation(transformationSpec),
                                modifier = Modifier.m3ItemModifier(this, transformationSpec, ButtonDefaults.minimumVerticalListContentPadding)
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
            scope.launch { listState.scrollToItem(target.itemIndex) }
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
    Dialog(visible = show, onDismissRequest = onDismiss) {
        val listState = rememberTransformingLazyColumnState()
        val transformationSpec = rememberTransformationSpec()
        ScreenScaffold(
            scrollState = listState,
            contentPadding = PaddingValues(top = 24.dp, bottom = 36.dp, start = 16.dp, end = 16.dp)
        ) { contentPadding ->
            TransformingLazyColumn(
                state = listState,
                contentPadding = contentPadding,
                verticalArrangement = Arrangement.spacedBy(4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .fillMaxSize()
                    .background(WristTunesPalette.Background)
            ) {
                item(key = "hdr") {
                    ListHeader(
                        transformation = SurfaceTransformation(transformationSpec),
                        modifier = Modifier.m3ItemModifier(this, transformationSpec, ListHeaderDefaults.minimumTopListContentPadding)
                    ) {
                        Text(
                            text = "Jump to Letter",
                            style = MaterialTheme.typography.titleMedium,
                            color = WristTunesPalette.Primary,
                            textAlign = TextAlign.Center
                        )
                    }
                }
                items(
                    items = targets,
                    key = { it.label },
                    contentType = { "jump_target" }
                ) { target ->
                    FilledTonalButton(
                        onClick = { onSelect(target) },
                        label = {
                            Text(
                                text = target.label,
                                style = ListRowMetrics.TitleStyle,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth()
                            )
                        },
                        transformation = SurfaceTransformation(transformationSpec),
                        modifier = Modifier.m3ItemModifier(this, transformationSpec, ButtonDefaults.minimumVerticalListContentPadding)
                    )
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
    onTogglePin: (() -> Unit)? = null,
    loadingAction: CollectionActionType? = null
) {
    val listState = rememberTransformingLazyColumnState()
    val transformationSpec = rememberTransformationSpec()
    val view = LocalView.current
    val isAmbient = rememberIsAmbient()

    LaunchedEffect(listState, state, pagination.hasMore, pagination.isLoadingMore, pagination.loadMoreError) {
        val loadedCount = (state as? UiLoadState.Loaded)?.data?.size ?: return@LaunchedEffect
        if (!pagination.hasMore || pagination.isLoadingMore || pagination.loadMoreError != null) {
            return@LaunchedEffect
        }
        snapshotFlow {
            val layout = listState.layoutInfo
            layout.visibleItems.lastOrNull()?.index ?: 0
        }
            .distinctUntilChanged()
            .collect { lastVisible ->
                // Account for header + action row (+ optional count caption) -> trigger ~8 items early.
                if (lastVisible >= loadedCount - 6) {
                    onLoadMore()
                }
            }
    }

    ScreenScaffold(scrollState = listState) { contentPadding ->
        TransformingLazyColumn(
            state = listState,
            contentPadding = contentPadding,
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            item(key = "hdr") {
                ListHeader(
                    transformation = SurfaceTransformation(transformationSpec),
                    modifier = Modifier.m3ItemModifier(this, transformationSpec, 2.dp)
                ) {
                    Text(
                        text = title,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center
                    )
                }
            }

            when (state) {
                UiLoadState.Idle, UiLoadState.Loading -> item(key = "loading") { LoadingStateItem() }
                is UiLoadState.Error -> item(key = "error") { ErrorStateItem(state.message, onAction = onRetry) }
                is UiLoadState.Loaded -> {
                    val tracks = state.data
                    if (tracks.isEmpty()) {
                        item(key = "empty") { EmptyStateItem("No tracks found.") }
                    } else {
                        item(key = "track_actions") {
                            val isCompactRound = LocalConfiguration.current.screenWidthDp < 200
                            val circleSize = if (isCompactRound) 36.dp else 40.dp
                            val buttonGap = if (isCompactRound) 6.dp else 8.dp
                            val showDownloadAction = !isOfflineMode && onDownloadAll != null
                            val allLoadedDownloaded = isCollectionSynced ||
                                (tracks.isNotEmpty() && tracks.all { it.ratingKey in downloadedKeys || it.isOfflineAvailable })
                            Row(
                                modifier = Modifier
                                    .m3ContentModifier(this, transformationSpec, 2.dp)
                                    .padding(vertical = 2.dp),
                                horizontalArrangement = Arrangement.spacedBy(buttonGap, Alignment.CenterHorizontally),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                val isShuffleBusy = loadingAction == CollectionActionType.SHUFFLE
                                Box(
                                    modifier = Modifier
                                        .size(circleSize)
                                        .clip(CircleShape)
                                        .background(WristTunesPalette.Primary)
                                        .clickable(enabled = !isShuffleBusy, role = Role.Button) {
                                            performWatchHaptic(view, isAmbient)
                                            onShufflePlay(tracks)
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (isShuffleBusy) {
                                        SmallIndeterminateSpinner(
                                            indicatorColor = WristTunesPalette.OnPrimary,
                                            trackColor = WristTunesPalette.OnPrimary.copy(alpha = 0.28f),
                                            strokeWidth = 2.dp,
                                            modifier = Modifier.size(19.dp)
                                        )
                                    } else {
                                        Icon(
                                            imageVector = PlayerIcons.Shuffle,
                                            contentDescription = "Shuffle",
                                            tint = WristTunesPalette.OnPrimary,
                                            modifier = Modifier.size(19.dp)
                                        )
                                    }
                                }
                                val isPlayBusy = loadingAction == CollectionActionType.PLAY
                                Box(
                                    modifier = Modifier
                                        .size(circleSize)
                                        .clip(CircleShape)
                                        .background(WristTunesPalette.SurfaceElevated)
                                        .clickable(enabled = !isPlayBusy, role = Role.Button) {
                                            performWatchHaptic(view, isAmbient)
                                            onPlayTrack(tracks, 0)
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (isPlayBusy) {
                                        SmallIndeterminateSpinner(
                                            indicatorColor = WristTunesPalette.Primary,
                                            strokeWidth = 2.dp,
                                            modifier = Modifier.size(19.dp)
                                        )
                                    } else {
                                        Icon(
                                            imageVector = Icons.Rounded.PlayArrow,
                                            contentDescription = "Play All",
                                            tint = WristTunesPalette.OnSurface,
                                            modifier = Modifier.size(21.dp)
                                        )
                                    }
                                }
                                if (showDownloadAction) {
                                    Box(
                                        modifier = Modifier
                                            .size(circleSize)
                                            .clip(CircleShape)
                                            .background(WristTunesPalette.SurfaceElevated)
                                            .clickable(role = Role.Button) {
                                                performWatchHaptic(view, isAmbient)
                                                if (allLoadedDownloaded && onSyncChanges != null) {
                                                    onSyncChanges(tracks)
                                                } else {
                                                    onDownloadAll(tracks)
                                                }
                                            },
                                        contentAlignment = Alignment.Center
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
                                        if (downloadState.isDownloading) {
                                            SmallCircularProgress(
                                                progress = downloadState.activeProgress,
                                                modifier = Modifier.fillMaxSize()
                                            )
                                        }
                                    }
                                }
                                if (onTogglePin != null) {
                                    Box(
                                        modifier = Modifier
                                            .size(circleSize)
                                            .clip(CircleShape)
                                            .background(
                                                if (isPinned) {
                                                    WristTunesPalette.PrimaryContainer
                                                } else {
                                                    WristTunesPalette.SurfaceElevated
                                                }
                                            )
                                            .then(
                                                if (isPinned) {
                                                    Modifier.border(
                                                        width = 1.5.dp,
                                                        color = WristTunesPalette.Primary,
                                                        shape = CircleShape
                                                    )
                                                } else {
                                                    Modifier
                                                }
                                            )
                                            .clickable(role = Role.Button) {
                                                performWatchHaptic(view, isAmbient)
                                                onTogglePin()
                                            },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.PushPin,
                                            contentDescription = if (isPinned) "Unpin playlist" else "Pin playlist",
                                            tint = if (isPinned) {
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

                        if (pagination.totalCount != null && pagination.totalCount > tracks.size) {
                            item(key = "pagination_hint") {
                                Text(
                                    text = "${FormatUtils.formatCount(tracks.size)}/${FormatUtils.formatCount(pagination.totalCount)} · Hold for menu",
                                    style = MaterialTheme.typography.bodyExtraSmall,
                                    color = WristTunesPalette.OnSurfaceMuted,
                                    textAlign = TextAlign.Center,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier
                                        .m3ContentModifier(this, transformationSpec, 0.dp)
                                        .padding(horizontal = 12.dp, vertical = 1.dp)
                                )
                            }
                        }

                        itemsIndexed(
                            items = tracks,
                            key = { idx, t -> "${t.ratingKey}_$idx" },
                            contentType = { _, _ -> "track" }
                        ) { index, track ->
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
                                },
                                transformation = SurfaceTransformation(transformationSpec),
                                modifier = Modifier.m3ItemModifier(this, transformationSpec, ButtonDefaults.minimumVerticalListContentPadding)
                            )
                        }

                        if (pagination.isLoadingMore) {
                            item(key = "pagination_loading") {
                                LoadingStateItem("Loading more…")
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

@Composable
private fun TrackRow(
    track: MediaTrack,
    thumbModel: Any?,
    isSaved: Boolean,
    isOfflineMode: Boolean,
    onPlayClick: () -> Unit,
    transformation: SurfaceTransformation,
    modifier: Modifier = Modifier,
    ratingState: TrackRatingState = TrackRatingState.UNRATED,
    onLongPress: (() -> Unit)? = null
) {
    val haptics = LocalHapticFeedback.current
    val duration = track.durationMs.takeIf { it > 0L }?.let(FormatUtils::formatDuration)
    FilledTonalButton(
        onClick = onPlayClick,
        onLongClick = onLongPress?.let { handler ->
            {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                handler()
            }
        },
        contentPadding = ListRowMetrics.TrackRowContentPadding,
        icon = {
            ArtworkThumb(
                model = thumbModel,
                contentDescription = null,
                size = ListRowMetrics.TrackArtworkSize
            )
        },
        label = {
            Text(
                text = track.title,
                style = ListRowMetrics.TitleStyle,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        secondaryLabel = {
            SecondaryMetaRow(
                primaryText = track.artist,
                trailingText = duration,
                style = ListRowMetrics.SubtitleStyle,
                modifier = Modifier.fillMaxWidth(),
                leadingContent = if (ratingState != TrackRatingState.UNRATED || (isSaved && !isOfflineMode)) {
                    {
                        when (ratingState) {
                            TrackRatingState.LIKED -> {
                                Icon(
                                    imageVector = Icons.Rounded.Star,
                                    contentDescription = "Liked",
                                    tint = WristTunesPalette.Primary,
                                    modifier = Modifier.size(ListRowMetrics.MetaIconSize)
                                )
                                Spacer(modifier = Modifier.width(ListRowMetrics.MetaIconGap))
                            }
                            TrackRatingState.DISLIKED -> {
                                SlashedStarIcon(
                                    contentDescription = "Disliked",
                                    tint = WristTunesPalette.OnSurfaceMuted,
                                    modifier = Modifier.size(ListRowMetrics.MetaIconSize)
                                )
                                Spacer(modifier = Modifier.width(ListRowMetrics.MetaIconGap))
                            }
                            TrackRatingState.UNRATED -> Unit
                        }
                        if (isSaved && !isOfflineMode) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = "Offline",
                                tint = WristTunesPalette.Primary,
                                modifier = Modifier.size(ListRowMetrics.MetaIconSize)
                            )
                            Spacer(modifier = Modifier.width(ListRowMetrics.MetaIconGap))
                        }
                    }
                } else {
                    null
                }
            )
        },
        transformation = transformation,
        modifier = modifier
    )
}
