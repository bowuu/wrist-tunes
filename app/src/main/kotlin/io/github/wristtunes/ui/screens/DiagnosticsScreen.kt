package io.github.wristtunes.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberOverscrollEffect
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.NetworkCheck
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.itemsIndexed
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.CircularProgressIndicator
import androidx.wear.compose.material3.EdgeButton
import androidx.wear.compose.material3.EdgeButtonSize
import androidx.wear.compose.material3.FilledTonalButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.ListHeaderDefaults
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ProgressIndicatorDefaults
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.SurfaceTransformation
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.lazy.rememberTransformationSpec
import io.github.wristtunes.BuildConfig
import io.github.wristtunes.data.api.EndpointHealth
import io.github.wristtunes.data.api.EndpointType
import io.github.wristtunes.data.network.DataUsageSnapshot
import io.github.wristtunes.data.network.NetworkTransport
import io.github.wristtunes.playback.AudioOffloadRuntimeState
import io.github.wristtunes.playback.DiagnosticEvent
import io.github.wristtunes.playback.DiagnosticTag
import io.github.wristtunes.playback.PlaybackErrorDiagnostics
import io.github.wristtunes.ui.theme.WristTunesPalette
import io.github.wristtunes.ui.util.FormatUtils
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun DiagnosticsScreen(
    activeTransport: NetworkTransport,
    endpointHealth: EndpointHealth,
    audioOffloadRuntimeState: AudioOffloadRuntimeState,
    isRetestingDirect: Boolean,
    retestResultMessage: String?,
    dataUsage: DataUsageSnapshot,
    pendingScrobbleCount: Int,
    pendingRatingCount: Int,
    streamCacheBytes: Long,
    recentEvents: List<DiagnosticEvent>,
    onRetestDirectConnections: () -> Unit,
    onResetDataUsage: () -> Unit
) {
    val listState = rememberTransformingLazyColumnState()
    val transformationSpec = rememberTransformationSpec()
    val overscrollEffect = rememberOverscrollEffect()
    val view = LocalView.current
    val isAmbient = rememberIsAmbient()
    var confirmReset by remember { mutableStateOf(false) }

    val timeFormatter = remember { SimpleDateFormat("HH:mm:ss", Locale.US) }
    val dateFormatter = remember { SimpleDateFormat("MMM d, yyyy", Locale.getDefault()) }

    val serverSummary = when {
        endpointHealth.type == EndpointType.OFFLINE || endpointHealth.activeUrl.isBlank() -> "Offline"
        endpointHealth.isRelay -> "Relay · ${PlaybackErrorDiagnostics.safeHostForLog(endpointHealth.activeUrl)}"
        else -> "Direct · ${PlaybackErrorDiagnostics.safeHostForLog(endpointHealth.activeUrl)}"
    }
    val pendingTotal = pendingScrobbleCount + pendingRatingCount
    val sinceLabel = if (dataUsage.sinceEpochMs > 0L) {
        "Since ${dateFormatter.format(Date(dataUsage.sinceEpochMs))}"
    } else {
        "Since today"
    }

    ScreenScaffold(
        scrollState = listState,
        overscrollEffect = overscrollEffect,
        edgeButton = {
            EdgeButton(
                onClick = {
                    performWatchHaptic(view, isAmbient)
                    onRetestDirectConnections()
                },
                enabled = !isRetestingDirect,
                buttonSize = EdgeButtonSize.Medium
            ) {
                Box(modifier = Modifier.size(16.dp), contentAlignment = Alignment.Center) {
                    if (isRetestingDirect) {
                        CircularProgressIndicator(
                            colors = ProgressIndicatorDefaults.colors(
                                indicatorColor = WristTunesPalette.OnPrimary,
                                trackColor = WristTunesPalette.OnPrimary.copy(alpha = 0.25f)
                            ),
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(15.dp)
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.NetworkCheck,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = SettingsSummaryFormatter.retestDirectLabel(isRetestingDirect),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    ) { contentPadding ->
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
                    Text("Diagnostics & Data", maxLines = 2, textAlign = TextAlign.Center)
                }
            }

            item(key = "card_conn") {
                DiagnosticsSummaryCard(modifier = Modifier.m3ContentModifier(this, transformationSpec, 4.dp)) {
                    DiagnosticsRow(
                        label = "Transport",
                        value = activeTransport.label,
                        valueColor = if (activeTransport == NetworkTransport.OFFLINE) {
                            WristTunesPalette.Error
                        } else {
                            WristTunesPalette.OnSurface
                        }
                    )
                    DiagnosticsRow(
                        label = "Server",
                        value = serverSummary,
                        valueColor = if (endpointHealth.isRelay) {
                            WristTunesPalette.Primary
                        } else {
                            WristTunesPalette.OnSurface
                        }
                    )
                    DiagnosticsRow(
                        label = "Audio Offload",
                        value = audioOffloadRuntimeState.label,
                        valueColor = when (audioOffloadRuntimeState) {
                            AudioOffloadRuntimeState.ACTIVE_DSP,
                            AudioOffloadRuntimeState.SLEEPING_OFFLOAD -> WristTunesPalette.Primary
                            else -> WristTunesPalette.OnSurface
                        }
                    )
                    if (!retestResultMessage.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = retestResultMessage,
                            style = MaterialTheme.typography.bodyExtraSmall,
                            color = WristTunesPalette.Primary,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }

            item(key = "hdr_data") {
                ListHeader(
                    transformation = SurfaceTransformation(transformationSpec),
                    modifier = Modifier.m3ItemModifier(this, transformationSpec, ListHeaderDefaults.minimumTopListContentPadding)
                ) {
                    Text("Data Usage", maxLines = 1)
                }
            }

            item(key = "card_data") {
                DiagnosticsSummaryCard(modifier = Modifier.m3ContentModifier(this, transformationSpec, 4.dp)) {
                    DiagnosticsRow("Wi-Fi", FormatUtils.formatBytes(dataUsage.wifiBytes))
                    DiagnosticsRow("LTE", FormatUtils.formatBytes(dataUsage.cellularBytes))
                    DiagnosticsRow("BT / Other", FormatUtils.formatBytes(dataUsage.otherBytes))
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = sinceLabel,
                        style = MaterialTheme.typography.bodyExtraSmall,
                        color = WristTunesPalette.OnSurfaceMuted,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            item(key = "reset_counters") {
                FilledTonalButton(
                    onClick = { confirmReset = true },
                    label = {
                        Text(
                            text = "Reset Counters",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    secondaryLabel = {
                        Text(
                            text = "Total: ${FormatUtils.formatBytes(dataUsage.totalBytes)}",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    icon = {
                        Box(modifier = Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteSweep,
                                contentDescription = null,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    },
                    transformation = SurfaceTransformation(transformationSpec),
                    modifier = Modifier.m3ItemModifier(this, transformationSpec, ButtonDefaults.minimumVerticalListContentPadding)
                )
            }

            item(key = "hdr_cache") {
                ListHeader(
                    transformation = SurfaceTransformation(transformationSpec),
                    modifier = Modifier.m3ItemModifier(this, transformationSpec, ListHeaderDefaults.minimumTopListContentPadding)
                ) {
                    Text("App & Cache", maxLines = 1)
                }
            }

            item(key = "card_cache") {
                DiagnosticsSummaryCard(modifier = Modifier.m3ContentModifier(this, transformationSpec, 4.dp)) {
                    DiagnosticsRow(
                        label = "Sync Queue",
                        value = if (pendingTotal > 0) {
                            "$pendingTotal ($pendingScrobbleCount sc / $pendingRatingCount rt)"
                        } else {
                            "0 pending"
                        }
                    )
                    DiagnosticsRow(
                        label = "Stream Cache",
                        value = "${FormatUtils.formatBytes(streamCacheBytes)} / 64.0 MB"
                    )
                    DiagnosticsRow(
                        label = "App Version",
                        value = "v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})"
                    )
                }
            }

            item(key = "hdr_events") {
                ListHeader(
                    transformation = SurfaceTransformation(transformationSpec),
                    modifier = Modifier.m3ItemModifier(this, transformationSpec, ListHeaderDefaults.minimumTopListContentPadding)
                ) {
                    Text("Recent Events", maxLines = 1)
                }
            }

            if (recentEvents.isEmpty()) {
                item(key = "empty_events") {
                    EmptyStateItem("No events yet")
                }
            } else {
                itemsIndexed(
                    items = recentEvents,
                    key = { index, evt -> "${evt.timestampMs}_${evt.tag.name}_$index" }
                ) { _, event ->
                    DiagnosticEventRow(
                        event = event,
                        timeText = timeFormatter.format(Date(event.timestampMs)),
                        modifier = Modifier.m3ContentModifier(this, transformationSpec, 3.dp)
                    )
                }
            }
        }
    }

    WatchConfirmAlertDialog(
        show = confirmReset,
        title = "Reset counters?",
        message = "Resets Wi-Fi, LTE, and BT totals.",
        onConfirm = {
            confirmReset = false
            onResetDataUsage()
        },
        onDismiss = { confirmReset = false }
    )
}

@Composable
private fun DiagnosticsSummaryCard(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    Column(
        modifier = modifier
            .padding(horizontal = 4.dp)
            .background(WristTunesPalette.SurfaceElevated, RoundedCornerShape(20.dp))
            .border(
                1.dp,
                Color.White.copy(alpha = 0.08f),
                RoundedCornerShape(20.dp)
            )
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        content()
    }
}

@Composable
private fun DiagnosticsRow(
    label: String,
    value: String,
    valueColor: Color = WristTunesPalette.OnSurface
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyExtraSmall,
            color = WristTunesPalette.OnSurfaceMuted,
            maxLines = 1
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.bodyExtraSmall,
            color = valueColor,
            textAlign = TextAlign.End,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false)
        )
    }
}

@Composable
private fun DiagnosticEventRow(
    event: DiagnosticEvent,
    timeText: String,
    modifier: Modifier = Modifier
) {
    val badgeColor = when (event.tag) {
        DiagnosticTag.ERR -> WristTunesPalette.Error
        DiagnosticTag.URL,
        DiagnosticTag.OFFLOAD -> WristTunesPalette.Primary
        DiagnosticTag.NET,
        DiagnosticTag.BUF,
        DiagnosticTag.FOCUS,
        DiagnosticTag.OTA -> WristTunesPalette.OnSurface
    }
    Column(
        modifier = modifier
            .background(WristTunesPalette.Surface, RoundedCornerShape(12.dp))
            .padding(horizontal = 10.dp, vertical = 7.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Text(
                text = timeText,
                fontFamily = FontFamily.Monospace,
                fontSize = 9.sp,
                color = WristTunesPalette.OnSurfaceMuted,
                maxLines = 1
            )
            Box(
                modifier = Modifier
                    .background(badgeColor.copy(alpha = 0.16f), RoundedCornerShape(4.dp))
                    .padding(horizontal = 4.dp, vertical = 1.dp)
            ) {
                Text(
                    text = event.tag.label,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 8.sp,
                    color = badgeColor,
                    maxLines = 1
                )
            }
        }
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = event.message,
            fontSize = 10.sp,
            lineHeight = 13.sp,
            color = WristTunesPalette.OnSurface,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis
        )
    }
}
