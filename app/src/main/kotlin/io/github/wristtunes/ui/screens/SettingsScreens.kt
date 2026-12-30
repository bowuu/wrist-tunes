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
import androidx.wear.compose.material.Button
import androidx.wear.compose.material.ButtonDefaults
import androidx.wear.compose.material.Chip
import androidx.wear.compose.material.ChipDefaults
import androidx.wear.compose.material.CircularProgressIndicator
import androidx.wear.compose.material.Icon
import androidx.wear.compose.material.MaterialTheme
import androidx.wear.compose.material.Switch
import androidx.wear.compose.material.Text
import androidx.wear.compose.material.ToggleChip
import androidx.wear.compose.material.ToggleChipDefaults
import androidx.wear.compose.material.dialog.Alert
import androidx.wear.compose.material.dialog.Dialog
import com.google.android.horologist.compose.layout.ScalingLazyColumn
import com.google.android.horologist.compose.layout.ScreenScaffold
import com.google.android.horologist.compose.layout.rememberResponsiveColumnState
import com.google.android.horologist.compose.material.ListHeaderDefaults
import com.google.android.horologist.compose.material.ResponsiveListHeader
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
    val columnState = rememberResponsiveColumnState()
    val view = LocalView.current
    val isAmbient = rememberIsAmbient()

    ScreenScaffold(scrollState = columnState) {
        ScalingLazyColumn(columnState = columnState) {
            item(key = "hdr") {
                ResponsiveListHeader(contentPadding = ListHeaderDefaults.firstItemPadding()) {
                    Text("Settings", maxLines = 1)
                }
            }

            if (endpointHealth.isRelay) {
                item(key = "relay_alert") {
                    RelayAlertCard()
                }
                item(key = "relay_retest") {
                    Chip(
                        onClick = {
                            performWatchHaptic(view, isAmbient)
                            onRetestDirectConnections()
                        },
                        enabled = !isRetestingDirect,
                        modifier = Modifier.fillMaxWidth(),
                        label = {
                            Text(
                                text = SettingsSummaryFormatter.relayRetestLabel(isRetestingDirect),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        icon = {
                            Box(
                                modifier = Modifier.size(24.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                if (isRetestingDirect) {
                                    CircularProgressIndicator(
                                        indicatorColor = WristTunesPalette.Secondary,
                                        trackColor = WristTunesPalette.SurfaceElevated,
                                        strokeWidth = 2.dp,
                                        modifier = Modifier.size(18.dp)
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Rounded.Warning,
                                        contentDescription = null,
                                        tint = WristTunesPalette.Secondary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        },
                        colors = ChipDefaults.secondaryChipColors()
                    )
                }
            }

            item(key = "hub_playback") {
                Chip(
                    onClick = onOpenPlayback,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Playback", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    secondaryLabel = {
                        Text(
                            text = SettingsSummaryFormatter.playbackSummary(settings),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    icon = { Icon(Icons.Rounded.GraphicEq, contentDescription = null) },
                    colors = ChipDefaults.secondaryChipColors()
                )
            }

            item(key = "hub_appearance") {
                Chip(
                    onClick = onOpenAppearance,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Appearance", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    secondaryLabel = {
                        Text(
                            text = SettingsSummaryFormatter.appearanceSummary(settings),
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
                    colors = ChipDefaults.secondaryChipColors()
                )
            }

            item(key = "hub_storage") {
                Chip(
                    onClick = onOpenStorage,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Storage", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    secondaryLabel = {
                        Text(
                            text = SettingsSummaryFormatter.storageSummary(storage),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    icon = { Icon(Icons.Rounded.Storage, contentDescription = null) },
                    colors = ChipDefaults.secondaryChipColors()
                )
            }

            item(key = "hub_diagnostics") {
                Chip(
                    onClick = onOpenDiagnostics,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Diagnostics", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    secondaryLabel = {
                        Text(
                            text = SettingsSummaryFormatter.diagnosticsSummary(activeTransport, endpointHealth),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    icon = { Icon(Icons.Rounded.Analytics, contentDescription = null) },
                    colors = ChipDefaults.secondaryChipColors()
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
                    UpdateStatusChip(
                        copy = copy,
                        enabled = true,
                        onClick = onOpenUpdates
                    )
                }
            }

            item(key = "hub_server") {
                Chip(
                    onClick = onOpenServer,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Server", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    secondaryLabel = {
                        Text(
                            text = SettingsSummaryFormatter.serverSummary(settings),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    icon = { Icon(Icons.Rounded.Dns, contentDescription = null) },
                    colors = ChipDefaults.secondaryChipColors()
                )
            }

            item(key = "version_footer") {
                Text(
                    text = "v${BuildConfig.VERSION_NAME}",
                    style = MaterialTheme.typography.caption3,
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
    val columnState = rememberResponsiveColumnState()
    val view = LocalView.current
    val isAmbient = rememberIsAmbient()

    ScreenScaffold(scrollState = columnState) {
        ScalingLazyColumn(columnState = columnState) {
            item(key = "hdr") {
                ResponsiveListHeader(contentPadding = ListHeaderDefaults.firstItemPadding()) {
                    Text("Playback", maxLines = 1)
                }
            }

            item(key = "stream_quality") {
                Chip(
                    onClick = onOpenStreamQuality,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Stream Quality", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    secondaryLabel = {
                        Text(settings.streamQuality.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    },
                    icon = { Icon(Icons.Rounded.CellTower, contentDescription = null) },
                    colors = ChipDefaults.secondaryChipColors()
                )
            }

            item(key = "download_quality") {
                Chip(
                    onClick = onOpenDownloadQuality,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Download Quality", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    secondaryLabel = {
                        Text(settings.downloadQuality.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    },
                    icon = { Icon(Icons.Rounded.Download, contentDescription = null) },
                    colors = ChipDefaults.secondaryChipColors()
                )
            }

            item(key = "loudness") {
                ToggleChip(
                    checked = settings.loudnessLevelingEnabled,
                    onCheckedChange = {
                        performWatchHaptic(view, isAmbient)
                        onToggleLoudnessLeveling()
                    },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Loudness", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    secondaryLabel = {
                        Text(
                            text = if (settings.loudnessLevelingEnabled) "Match volume" else "Original level",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    appIcon = { Icon(Icons.Rounded.GraphicEq, contentDescription = null) },
                    toggleControl = { Switch(checked = settings.loudnessLevelingEnabled) },
                    colors = ToggleChipDefaults.toggleChipColors()
                )
            }

            item(key = "audio_offload") {
                ToggleChip(
                    checked = settings.audioOffloadEnabled,
                    onCheckedChange = {
                        performWatchHaptic(view, isAmbient)
                        onToggleAudioOffload()
                    },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Audio Offload", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    secondaryLabel = {
                        Text(
                            text = "DSP battery saver",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    appIcon = { Icon(Icons.Rounded.BatterySaver, contentDescription = null) },
                    toggleControl = { Switch(checked = settings.audioOffloadEnabled) },
                    colors = ToggleChipDefaults.toggleChipColors()
                )
            }

            item(key = "bluetooth_only") {
                ToggleChip(
                    checked = settings.requireBluetoothForPlayback,
                    onCheckedChange = {
                        performWatchHaptic(view, isAmbient)
                        onToggleRequireBluetooth()
                    },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Bluetooth Only", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    secondaryLabel = {
                        Text(
                            text = if (settings.requireBluetoothForPlayback) "Block speaker" else "Allow speaker",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    appIcon = { Icon(Icons.Rounded.Bluetooth, contentDescription = null) },
                    toggleControl = { Switch(checked = settings.requireBluetoothForPlayback) },
                    colors = ToggleChipDefaults.toggleChipColors()
                )
            }

            item(key = "sleep_timer") {
                Chip(
                    onClick = onOpenSleepTimer,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Sleep Timer", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    secondaryLabel = {
                        Text(sleepTimerState.formattedBadge(), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    },
                    icon = {
                        Icon(
                            imageVector = Icons.Rounded.Bedtime,
                            contentDescription = null,
                            tint = if (sleepTimerState.isActive) {
                                WristTunesPalette.Primary
                            } else {
                                WristTunesPalette.OnSurface
                            }
                        )
                    },
                    colors = ChipDefaults.secondaryChipColors()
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
    val columnState = rememberResponsiveColumnState()
    ScreenScaffold(scrollState = columnState) {
        ScalingLazyColumn(columnState = columnState) {
            item(key = "hdr") {
                ResponsiveListHeader(contentPadding = ListHeaderDefaults.firstItemPadding()) {
                    Text("Appearance", maxLines = 1)
                }
            }

            item(key = "accent_color") {
                Chip(
                    onClick = onOpenAccentColor,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Accent Color", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    secondaryLabel = {
                        Text(settings.accentColor.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
                    colors = ChipDefaults.secondaryChipColors()
                )
            }

            item(key = "player_background") {
                Chip(
                    onClick = onOpenPlayerBackground,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Player Background", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    secondaryLabel = {
                        Text(settings.playerBackgroundMode.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    },
                    icon = { Icon(Icons.Rounded.Wallpaper, contentDescription = null) },
                    colors = ChipDefaults.secondaryChipColors()
                )
            }

            item(key = "progress_ring") {
                Chip(
                    onClick = onOpenProgressRing,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Progress Ring", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    secondaryLabel = {
                        Text(settings.progressRingStyle.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
                    colors = ChipDefaults.secondaryChipColors()
                )
            }

            item(key = "rating_control") {
                Chip(
                    onClick = onOpenRatingControl,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Rating Control", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    secondaryLabel = {
                        Text(settings.ratingControlMode.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    },
                    icon = {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.StarHalf,
                            contentDescription = null
                        )
                    },
                    colors = ChipDefaults.secondaryChipColors()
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
    val columnState = rememberResponsiveColumnState()
    val view = LocalView.current
    val isAmbient = rememberIsAmbient()
    var confirmClearCache by remember { mutableStateOf(false) }

    ScreenScaffold(scrollState = columnState) {
        ScalingLazyColumn(columnState = columnState) {
            item(key = "hdr") {
                ResponsiveListHeader(contentPadding = ListHeaderDefaults.firstItemPadding()) {
                    Text("Storage & Offline", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }

            item(key = "storage_limit") {
                val limitText = if (settings.offlineStorageLimit.limitBytes != null) {
                    "${FormatUtils.formatBytes(storage.usedBytes)} / ${settings.offlineStorageLimit.shortLabel}"
                } else {
                    "${FormatUtils.formatBytes(storage.usedBytes)} · No limit"
                }
                Chip(
                    onClick = onOpenStorageLimit,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Storage Limit", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    secondaryLabel = {
                        Text(limitText, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    },
                    icon = { Icon(Icons.Rounded.Storage, contentDescription = null) },
                    colors = ChipDefaults.secondaryChipColors()
                )
            }

            item(key = "manage_downloads") {
                Chip(
                    onClick = onOpenManageDownloads,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Downloads", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    secondaryLabel = {
                        Text(
                            text = "${FormatUtils.formatCount(storage.trackCount)} tracks · ${FormatUtils.formatBytes(storage.usedBytes)}",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    icon = { Icon(Icons.Rounded.DownloadDone, contentDescription = null) },
                    colors = ChipDefaults.secondaryChipColors()
                )
            }

            item(key = "clear_cache") {
                Chip(
                    onClick = { confirmClearCache = true },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Clear Cache", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    secondaryLabel = {
                        Text(
                            text = "${FormatUtils.formatBytes(streamCacheBytes)} / 64.0 MB",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    icon = { Icon(Icons.Rounded.CleaningServices, contentDescription = null) },
                    colors = ChipDefaults.secondaryChipColors()
                )
            }

            item(key = "wifi_only") {
                ToggleChip(
                    checked = settings.downloadOnWifiOnly,
                    onCheckedChange = {
                        performWatchHaptic(view, isAmbient)
                        onToggleDownloadOnWifiOnly()
                    },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Wi-Fi Only", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    secondaryLabel = {
                        Text(
                            text = if (settings.downloadOnWifiOnly) "Protect LTE data" else "Allow LTE",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    appIcon = { Icon(Icons.Rounded.Wifi, contentDescription = null) },
                    toggleControl = { Switch(checked = settings.downloadOnWifiOnly) },
                    colors = ToggleChipDefaults.toggleChipColors()
                )
            }

            item(key = "lte_prompt") {
                ToggleChip(
                    checked = settings.warnLargeLteDownloads,
                    onCheckedChange = {
                        performWatchHaptic(view, isAmbient)
                        onToggleWarnLargeLteDownloads()
                    },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("LTE Prompt", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    secondaryLabel = {
                        Text(
                            text = if (settings.warnLargeLteDownloads) "Ask on 15+ tracks" else "No prompt",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    appIcon = { Icon(Icons.Rounded.CellTower, contentDescription = null) },
                    toggleControl = { Switch(checked = settings.warnLargeLteDownloads) },
                    colors = ToggleChipDefaults.toggleChipColors()
                )
            }
        }
    }

    Dialog(showDialog = confirmClearCache, onDismissRequest = { confirmClearCache = false }) {
        Alert(
            title = { Text("Clear stream cache?", textAlign = TextAlign.Center) },
            negativeButton = {
                Button(
                    onClick = { confirmClearCache = false },
                    colors = ButtonDefaults.secondaryButtonColors()
                ) {
                    Text("No")
                }
            },
            positiveButton = {
                Button(
                    onClick = {
                        confirmClearCache = false
                        onClearStreamCache()
                    },
                    colors = ButtonDefaults.primaryButtonColors()
                ) {
                    Text("Clear")
                }
            }
        ) {
            Text(
                text = "Clears ${FormatUtils.formatBytes(streamCacheBytes)}. Downloads stay saved.",
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.caption2,
                color = WristTunesPalette.OnSurfaceMuted
            )
        }
    }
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
    val columnState = rememberResponsiveColumnState()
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

    ScreenScaffold(scrollState = columnState) {
        ScalingLazyColumn(columnState = columnState) {
            item(key = "hdr") {
                ResponsiveListHeader(contentPadding = ListHeaderDefaults.firstItemPadding()) {
                    Text("App Updates", maxLines = 1)
                }
            }

            item(key = "update_action") {
                UpdateStatusChip(
                    copy = copy,
                    enabled = !copy.isBusy && updateState !is UpdateState.AwaitingUserConfirmation,
                    onClick = {
                        performWatchHaptic(view, isAmbient)
                        if (availableUpdate != null) {
                            onInstallUpdate(availableUpdate)
                        } else {
                            onCheckForUpdates()
                        }
                    }
                )
            }

            if (updateState is UpdateState.RequiresPermission) {
                item(key = "perm_help") {
                    UpdateHelperCard(
                        title = "Allow Self-Updates",
                        body = "Run once via ADB:",
                        command = "adb shell appops set io.github.wristtunes REQUEST_INSTALL_PACKAGES allow"
                    )
                }
            }

            if (updateState is UpdateState.Error) {
                item(key = "error_help") {
                    if (updateState.isSignatureMismatch) {
                        UpdateHelperCard(
                            title = "Key Mismatch",
                            body = "Uninstall once, then install:",
                            command = "adb install -r wrist-tunes-vX.Y.Z.apk"
                        )
                    } else {
                        Text(
                            text = updateState.message,
                            style = MaterialTheme.typography.caption2,
                            color = WristTunesPalette.Error,
                            textAlign = TextAlign.Center,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            item(key = "auto_check") {
                ToggleChip(
                    checked = autoCheckUpdates,
                    onCheckedChange = {
                        performWatchHaptic(view, isAmbient)
                        onToggleAutoCheckUpdates()
                    },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Auto-Check", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    secondaryLabel = {
                        Text(
                            text = if (autoCheckUpdates) "On charger + Wi-Fi" else "Manual only",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    appIcon = { Icon(Icons.Rounded.Update, contentDescription = null) },
                    toggleControl = { Switch(checked = autoCheckUpdates) },
                    colors = ToggleChipDefaults.toggleChipColors()
                )
            }

            if (availableUpdate != null && notesPreview.isNotBlank()) {
                item(key = "notes") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(WristTunesPalette.SurfaceElevated, RoundedCornerShape(12.dp))
                            .border(
                                1.dp,
                                Color.White.copy(alpha = 0.08f),
                                RoundedCornerShape(12.dp)
                            )
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Text(
                            text = "v${availableUpdate.versionName} Notes",
                            style = MaterialTheme.typography.caption2,
                            color = WristTunesPalette.Primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = notesPreview,
                            style = MaterialTheme.typography.caption3,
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
    val columnState = rememberResponsiveColumnState()
    var confirmLogout by remember { mutableStateOf(false) }

    ScreenScaffold(scrollState = columnState) {
        ScalingLazyColumn(columnState = columnState) {
            item(key = "hdr") {
                ResponsiveListHeader(contentPadding = ListHeaderDefaults.firstItemPadding()) {
                    Text("Server & Account", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }

            item(key = "media_server") {
                Chip(
                    onClick = if (settings.savedServers.isNotEmpty()) onOpenServers else onOpenAuth,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Media Server", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    secondaryLabel = {
                        Text(
                            text = settings.activeServerName.ifBlank { "Not connected" },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    icon = { Icon(Icons.Rounded.Dns, contentDescription = null) },
                    colors = ChipDefaults.secondaryChipColors()
                )
            }

            item(key = "manual_server") {
                Chip(
                    onClick = onOpenManual,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Manual Server", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    secondaryLabel = {
                        Text("URL & token", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    },
                    icon = { Icon(Icons.Rounded.Key, contentDescription = null) },
                    colors = ChipDefaults.secondaryChipColors()
                )
            }

            if (settings.hasServerCredentials) {
                item(key = "music_library") {
                    Chip(
                        onClick = onOpenMusicLibrary,
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Music Library", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        secondaryLabel = {
                            Text(
                                text = settings.activeSectionTitle.ifBlank { "Choose library" },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        icon = { Icon(Icons.Rounded.LibraryMusic, contentDescription = null) },
                        colors = ChipDefaults.secondaryChipColors()
                    )
                }

                item(key = "refresh_library") {
                    Chip(
                        onClick = onRefreshLibrary,
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Refresh Library", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        secondaryLabel = {
                            Text("Reload sections", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        },
                        icon = { Icon(Icons.Rounded.Refresh, contentDescription = null) },
                        colors = ChipDefaults.secondaryChipColors()
                    )
                }
            }

            item(key = "about") {
                Chip(
                    onClick = onOpenAbout,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("About", maxLines = 1) },
                    secondaryLabel = {
                        Text(
                            text = "v${BuildConfig.VERSION_NAME} · MIT",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    icon = { Icon(Icons.Rounded.Info, contentDescription = null) },
                    colors = ChipDefaults.secondaryChipColors()
                )
            }

            if (settings.hasServerCredentials) {
                item(key = "log_out") {
                    Chip(
                        onClick = { confirmLogout = true },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Log Out", maxLines = 1, color = WristTunesPalette.Error) },
                        icon = {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.Logout,
                                contentDescription = null,
                                tint = WristTunesPalette.Error
                            )
                        },
                        colors = ChipDefaults.secondaryChipColors()
                    )
                }
            }
        }
    }

    Dialog(showDialog = confirmLogout, onDismissRequest = { confirmLogout = false }) {
        Alert(
            title = { Text("Log out?", textAlign = TextAlign.Center) },
            negativeButton = {
                Button(
                    onClick = { confirmLogout = false },
                    colors = ButtonDefaults.secondaryButtonColors()
                ) {
                    Text("No")
                }
            },
            positiveButton = {
                Button(
                    onClick = {
                        confirmLogout = false
                        onLogout()
                    },
                    colors = ButtonDefaults.buttonColors(backgroundColor = WristTunesPalette.Error)
                ) {
                    Text("Out", color = WristTunesPalette.OnError)
                }
            }
        ) {
            Text(
                text = "Clears server login. Downloads stay saved.",
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.caption2,
                color = WristTunesPalette.OnSurfaceMuted
            )
        }
    }
}

@Composable
private fun UpdateStatusChip(
    copy: UpdatePillCopy,
    enabled: Boolean,
    onClick: () -> Unit
) {
    Chip(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth(),
        label = {
            Text(
                text = copy.title,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        secondaryLabel = {
            Text(
                text = copy.subtitle,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        icon = {
            Box(
                modifier = Modifier.size(24.dp),
                contentAlignment = Alignment.Center
            ) {
                when {
                    copy.showDeterminateProgress -> CircularProgressIndicator(
                        progress = copy.progress.coerceIn(0f, 1f),
                        indicatorColor = WristTunesPalette.Primary,
                        trackColor = WristTunesPalette.SurfaceElevated,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(20.dp)
                    )

                    copy.isBusy -> CircularProgressIndicator(
                        indicatorColor = WristTunesPalette.Primary,
                        trackColor = WristTunesPalette.SurfaceElevated,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(20.dp)
                    )

                    else -> Icon(
                        imageVector = if (copy.isError) Icons.Rounded.Warning else Icons.Rounded.SystemUpdate,
                        contentDescription = null,
                        tint = when {
                            copy.isPrimary -> WristTunesPalette.OnPrimary
                            copy.isError -> WristTunesPalette.Error
                            else -> WristTunesPalette.OnSurface
                        },
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        },
        colors = if (copy.isPrimary) {
            ChipDefaults.primaryChipColors()
        } else {
            ChipDefaults.secondaryChipColors()
        }
    )
}

@Composable
private fun RelayAlertCard() {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(WristTunesPalette.SurfaceElevated, RoundedCornerShape(12.dp))
            .border(
                1.dp,
                WristTunesPalette.Primary.copy(alpha = 0.55f),
                RoundedCornerShape(12.dp)
            )
            .padding(horizontal = 10.dp, vertical = 7.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = "Relay Active",
            style = MaterialTheme.typography.caption1,
            color = WristTunesPalette.Primary,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(modifier = Modifier.height(1.dp))
        Text(
            text = "2 Mbps limit · Check forwarding",
            style = MaterialTheme.typography.caption3,
            color = WristTunesPalette.OnSurfaceMuted,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun UpdateHelperCard(
    title: String,
    body: String,
    command: String
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(WristTunesPalette.SurfaceElevated, RoundedCornerShape(12.dp))
            .border(
                1.dp,
                WristTunesPalette.Primary.copy(alpha = 0.5f),
                RoundedCornerShape(12.dp)
            )
            .padding(horizontal = 10.dp, vertical = 8.dp)
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.caption1,
            color = WristTunesPalette.Primary,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = body,
            style = MaterialTheme.typography.caption3,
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
