package io.github.wristtunes.ui.screens

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.material.Chip
import androidx.wear.compose.material.ChipDefaults
import androidx.wear.compose.material.Icon
import androidx.wear.compose.material.Text
import com.google.android.horologist.compose.layout.ScalingLazyColumn
import com.google.android.horologist.compose.layout.ScreenScaffold
import com.google.android.horologist.compose.layout.rememberResponsiveColumnState
import com.google.android.horologist.compose.material.ListHeaderDefaults
import com.google.android.horologist.compose.material.ResponsiveListHeader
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
    val columnState = rememberResponsiveColumnState()
    ScreenScaffold(scrollState = columnState) {
        ScalingLazyColumn(columnState = columnState) {
            item {
                ResponsiveListHeader(contentPadding = ListHeaderDefaults.firstItemPadding()) {
                    Text("Radios & Mixes", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }

            item {
                Chip(
                    onClick = onStartLibraryShuffle,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                    label = { Text("Library Radio", maxLines = 2, overflow = TextOverflow.Ellipsis) },
                    secondaryLabel = {
                        Text(
                            text = "Shuffled sonic mix",
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    icon = {
                        Icon(
                            imageVector = Icons.Rounded.Shuffle,
                            contentDescription = null,
                            tint = WristTunesPalette.Primary
                        )
                    },
                    colors = ChipDefaults.primaryChipColors()
                )
            }

            when (state) {
                UiLoadState.Idle, UiLoadState.Loading -> item { LoadingStateItem("Finding stations...") }
                is UiLoadState.Error -> item {
                    ErrorStateItem(
                        message = state.message,
                        actionLabel = "Retry",
                        onAction = onRetry
                    )
                }
                is UiLoadState.Loaded -> {
                    if (state.data.isEmpty()) {
                        item {
                            EmptyStateItem(
                                "No custom stations found. Tap Library Radio above for an instant shuffled mix."
                            )
                        }
                    } else {
                        items(state.data, key = { it.key }) { station ->
                            val isSonic = station.title.contains("radio", ignoreCase = true) ||
                                station.title.contains("sonic", ignoreCase = true) ||
                                station.title.contains("travel", ignoreCase = true) ||
                                station.title.contains("deep", ignoreCase = true)
                            Chip(
                                onClick = { onStationClick(station) },
                                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                                label = {
                                    Text(
                                        text = station.title,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                secondaryLabel = station.subtitle?.let { sub ->
                                    {
                                        Text(
                                            text = sub,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                },
                                icon = {
                                    if (!station.thumbPath.isNullOrBlank()) {
                                        ArtworkThumb(
                                            model = artworkUrlProvider(station.thumbPath),
                                            contentDescription = station.title,
                                            size = 36.dp,
                                            fallbackIcon = if (isSonic) Icons.Rounded.AutoAwesome else Icons.Rounded.Radio
                                        )
                                    } else {
                                        Icon(
                                            imageVector = if (isSonic) Icons.Rounded.AutoAwesome else Icons.Rounded.Radio,
                                            contentDescription = null,
                                            tint = WristTunesPalette.Primary
                                        )
                                    }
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
