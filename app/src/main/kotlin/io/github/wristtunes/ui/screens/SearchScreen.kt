package io.github.wristtunes.ui.screens

import android.app.Activity
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Search
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.itemsIndexed
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.ButtonGroup
import androidx.wear.compose.material3.FilledIconButton
import androidx.wear.compose.material3.FilledTonalButton
import androidx.wear.compose.material3.FilledTonalIconButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.ListHeaderDefaults
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.SurfaceTransformation
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.lazy.rememberTransformationSpec
import io.github.wristtunes.data.api.SearchResults
import io.github.wristtunes.data.model.MediaAlbum
import io.github.wristtunes.data.model.MediaArtist
import io.github.wristtunes.data.model.MediaTrack
import io.github.wristtunes.ui.state.UiLoadState
import io.github.wristtunes.ui.theme.WristTunesPalette
import io.github.wristtunes.ui.util.FormatUtils
import java.io.File

@Composable
fun SearchScreen(
    query: String,
    isOfflineMode: Boolean,
    state: UiLoadState<SearchResults>,
    artworkUrlProvider: (String?) -> String?,
    onQueryChange: (String) -> Unit,
    onSubmitSearch: (String) -> Unit,
    onClear: () -> Unit,
    onPlayTrack: (List<MediaTrack>, Int) -> Unit,
    onArtistClick: (MediaArtist) -> Unit,
    onAlbumClick: (MediaAlbum) -> Unit
) {
    val listState = rememberTransformingLazyColumnState()
    val transformationSpec = rememberTransformationSpec()
    val screenWidthDp = LocalConfiguration.current.screenWidthDp
    val isCompactRound = screenWidthDp < 200
    val buttonHeight = if (screenWidthDp >= 210) 46.dp else 42.dp
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val voiceLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val spoken = result.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()
                ?.trim()
            if (!spoken.isNullOrBlank()) {
                onQueryChange(spoken)
                onSubmitSearch(spoken)
            }
        }
    }

    ScreenScaffold(scrollState = listState) { contentPadding ->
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
                    Text(if (isOfflineMode) "Search Offline" else "Search", maxLines = 1)
                }
            }

            item(key = "search_input") {
                val searchFieldState = rememberTextFieldState(initialText = query)
                val latestQuery by rememberUpdatedState(query)
                val latestOnQueryChange by rememberUpdatedState(onQueryChange)

                LaunchedEffect(query) {
                    if (searchFieldState.text.toString() != query) {
                        searchFieldState.setTextAndPlaceCursorAtEnd(query)
                    }
                }
                LaunchedEffect(searchFieldState) {
                    snapshotFlow { searchFieldState.text.toString() }.collect { current ->
                        if (current != latestQuery) {
                            latestOnQueryChange(current)
                        }
                    }
                }

                BasicTextField(
                    state = searchFieldState,
                    lineLimits = TextFieldLineLimits.SingleLine,
                    cursorBrush = SolidColor(WristTunesPalette.Primary),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    onKeyboardAction = {
                        keyboardController?.hide()
                        focusManager.clearFocus()
                        onSubmitSearch(searchFieldState.text.toString())
                    },
                    textStyle = TextStyle(
                        color = WristTunesPalette.OnSurface,
                        fontSize = 14.sp
                    ),
                    modifier = Modifier.m3ContentModifier(this, transformationSpec, 4.dp),
                    decorator = { innerTextField ->
                        Box(
                            contentAlignment = Alignment.CenterStart,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .background(WristTunesPalette.SurfaceElevated, RoundedCornerShape(16.dp))
                                .border(
                                    1.dp,
                                    WristTunesPalette.Primary.copy(alpha = 0.5f),
                                    RoundedCornerShape(16.dp)
                                )
                                .padding(horizontal = 12.dp, vertical = 10.dp)
                        ) {
                            if (searchFieldState.text.isEmpty()) {
                                Text(
                                    text = "Track, artist, album",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = WristTunesPalette.OnSurfaceMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            innerTextField()
                        }
                    }
                )
            }

            item(key = "search_actions") {
                val searchInteraction = remember { MutableInteractionSource() }
                val voiceInteraction = remember { MutableInteractionSource() }
                val clearInteraction = remember { MutableInteractionSource() }
                ButtonGroup(
                    modifier = Modifier.m3ContentModifier(this, transformationSpec, 4.dp)
                        .padding(vertical = 2.dp),
                    spacing = if (isCompactRound) 6.dp else 8.dp,
                    expansionWidth = if (isCompactRound) 8.dp else 10.dp,
                    contentPadding = PaddingValues(horizontal = 4.dp)
                ) {
                    FilledIconButton(
                        onClick = {
                            keyboardController?.hide()
                            focusManager.clearFocus()
                            onSubmitSearch(query)
                        },
                        interactionSource = searchInteraction,
                        modifier = Modifier
                            .weight(1f)
                            .minWidth(34.dp)
                            .animateWidth(searchInteraction)
                            .height(buttonHeight)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = "Search",
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    FilledTonalIconButton(
                        onClick = {
                            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                                putExtra(
                                    RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                                    RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                                )
                                putExtra(RecognizerIntent.EXTRA_PROMPT, "Search music")
                            }
                            try {
                                voiceLauncher.launch(intent)
                            } catch (_: Exception) {
                                // Speech recognizer unavailable on this device.
                            }
                        },
                        interactionSource = voiceInteraction,
                        modifier = Modifier
                            .weight(1f)
                            .minWidth(34.dp)
                            .animateWidth(voiceInteraction)
                            .height(buttonHeight)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Mic,
                            contentDescription = "Voice search",
                            tint = WristTunesPalette.Primary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    if (query.isNotEmpty()) {
                        FilledTonalIconButton(
                            onClick = onClear,
                            interactionSource = clearInteraction,
                            modifier = Modifier
                                .weight(1f)
                                .minWidth(34.dp)
                                .animateWidth(clearInteraction)
                                .height(buttonHeight)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Clear search",
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }

            when (state) {
                UiLoadState.Idle -> {
                    item(key = "idle") {
                        EmptyStateItem(
                            if (isOfflineMode) "Search saved" else "Type or speak"
                        )
                    }
                }

                UiLoadState.Loading -> {
                    item(key = "loading") { LoadingStateItem("Searching…") }
                }

                is UiLoadState.Error -> {
                    item(key = "error") {
                        ErrorStateItem(
                            message = state.message,
                            actionLabel = "Retry",
                            onAction = { onSubmitSearch(query) }
                        )
                    }
                }

                is UiLoadState.Loaded -> {
                    val results = state.data
                    if (results.isEmpty) {
                        item(key = "empty") { EmptyStateItem("No results found.") }
                    } else {
                        if (results.tracks.isNotEmpty()) {
                            item(key = "hdr_tracks") {
                                ListHeader(
                                    transformation = SurfaceTransformation(transformationSpec),
                                    modifier = Modifier.m3ItemModifier(this, transformationSpec, ListHeaderDefaults.minimumTopListContentPadding)
                                ) {
                                    Text("Tracks")
                                }
                            }
                            itemsIndexed(
                                items = results.tracks,
                                key = { idx, it -> "tr_${it.ratingKey}_$idx" },
                                contentType = { _, _ -> "track" }
                            ) { idx, track ->
                                val localThumbFile = remember(track.localThumbPath) {
                                    track.localThumbPath?.takeIf { it.isNotBlank() }?.let(::File)
                                }
                                val thumbModel: Any? = when {
                                    localThumbFile != null -> localThumbFile
                                    isOfflineMode -> null
                                    else -> artworkUrlProvider(track.thumbPath)
                                }
                                FilledTonalButton(
                                    onClick = { onPlayTrack(results.tracks, idx) },
                                    contentPadding = ListRowMetrics.TrackRowContentPadding,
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
                                            trailingText = track.durationMs.takeIf { it > 0L }?.let(FormatUtils::formatDuration),
                                            style = ListRowMetrics.SubtitleStyle,
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    },
                                    icon = {
                                        ArtworkThumb(
                                            model = thumbModel,
                                            contentDescription = null,
                                            size = ListRowMetrics.TrackArtworkSize,
                                            fallbackIcon = Icons.Rounded.MusicNote
                                        )
                                    },
                                    transformation = SurfaceTransformation(transformationSpec),
                                    modifier = Modifier.m3ItemModifier(this, transformationSpec, ButtonDefaults.minimumVerticalListContentPadding)
                                )
                            }
                        }

                        if (results.artists.isNotEmpty()) {
                            item(key = "hdr_artists") {
                                ListHeader(
                                    transformation = SurfaceTransformation(transformationSpec),
                                    modifier = Modifier.m3ItemModifier(this, transformationSpec, ListHeaderDefaults.minimumTopListContentPadding)
                                ) {
                                    Text("Artists")
                                }
                            }
                            items(
                                items = results.artists,
                                key = { "ar_${it.ratingKey}" },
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

                        if (results.albums.isNotEmpty()) {
                            item(key = "hdr_albums") {
                                ListHeader(
                                    transformation = SurfaceTransformation(transformationSpec),
                                    modifier = Modifier.m3ItemModifier(this, transformationSpec, ListHeaderDefaults.minimumTopListContentPadding)
                                ) {
                                    Text("Albums")
                                }
                            }
                            items(
                                items = results.albums,
                                key = { "al_${it.ratingKey}" },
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
                                            style = ListRowMetrics.SubtitleStyle,
                                            modifier = Modifier.fillMaxWidth()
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
    }
}
