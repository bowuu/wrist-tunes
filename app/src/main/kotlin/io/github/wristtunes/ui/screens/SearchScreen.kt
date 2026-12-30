package io.github.wristtunes.ui.screens

import android.app.Activity
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.itemsIndexed
import androidx.wear.compose.material.Button
import androidx.wear.compose.material.ButtonDefaults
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
import io.github.wristtunes.data.api.SearchResults
import io.github.wristtunes.data.model.MediaAlbum
import io.github.wristtunes.data.model.MediaArtist
import io.github.wristtunes.data.model.MediaTrack
import io.github.wristtunes.ui.state.UiLoadState
import io.github.wristtunes.ui.theme.WristTunesPalette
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
    val columnState = rememberResponsiveColumnState()
    val buttonSize = if (LocalConfiguration.current.screenWidthDp >= 210) 48.dp else 44.dp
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

    ScreenScaffold(scrollState = columnState) {
        ScalingLazyColumn(columnState = columnState) {
            item {
                ResponsiveListHeader(contentPadding = ListHeaderDefaults.firstItemPadding()) {
                    Text(if (isOfflineMode) "Search Offline" else "Search", maxLines = 1)
                }
            }

            item {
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
                        fontSize = 13.sp
                    ),
                    modifier = Modifier.fillMaxWidth(),
                    decorator = { innerTextField ->
                        Box(
                            contentAlignment = Alignment.CenterStart,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .background(WristTunesPalette.SurfaceElevated, RoundedCornerShape(14.dp))
                                .border(
                                    1.dp,
                                    WristTunesPalette.Primary.copy(alpha = 0.5f),
                                    RoundedCornerShape(14.dp)
                                )
                                .padding(horizontal = 12.dp, vertical = 10.dp)
                        ) {
                            if (searchFieldState.text.isEmpty()) {
                                Text(
                                    text = "Track, artist, album",
                                    style = MaterialTheme.typography.caption2,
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

            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Button(
                        onClick = { onSubmitSearch(query) },
                        colors = ButtonDefaults.primaryButtonColors(),
                        modifier = Modifier.size(buttonSize)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = "Search",
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Button(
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
                        colors = ButtonDefaults.secondaryButtonColors(),
                        modifier = Modifier.size(buttonSize)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Mic,
                            contentDescription = "Voice search",
                            tint = WristTunesPalette.Primary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    if (query.isNotEmpty()) {
                        Button(
                            onClick = onClear,
                            colors = ButtonDefaults.secondaryButtonColors(),
                            modifier = Modifier.size(buttonSize)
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
                    item {
                        EmptyStateItem(
                            if (isOfflineMode) {
                                "Search downloaded music."
                            } else {
                                "Type or speak to search."
                            }
                        )
                    }
                }

                UiLoadState.Loading -> {
                    item { LoadingStateItem("Searching…") }
                }

                is UiLoadState.Error -> {
                    item {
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
                        item { EmptyStateItem("No matches.") }
                    } else {
                        if (results.tracks.isNotEmpty()) {
                            item {
                                ResponsiveListHeader { Text("Tracks") }
                            }
                            itemsIndexed(results.tracks, key = { _, it -> "tr_${it.ratingKey}" }) { idx, track ->
                                val localThumbFile = remember(track.localThumbPath) {
                                    track.localThumbPath?.takeIf { it.isNotBlank() }?.let(::File)
                                }
                                val thumbModel: Any? = when {
                                    localThumbFile != null -> localThumbFile
                                    isOfflineMode -> null
                                    else -> artworkUrlProvider(track.thumbPath)
                                }
                                Chip(
                                    onClick = { onPlayTrack(results.tracks, idx) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 50.dp),
                                    label = {
                                        Text(track.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    },
                                    secondaryLabel = {
                                        Text(
                                            text = track.artist,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    },
                                    icon = {
                                        ArtworkThumb(
                                            model = thumbModel,
                                            contentDescription = null,
                                            size = 32.dp,
                                            fallbackIcon = Icons.Rounded.MusicNote
                                        )
                                    },
                                    colors = ChipDefaults.secondaryChipColors()
                                )
                            }
                        }

                        if (results.artists.isNotEmpty()) {
                            item {
                                ResponsiveListHeader { Text("Artists") }
                            }
                            items(results.artists, key = { "ar_${it.ratingKey}" }) { artist ->
                                Chip(
                                    onClick = { onArtistClick(artist) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 50.dp),
                                    label = {
                                        Text(artist.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    },
                                    icon = {
                                        ArtworkThumb(
                                            model = artworkUrlProvider(artist.thumbPath),
                                            contentDescription = null,
                                            size = 32.dp,
                                            fallbackIcon = Icons.Rounded.Person
                                        )
                                    },
                                    colors = ChipDefaults.secondaryChipColors()
                                )
                            }
                        }

                        if (results.albums.isNotEmpty()) {
                            item {
                                ResponsiveListHeader { Text("Albums") }
                            }
                            items(results.albums, key = { "al_${it.ratingKey}" }) { album ->
                                Chip(
                                    onClick = { onAlbumClick(album) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 50.dp),
                                    label = {
                                        Text(album.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    },
                                    secondaryLabel = {
                                        Text(
                                            text = album.artistName,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    },
                                    icon = {
                                        ArtworkThumb(
                                            model = artworkUrlProvider(album.thumbPath),
                                            contentDescription = null,
                                            size = 32.dp,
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
}
