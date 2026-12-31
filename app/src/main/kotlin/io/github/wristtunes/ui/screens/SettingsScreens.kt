package io.github.wristtunes.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.automirrored.rounded.StarHalf
import androidx.compose.material.icons.rounded.Analytics
import androidx.compose.material.icons.rounded.BatterySaver
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.CellTower
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Update
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.CircularProgressIndicator
import androidx.wear.compose.material3.FilledTonalButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.ListHeaderDefaults
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ProgressIndicatorDefaults
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.SurfaceTransformation
import androidx.wear.compose.material3.SwitchButton
import androidx.wear.compose.material3.SwitchButtonDefaults
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.lazy.rememberTransformationSpec
import io.github.wristtunes.BuildConfig
import io.github.wristtunes.data.api.EndpointHealth
import io.github.wristtunes.data.model.AppSettings
import io.github.wristtunes.data.network.NetworkTransport
import io.github.wristtunes.data.update.AvailableUpdate
import io.github.wristtunes.data.update.UpdateState
import io.github.wristtunes.playback.SleepTimerState
import io.github.wristtunes.ui.state.OfflineStorageUiState
import io.github.wristtunes.ui.theme.WristTunesPalette
import io.github.wristtunes.ui.util.FormatUtils

/**
 * Compact 1-to-2-flick Settings hub organized into logical Wear OS sub-screens.
 * On the `play` flavor (`isSelfUpdateEnabled == false`), zero update UI is rendered.
 */
@Composable
fun SettingsScreen(
    settings: AppSettings,
    storage: OfflineStorageUiState,
    activeTransport: NetworkTransport,
    endpointHealth: EndpointHealth,
    isRetestingDirect: Boolean,
    updateState: UpdateState,
    availableUpdate: AvailableUpdate?,
    isSelfUpdateEnabled: Boolean = true,
    onRetestDirectConnections: () -> Unit,
    onOpenPlayback: () -> Unit,
    onOpenAppearance: () -> Unit,
    onOpenStorage: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    onOpenUpdates: () -> Unit,
    onOpenServer: () -> Unit,
    onOpenAbout: () -> Unit
) {
    val listState = rememberTransformingLazyColumnState()
    val transformationSpec = rememberTransformationSpec()
    val view = LocalView.current
    val isAmbient = rememberIsAmbient()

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
                    Text("Settings", maxLines = 1)
                }
            }

            if (endpointHealth.isRelay) {
                item(key = "relay_alert") {
                    RelayAlertCard(modifier = Modifier.m3ContentModifier(this, transformationSpec, 4.dp))
                }
                item(key = "relay_retest") {
                    FilledTonalButton(
                        onClick = {
                            performWatchHaptic(view, isAmbient)
                            onRetestDirectConnections()
                        },
                        enabled = !isRetestingDirect,
                        label = {
                            Text(
                                text = SettingsSummaryFormatter.relayRetestLabel(isRetestingDirect),
                                style = ListRowMetrics.TitleStyle,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        icon = {
                            Box(
                                modifier = Modifier.size(ListRowMetrics.MenuIconBoxSize),
                                contentAlignment = Alignment.Center
                            ) {
                                if (isRetestingDirect) {
                                    CircularProgressIndicator(
                                        colors = ProgressIndicatorDefaults.colors(
                                            indicatorColor = WristTunesPalette.Primary,
                                            trackColor = WristTunesPalette.SurfaceElevated
                                        ),
                                        strokeWidth = 2.dp,
                                        modifier = Modifier.size(18.dp)
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Rounded.Warning,
                                        contentDescription = null,
                                        tint = WristTunesPalette.Primary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        },
                        transformation = SurfaceTransformation(transformationSpec),
                        modifier = Modifier.m3ItemModifier(this, transformationSpec, ButtonDefaults.minimumVerticalListContentPadding)
                    )
                }
            }

            item(key = "hub_playback") {
                FilledTonalButton(
                    onClick = onOpenPlayback,
                    label = {
                        Text(
                            text = "Playback",
                            style = ListRowMetrics.TitleStyle,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    secondaryLabel = {
                        Text(
                            text = SettingsSummaryFormatter.playbackSummary(settings),
                            style = ListRowMetrics.SubtitleStyle,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    icon = {
                        Box(modifier = Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.GraphicEq,
                                contentDescription = null,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    },
                    transformation = SurfaceTransformation(transformationSpec),
                    modifier = Modifier.m3ItemModifier(this, transformationSpec, ButtonDefaults.minimumVerticalListContentPadding)
                )
            }

            item(key = "hub_appearance") {
                FilledTonalButton(
                    onClick = onOpenAppearance,
                    label = {
                        Text(
                            text = "Appearance",
                            style = ListRowMetrics.TitleStyle,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    secondaryLabel = {
                        Text(
                            text = SettingsSummaryFormatter.appearanceSummary(settings),
                            style = ListRowMetrics.SubtitleStyle,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    icon = {
                        Box(
                            modifier = Modifier.size(24.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(18.dp)
                                    .clip(CircleShape)
                                    .background(Color(settings.accentColor.primaryArgb))
                                    .border(1.dp, Color.White.copy(alpha = 0.35f), CircleShape)
                            )
                        }
                    },
                    transformation = SurfaceTransformation(transformationSpec),
                    modifier = Modifier.m3ItemModifier(this, transformationSpec, ButtonDefaults.minimumVerticalListContentPadding)
                )
            }

            item(key = "hub_storage") {
                FilledTonalButton(
                    onClick = onOpenStorage,
                    label = {
                        Text(
                            text = "Storage",
                            style = ListRowMetrics.TitleStyle,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    secondaryLabel = {
                        Text(
                            text = SettingsSummaryFormatter.storageSummary(storage),
                            style = ListRowMetrics.SubtitleStyle,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    icon = {
                        Box(modifier = Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Storage,
                                contentDescription = null,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    },
                    transformation = SurfaceTransformation(transformationSpec),
                    modifier = Modifier.m3ItemModifier(this, transformationSpec, ButtonDefaults.minimumVerticalListContentPadding)
                )
            }

            item(key = "hub_diagnostics") {
                FilledTonalButton(
                    onClick = onOpenDiagnostics,
                    label = {
                        Text(
                            text = "Diagnostics",
                            style = ListRowMetrics.TitleStyle,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    secondaryLabel = {
                        Text(
                            text = SettingsSummaryFormatter.diagnosticsSummary(activeTransport, endpointHealth),
                            style = ListRowMetrics.SubtitleStyle,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    icon = {
                        Box(modifier = Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Analytics,
                                contentDescription = null,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    },
                    transformation = SurfaceTransformation(transformationSpec),
                    modifier = Modifier.m3ItemModifier(this, transformationSpec, ButtonDefaults.minimumVerticalListContentPadding)
                )
            }

            if (isSelfUpdateEnabled) {
                item(key = "hub_updates") {
                    val copy = UpdatePillFormatter.format(
                        updateState = updateState,
                        availableUpdate = availableUpdate,
                        installedVersion = BuildConfig.VERSION_NAME,
                        forHub = true
                    )
                    UpdateStatusButton(
                        copy = copy,
                        enabled = true,
                        onClick = onOpenUpdates,
                        transformation = SurfaceTransformation(transformationSpec),
                        modifier = Modifier.m3ItemModifier(this, transformationSpec, ButtonDefaults.minimumVerticalListContentPadding)
                    )
                }
            }

            item(key = "hub_server") {
                FilledTonalButton(
                    onClick = onOpenServer,
                    label = {
                        Text(
                            text = "Server",
                            style = ListRowMetrics.TitleStyle,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    secondaryLabel = {
                        Text(
                            text = SettingsSummaryFormatter.serverSummary(settings),
                            style = ListRowMetrics.SubtitleStyle,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    icon = {
                        Box(modifier = Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Dns,
                                contentDescription = null,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    },
                    transformation = SurfaceTransformation(transformationSpec),
                    modifier = Modifier.m3ItemModifier(this, transformationSpec, ButtonDefaults.minimumVerticalListContentPadding)
                )
            }

            item(key = "version_footer") {
                Box(
                    modifier = Modifier.m3ContentModifier(this, transformationSpec, 2.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "v${BuildConfig.VERSION_NAME}",
                        style = MaterialTheme.typography.bodyExtraSmall,
                        color = WristTunesPalette.OnSurfaceMuted,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .clickable(role = Role.Button, onClick = onOpenAbout)
                            .padding(horizontal = 12.dp, vertical = 4.dp)
                    )
                }
            }
        }
    }
}

@Composable
fun PlaybackSettingsScreen(
    settings: AppSettings,
    sleepTimerState: SleepTimerState,
    onOpenStreamQuality: () -> Unit,
    onOpenDownloadQuality: () -> Unit,
    onToggleLoudnessLeveling: () -> Unit,
    onToggleAudioOffload: () -> Unit,
    onToggleRequireBluetooth: () -> Unit,
    onOpenSleepTimer: () -> Unit
) {
    val listState = rememberTransformingLazyColumnState()
    val transformationSpec = rememberTransformationSpec()
    val view = LocalView.current
    val isAmbient = rememberIsAmbient()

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
                    Text("Playback", maxLines = 1)
                }
            }

            item(key = "stream_quality") {
                FilledTonalButton(
                    onClick = onOpenStreamQuality,
                    label = {
                        Text(
                            text = "Stream Quality",
                            style = ListRowMetrics.TitleStyle,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    secondaryLabel = {
                        Text(
                            text = settings.streamQuality.label,
                            style = ListRowMetrics.SubtitleStyle,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    icon = {
                        Box(modifier = Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.CellTower,
                                contentDescription = null,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    },
                    transformation = SurfaceTransformation(transformationSpec),
                    modifier = Modifier.m3ItemModifier(this, transformationSpec, ButtonDefaults.minimumVerticalListContentPadding)
                )
            }

            item(key = "download_quality") {
                FilledTonalButton(
                    onClick = onOpenDownloadQuality,
                    label = {
                        Text(
                            text = "Download Quality",
                            style = ListRowMetrics.TitleStyle,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    secondaryLabel = {
                        Text(
                            text = settings.downloadQuality.label,
                            style = ListRowMetrics.SubtitleStyle,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    icon = {
                        Box(modifier = Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Download,
                                contentDescription = null,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    },
                    transformation = SurfaceTransformation(transformationSpec),
                    modifier = Modifier.m3ItemModifier(this, transformationSpec, ButtonDefaults.minimumVerticalListContentPadding)
                )
            }

            item(key = "loudness") {
                SwitchButton(
                    checked = settings.loudnessLevelingEnabled,
                    onCheckedChange = {
                        performWatchHaptic(view, isAmbient)
                        onToggleLoudnessLeveling()
                    },
                    label = {
                        Text(
                            text = "Even Volume",
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    secondaryLabel = {
                        Text(
                            text = if (settings.loudnessLevelingEnabled) "Match track volume" else "Keep original level",
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    icon = {
                        Box(modifier = Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.GraphicEq,
                                contentDescription = null,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    },
                    transformation = SurfaceTransformation(transformationSpec),
                    modifier = Modifier.m3ItemModifier(this, transformationSpec, SwitchButtonDefaults.ContentPadding.calculateTopPadding())
                )
            }

            item(key = "audio_offload") {
                SwitchButton(
                    checked = settings.audioOffloadEnabled,
                    onCheckedChange = {
                        performWatchHaptic(view, isAmbient)
                        onToggleAudioOffload()
                    },
                    label = {
                        Text(
                            text = "Low Power",
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    secondaryLabel = {
                        Text(
                            text = if (settings.audioOffloadEnabled) "Save via audio chip" else "Standard audio",
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    icon = {
                        Box(modifier = Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.BatterySaver,
                                contentDescription = null,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    },
                    transformation = SurfaceTransformation(transformationSpec),
                    modifier = Modifier.m3ItemModifier(this, transformationSpec, SwitchButtonDefaults.ContentPadding.calculateTopPadding())
                )
            }

            item(key = "bluetooth_only") {
                SwitchButton(
                    checked = settings.requireBluetoothForPlayback,
                    onCheckedChange = {
                        performWatchHaptic(view, isAmbient)
                        onToggleRequireBluetooth()
                    },
                    label = {
                        Text(
                            text = "Bluetooth Only",
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    secondaryLabel = {
                        Text(
                            text = if (settings.requireBluetoothForPlayback) "Ask before speaker" else "Allow speaker",
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    icon = {
                        Box(modifier = Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Bluetooth,
                                contentDescription = null,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    },
                    transformation = SurfaceTransformation(transformationSpec),
                    modifier = Modifier.m3ItemModifier(this, transformationSpec, SwitchButtonDefaults.ContentPadding.calculateTopPadding())
                )
            }

            item(key = "sleep_timer") {
                FilledTonalButton(
                    onClick = onOpenSleepTimer,
                    label = {
                        Text(
                            text = "Sleep Timer",
                            style = ListRowMetrics.TitleStyle,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    secondaryLabel = {
                        Text(
                            text = sleepTimerState.formattedBadge(),
                            style = ListRowMetrics.SubtitleStyle,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    icon = {
                        Box(modifier = Modifier.size(ListRowMetrics.MenuIconBoxSize), contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Bedtime,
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

@Composable
fun AppearanceSettingsScreen(
    settings: AppSettings,
    onOpenAccentColor: () -> Unit,
    onOpenPlayerBackground: () -> Unit,
    onOpenProgressRing: () -> Unit,
    onOpenRatingControl: () -> Unit
) {
    val listState = rememberTransformingLazyColumnState()
    val transformationSpec = rememberTransformationSpec()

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
                    Text("Appearance", maxLines = 1)
                }
            }

            item(key = "accent_color") {
                FilledTonalButton(
                    onClick = onOpenAccentColor,
                    label = {
                        Text(
                            text = "Accent Color",
                            style = ListRowMetrics.TitleStyle,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    secondaryLabel = {
                        Text(
                            text = settings.accentColor.label,
                            style = ListRowMetrics.SubtitleStyle,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    icon = {
                        Box(
                            modifier = Modifier.size(24.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(18.dp)
                                    .clip(CircleShape)
                                    .background(Color(settings.accentColor.primaryArgb))
                                    .border(1.dp, Color.White.copy(alpha = 0.35f), CircleShape)
                            )
                        }
                    },
                    transformation = SurfaceTransformation(transformationSpec),
                    modifier = Modifier.m3ItemModifier(this, transformationSpec, ButtonDefaults.minimumVerticalListContentPadding)
                )
            }

            item(key = "player_background") {
                FilledTonalButton(
                    onClick = onOpenPlayerBackground,
                    label = {
                        Text(
                            text = "Player Background",
                            style = ListRowMetrics.TitleStyle,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    secondaryLabel = {
                        Text(
                            text = settings.playerBackgroundMode.label,
                            style = ListRowMetrics.SubtitleStyle,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    icon = {
                        Box(modifier = Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Wallpaper,
                                contentDescription = null,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    },
                    transformation = SurfaceTransformation(transformationSpec),
                    modifier = Modifier.m3ItemModifier(this, transformationSpec, ButtonDefaults.minimumVerticalListContentPadding)
                )
            }

            item(key = "progress_ring") {
                FilledTonalButton(
                    onClick = onOpenProgressRing,
                    label = {
                        Text(
                            text = "Progress Ring",
                            style = ListRowMetrics.TitleStyle,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    secondaryLabel = {
                        Text(
                            text = settings.progressRingStyle.label,
                            style = ListRowMetrics.SubtitleStyle,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    icon = {
                        Box(
                            modifier = Modifier.size(24.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            ProgressRingSwatch(
                                style = settings.progressRingStyle,
                                accent = WristTunesPalette.Primary
                            )
                        }
                    },
                    transformation = SurfaceTransformation(transformationSpec),
                    modifier = Modifier.m3ItemModifier(this, transformationSpec, ButtonDefaults.minimumVerticalListContentPadding)
                )
            }

            item(key = "rating_control") {
                FilledTonalButton(
                    onClick = onOpenRatingControl,
                    label = {
                        Text(
                            text = "Rating Control",
                            style = ListRowMetrics.TitleStyle,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    secondaryLabel = {
                        Text(
                            text = settings.ratingControlMode.label,
                            style = ListRowMetrics.SubtitleStyle,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    icon = {
                        Box(modifier = Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.StarHalf,
                                contentDescription = null,
                                modifier = Modifier.size(22.dp)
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

@Composable
fun StorageSettingsScreen(
    settings: AppSettings,
    storage: OfflineStorageUiState,
    streamCacheBytes: Long,
    onOpenStorageLimit: () -> Unit,
    onOpenManageDownloads: () -> Unit,
    onClearStreamCache: () -> Unit,
    onToggleDownloadOnWifiOnly: () -> Unit,
    onToggleWarnLargeLteDownloads: () -> Unit
) {
    val listState = rememberTransformingLazyColumnState()
    val transformationSpec = rememberTransformationSpec()
    val view = LocalView.current
    val isAmbient = rememberIsAmbient()
    var confirmClearCache by remember { mutableStateOf(false) }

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
                    Text("Storage & Offline", maxLines = 2, textAlign = TextAlign.Center, overflow = TextOverflow.Ellipsis)
                }
            }

            item(key = "storage_limit") {
                val limitText = if (settings.offlineStorageLimit.limitBytes != null) {
                    "${FormatUtils.formatBytes(storage.usedBytes)} / ${settings.offlineStorageLimit.shortLabel}"
                } else {
                    "${FormatUtils.formatBytes(storage.usedBytes)} · No limit"
                }
                FilledTonalButton(
                    onClick = onOpenStorageLimit,
                    label = {
                        Text(
                            text = "Storage Limit",
                            style = ListRowMetrics.TitleStyle,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    secondaryLabel = {
                        Text(
                            text = limitText,
                            style = ListRowMetrics.SubtitleStyle,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    icon = {
                        Box(modifier = Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Storage,
                                contentDescription = null,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    },
                    transformation = SurfaceTransformation(transformationSpec),
                    modifier = Modifier.m3ItemModifier(this, transformationSpec, ButtonDefaults.minimumVerticalListContentPadding)
                )
            }

            item(key = "manage_downloads") {
                FilledTonalButton(
                    onClick = onOpenManageDownloads,
                    label = {
                        Text(
                            text = "Downloads",
                            style = ListRowMetrics.TitleStyle,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    secondaryLabel = {
                        Text(
                            text = "${FormatUtils.formatCount(storage.trackCount)} tracks · ${FormatUtils.formatBytes(storage.usedBytes)}",
                            style = ListRowMetrics.SubtitleStyle,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    icon = {
                        Box(modifier = Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.DownloadDone,
                                contentDescription = null,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    },
                    transformation = SurfaceTransformation(transformationSpec),
                    modifier = Modifier.m3ItemModifier(this, transformationSpec, ButtonDefaults.minimumVerticalListContentPadding)
                )
            }

            item(key = "clear_cache") {
                FilledTonalButton(
                    onClick = { confirmClearCache = true },
                    label = {
                        Text(
                            text = "Clear Cache",
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    secondaryLabel = {
                        Text(
                            text = "${FormatUtils.formatBytes(streamCacheBytes)} streamed",
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    icon = {
                        Box(modifier = Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.CleaningServices,
                                contentDescription = null,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    },
                    transformation = SurfaceTransformation(transformationSpec),
                    modifier = Modifier.m3ItemModifier(this, transformationSpec, ButtonDefaults.minimumVerticalListContentPadding)
                )
            }

            item(key = "wifi_only") {
                SwitchButton(
                    checked = settings.downloadOnWifiOnly,
                    onCheckedChange = {
                        performWatchHaptic(view, isAmbient)
                        onToggleDownloadOnWifiOnly()
                    },
                    label = {
                        Text(
                            text = "Wi-Fi Only",
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    secondaryLabel = {
                        Text(
                            text = if (settings.downloadOnWifiOnly) "Block LTE downloads" else "Allow LTE downloads",
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    icon = {
                        Box(modifier = Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Wifi,
                                contentDescription = null,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    },
                    transformation = SurfaceTransformation(transformationSpec),
                    modifier = Modifier.m3ItemModifier(this, transformationSpec, SwitchButtonDefaults.ContentPadding.calculateTopPadding())
                )
            }

            item(key = "lte_prompt") {
                SwitchButton(
                    checked = settings.warnLargeLteDownloads,
                    onCheckedChange = {
                        performWatchHaptic(view, isAmbient)
                        onToggleWarnLargeLteDownloads()
                    },
                    label = {
                        Text(
                            text = "LTE Warning",
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    secondaryLabel = {
                        Text(
                            text = if (settings.warnLargeLteDownloads) "Ask before 16+ tracks" else "No download warning",
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    icon = {
                        Box(modifier = Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.CellTower,
                                contentDescription = null,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    },
                    transformation = SurfaceTransformation(transformationSpec),
                    modifier = Modifier.m3ItemModifier(this, transformationSpec, SwitchButtonDefaults.ContentPadding.calculateTopPadding())
                )
            }
        }
    }

    WatchConfirmAlertDialog(
        show = confirmClearCache,
        title = "Clear stream cache?",
        message = "Clears ${FormatUtils.formatBytes(streamCacheBytes)}. Downloads stay saved.",
        onConfirm = {
            confirmClearCache = false
            onClearStreamCache()
        },
        onDismiss = { confirmClearCache = false }
    )
}

@Composable
fun AppUpdatesScreen(
    autoCheckUpdates: Boolean,
    updateState: UpdateState,
    availableUpdate: AvailableUpdate?,
    onCheckForUpdates: () -> Unit,
    onInstallUpdate: (AvailableUpdate) -> Unit,
    onToggleAutoCheckUpdates: () -> Unit
) {
    val listState = rememberTransformingLazyColumnState()
    val transformationSpec = rememberTransformationSpec()
    val view = LocalView.current
    val isAmbient = rememberIsAmbient()
    val copy = UpdatePillFormatter.format(
        updateState = updateState,
        availableUpdate = availableUpdate,
        installedVersion = BuildConfig.VERSION_NAME,
        forHub = false
    )
    val notesPreview = remember(availableUpdate?.releaseNotes) {
        availableUpdate?.releaseNotes
            ?.lineSequence()
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?.take(6)
            ?.joinToString("\n")
            .orEmpty()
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
                    Text("App Updates", maxLines = 1)
                }
            }

            item(key = "update_action") {
                UpdateStatusButton(
                    copy = copy,
                    enabled = !copy.isBusy && updateState !is UpdateState.AwaitingUserConfirmation,
                    onClick = {
                        performWatchHaptic(view, isAmbient)
                        if (availableUpdate != null) {
                            onInstallUpdate(availableUpdate)
                        } else {
                            onCheckForUpdates()
                        }
                    },
                    transformation = SurfaceTransformation(transformationSpec),
                    modifier = Modifier.m3ItemModifier(this, transformationSpec, ButtonDefaults.minimumVerticalListContentPadding)
                )
            }

            if (updateState is UpdateState.RequiresPermission) {
                item(key = "perm_help") {
                    UpdateHelperCard(
                        title = "Allow Self-Updates",
                        body = "Run once via ADB:",
                        command = "adb shell appops set io.github.wristtunes REQUEST_INSTALL_PACKAGES allow",
                        modifier = Modifier.m3ContentModifier(this, transformationSpec, 4.dp)
                    )
                }
            }

            if (updateState is UpdateState.Error) {
                item(key = "error_help") {
                    if (updateState.isSignatureMismatch) {
                        UpdateHelperCard(
                            title = "Key Mismatch",
                            body = "Uninstall once, then install:",
                            command = "adb install -r wrist-tunes-vX.Y.Z.apk",
                            modifier = Modifier.m3ContentModifier(this, transformationSpec, 4.dp)
                        )
                    } else {
                        Text(
                            text = updateState.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = WristTunesPalette.Error,
                            textAlign = TextAlign.Center,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.m3ContentModifier(this, transformationSpec, 2.dp)
                                .padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            item(key = "auto_check") {
                SwitchButton(
                    checked = autoCheckUpdates,
                    onCheckedChange = {
                        performWatchHaptic(view, isAmbient)
                        onToggleAutoCheckUpdates()
                    },
                    label = {
                        Text(
                            text = "Auto-Check",
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    secondaryLabel = {
                        Text(
                            text = if (autoCheckUpdates) "Daily when online" else "Manual checks only",
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    icon = {
                        Box(modifier = Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Update,
                                contentDescription = null,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    },
                    transformation = SurfaceTransformation(transformationSpec),
                    modifier = Modifier.m3ItemModifier(this, transformationSpec, SwitchButtonDefaults.ContentPadding.calculateTopPadding())
                )
            }

            if (availableUpdate != null && notesPreview.isNotBlank()) {
                item(key = "notes") {
                    Column(
                        modifier = Modifier.m3ContentModifier(this, transformationSpec, 4.dp)
                            .background(WristTunesPalette.SurfaceElevated, RoundedCornerShape(16.dp))
                            .border(
                                1.dp,
                                Color.White.copy(alpha = 0.08f),
                                RoundedCornerShape(16.dp)
                            )
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Text(
                            text = "v${availableUpdate.versionName} Notes",
                            style = MaterialTheme.typography.titleSmall,
                            color = WristTunesPalette.Primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = notesPreview,
                            style = MaterialTheme.typography.bodyExtraSmall,
                            color = WristTunesPalette.OnSurfaceMuted,
                            maxLines = 6,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun ServerSettingsScreen(
    settings: AppSettings,
    onOpenServers: () -> Unit,
    onOpenAuth: () -> Unit,
    onOpenManual: () -> Unit,
    onOpenMusicLibrary: () -> Unit,
    onRefreshLibrary: () -> Unit,
    onOpenAbout: () -> Unit,
    onLogout: () -> Unit
) {
    val listState = rememberTransformingLazyColumnState()
    val transformationSpec = rememberTransformationSpec()
    var confirmLogout by remember { mutableStateOf(false) }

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
                    Text("Server & Account", maxLines = 2, textAlign = TextAlign.Center, overflow = TextOverflow.Ellipsis)
                }
            }

            item(key = "media_server") {
                FilledTonalButton(
                    onClick = if (settings.savedServers.isNotEmpty()) onOpenServers else onOpenAuth,
                    label = {
                        Text(
                            text = "Media Server",
                            style = ListRowMetrics.TitleStyle,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    secondaryLabel = {
                        Text(
                            text = settings.activeServerName.ifBlank { "Not connected" },
                            style = ListRowMetrics.SubtitleStyle,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    icon = {
                        Box(modifier = Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Dns,
                                contentDescription = null,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    },
                    transformation = SurfaceTransformation(transformationSpec),
                    modifier = Modifier.m3ItemModifier(this, transformationSpec, ButtonDefaults.minimumVerticalListContentPadding)
                )
            }

            item(key = "manual_server") {
                FilledTonalButton(
                    onClick = onOpenManual,
                    label = {
                        Text(
                            text = "Manual Server",
                            style = ListRowMetrics.TitleStyle,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    secondaryLabel = {
                        Text(
                            text = "Enter URL & token",
                            style = ListRowMetrics.SubtitleStyle,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    icon = {
                        Box(modifier = Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Key,
                                contentDescription = null,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    },
                    transformation = SurfaceTransformation(transformationSpec),
                    modifier = Modifier.m3ItemModifier(this, transformationSpec, ButtonDefaults.minimumVerticalListContentPadding)
                )
            }

            if (settings.hasServerCredentials) {
                item(key = "music_library") {
                    FilledTonalButton(
                        onClick = onOpenMusicLibrary,
                        label = {
                            Text(
                                text = "Music Library",
                                style = ListRowMetrics.TitleStyle,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        secondaryLabel = {
                            Text(
                                text = settings.activeSectionTitle.ifBlank { "Choose library" },
                                style = ListRowMetrics.SubtitleStyle,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        icon = {
                            Box(modifier = Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.LibraryMusic,
                                    contentDescription = null,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        },
                        transformation = SurfaceTransformation(transformationSpec),
                        modifier = Modifier.m3ItemModifier(this, transformationSpec, ButtonDefaults.minimumVerticalListContentPadding)
                    )
                }

                item(key = "refresh_library") {
                    FilledTonalButton(
                        onClick = onRefreshLibrary,
                        label = {
                            Text(
                                text = "Refresh Library",
                                style = ListRowMetrics.TitleStyle,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        secondaryLabel = {
                            Text(
                                text = "Refresh library list",
                                style = ListRowMetrics.SubtitleStyle,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        icon = {
                            Box(modifier = Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.Refresh,
                                    contentDescription = null,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        },
                        transformation = SurfaceTransformation(transformationSpec),
                        modifier = Modifier.m3ItemModifier(this, transformationSpec, ButtonDefaults.minimumVerticalListContentPadding)
                    )
                }
            }

            item(key = "about") {
                FilledTonalButton(
                    onClick = onOpenAbout,
                    label = {
                        Text(
                            text = "About",
                            style = ListRowMetrics.TitleStyle,
                            maxLines = 1
                        )
                    },
                    secondaryLabel = {
                        Text(
                            text = "v${BuildConfig.VERSION_NAME} · MIT",
                            style = ListRowMetrics.SubtitleStyle,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    icon = {
                        Box(modifier = Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Info,
                                contentDescription = null,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    },
                    transformation = SurfaceTransformation(transformationSpec),
                    modifier = Modifier.m3ItemModifier(this, transformationSpec, ButtonDefaults.minimumVerticalListContentPadding)
                )
            }

            if (settings.hasServerCredentials) {
                item(key = "log_out") {
                    FilledTonalButton(
                        onClick = { confirmLogout = true },
                        label = {
                        Text(
                            text = "Log Out",
                            style = ListRowMetrics.TitleStyle,
                            maxLines = 1,
                            color = WristTunesPalette.Error
                        )
                    },
                        icon = {
                            Box(modifier = Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.Logout,
                                    contentDescription = null,
                                    tint = WristTunesPalette.Error,
                                    modifier = Modifier.size(22.dp)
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

    WatchConfirmAlertDialog(
        show = confirmLogout,
        title = "Log out?",
        message = "Clears server login. Downloads stay saved.",
        destructive = true,
        onConfirm = {
            confirmLogout = false
            onLogout()
        },
        onDismiss = { confirmLogout = false }
    )
}

@Composable
private fun UpdateStatusButton(
    copy: UpdatePillCopy,
    enabled: Boolean,
    onClick: () -> Unit,
    transformation: SurfaceTransformation,
    modifier: Modifier = Modifier
) {
    val labelContent: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = {
        Text(
            text = copy.title,
            style = ListRowMetrics.TitleStyle,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
    val secondaryContent: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = {
        Text(
            text = copy.subtitle,
            style = ListRowMetrics.SubtitleStyle,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
    val iconContent: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit = {
        Box(
            modifier = Modifier.size(24.dp),
            contentAlignment = Alignment.Center
        ) {
            when {
                copy.showDeterminateProgress -> CircularProgressIndicator(
                    progress = { copy.progress.coerceIn(0f, 1f) },
                    colors = ProgressIndicatorDefaults.colors(
                        indicatorColor = WristTunesPalette.Primary,
                        trackColor = WristTunesPalette.SurfaceElevated
                    ),
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(20.dp)
                )

                copy.isBusy -> CircularProgressIndicator(
                    colors = ProgressIndicatorDefaults.colors(
                        indicatorColor = WristTunesPalette.Primary,
                        trackColor = WristTunesPalette.SurfaceElevated
                    ),
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(20.dp)
                )

                else -> Icon(
                    imageVector = if (copy.isError) Icons.Rounded.Warning else Icons.Rounded.SystemUpdate,
                    contentDescription = null,
                    tint = when {
                        copy.isPrimary -> WristTunesPalette.OnPrimary
                        copy.isError -> WristTunesPalette.Error
                        else -> WristTunesPalette.Primary
                    },
                    modifier = Modifier.size(22.dp)
                )
            }
        }
    }

    if (copy.isPrimary) {
        Button(
            onClick = onClick,
            enabled = enabled,
            label = labelContent,
            secondaryLabel = secondaryContent,
            icon = iconContent,
            transformation = transformation,
            modifier = modifier
        )
    } else {
        FilledTonalButton(
            onClick = onClick,
            enabled = enabled,
            label = labelContent,
            secondaryLabel = secondaryContent,
            icon = iconContent,
            transformation = transformation,
            modifier = modifier
        )
    }
}

@Composable
private fun RelayAlertCard(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .background(WristTunesPalette.SurfaceElevated, RoundedCornerShape(16.dp))
            .border(
                1.dp,
                WristTunesPalette.Primary.copy(alpha = 0.55f),
                RoundedCornerShape(16.dp)
            )
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = "Relay Active",
            style = MaterialTheme.typography.titleSmall,
            color = WristTunesPalette.Primary,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(modifier = Modifier.height(1.dp))
        Text(
            text = "2 Mbps limit · Check forwarding",
            style = MaterialTheme.typography.bodyExtraSmall,
            color = WristTunesPalette.OnSurfaceMuted,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun UpdateHelperCard(
    title: String,
    body: String,
    command: String,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .background(WristTunesPalette.SurfaceElevated, RoundedCornerShape(16.dp))
            .border(
                1.dp,
                WristTunesPalette.Primary.copy(alpha = 0.5f),
                RoundedCornerShape(16.dp)
            )
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            color = WristTunesPalette.Primary,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = body,
            style = MaterialTheme.typography.bodyExtraSmall,
            color = WristTunesPalette.OnSurfaceMuted,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = command,
            fontFamily = FontFamily.Monospace,
            fontSize = 10.sp,
            lineHeight = 13.sp,
            color = WristTunesPalette.OnSurface,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
    }
}
