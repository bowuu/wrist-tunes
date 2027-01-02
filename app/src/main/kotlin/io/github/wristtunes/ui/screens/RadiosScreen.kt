package io.github.wristtunes.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.FilledTonalButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.ListHeaderDefaults
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.SurfaceTransformation
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.lazy.rememberTransformationSpec
import io.github.wristtunes.data.model.MediaStation
import io.github.wristtunes.ui.state.UiLoadState
import io.github.wristtunes.ui.theme.WristTunesPalette

@Composable
fun RadiosScreen(
    state: UiLoadState<List<MediaStation>>,
    artworkUrlProvider: (String?) -> String?,
    onRetry: () -> Unit,
    onStationClick: (MediaStation) -> Unit,
    onStartLibraryShuffle: () -> Unit
) {
    val listState = rememberTransformingLazyColumnState()
    val transformationSpec = rememberTransformationSpec()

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
                    Text("Radios & Mixes", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }

            item(key = "library_radio") {
                Button(
                    onClick = onStartLibraryShuffle,
                    label = {
                        Text(
                            text = "Library Radio",
                            style = ListRowMetrics.TitleStyle,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    secondaryLabel = {
                        Text(
                            text = "Shuffled library mix",
                            style = ListRowMetrics.SubtitleStyle,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    icon = {
                        Box(modifier = Modifier.size(ListRowMetrics.MenuIconBoxSize), contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = PlayerIcons.Shuffle,
                                contentDescription = null,
                                modifier = Modifier.size(ListRowMetrics.MenuIconSize)
                            )
                        }
                    },
                    transformation = SurfaceTransformation(transformationSpec),
                    modifier = Modifier.m3ItemModifier(this, transformationSpec, ButtonDefaults.minimumVerticalListContentPadding)
                )
            }

            when (state) {
                UiLoadState.Idle, UiLoadState.Loading -> item(key = "loading") {
                    LoadingStateItem("Finding stations…")
                }
                is UiLoadState.Error -> item(key = "error") {
                    ErrorStateItem(
                        message = state.message,
                        actionLabel = "Retry",
                        onAction = onRetry
                    )
                }
                is UiLoadState.Loaded -> {
                    if (state.data.isEmpty()) {
                        item(key = "empty") {
                            EmptyStateItem("No stations found. Try Library Radio.")
                        }
                    } else {
                        items(
                            items = state.data,
                            key = { it.key },
                            contentType = { "station" }
                        ) { station ->
                            val isSonic = station.title.contains("radio", ignoreCase = true) ||
                                station.title.contains("sonic", ignoreCase = true) ||
                                station.title.contains("travel", ignoreCase = true) ||
                                station.title.contains("deep", ignoreCase = true)
                            FilledTonalButton(
                                onClick = { onStationClick(station) },
                                contentPadding = ListRowMetrics.TrackRowContentPadding,
                                label = {
                                    Text(
                                        text = station.title,
                                        style = ListRowMetrics.TitleStyle,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                secondaryLabel = station.subtitle?.let { sub ->
                                    {
                                        Text(
                                            text = sub,
                                            style = ListRowMetrics.SubtitleStyle,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                },
                                icon = {
                                    if (!station.thumbPath.isNullOrBlank()) {
                                        ArtworkThumb(
                                            model = artworkUrlProvider(station.thumbPath),
                                            contentDescription = null,
                                            size = ListRowMetrics.CollectionArtworkSize,
                                            fallbackIcon = if (isSonic) Icons.Rounded.AutoAwesome else Icons.Rounded.Radio
                                        )
                                    } else {
                                        Box(modifier = Modifier.size(ListRowMetrics.MenuIconBoxSize), contentAlignment = Alignment.Center) {
                                            Icon(
                                                imageVector = if (isSonic) Icons.Rounded.AutoAwesome else Icons.Rounded.Radio,
                                                contentDescription = null,
                                                modifier = Modifier.size(ListRowMetrics.MenuIconSize)
                                            )
                                        }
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
