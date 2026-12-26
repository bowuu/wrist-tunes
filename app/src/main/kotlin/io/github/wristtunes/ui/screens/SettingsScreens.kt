package io.github.wristtunes.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.CellTower
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Update
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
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
import androidx.wear.compose.material.RadioButton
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
import io.github.wristtunes.R
import io.github.wristtunes.data.api.EndpointHealth
import io.github.wristtunes.data.model.AppSettings
import io.github.wristtunes.data.model.DownloadQuality
import io.github.wristtunes.data.model.OfflineStorageLimit
import io.github.wristtunes.data.model.StreamQuality
import io.github.wristtunes.data.update.AvailableUpdate
import io.github.wristtunes.data.update.UpdateState
import io.github.wristtunes.ui.state.OfflineStorageUiState
import io.github.wristtunes.ui.theme.WristTunesPalette
import io.github.wristtunes.ui.util.FormatUtils

data class DiagnosticsUiState(
    val endpointHealth: EndpointHealth,
    val streamCodecTier: String,
    val streamCacheBytes: Long,
    val offlineUsedBytes: Long,
    val pendingScrobbles: Int,
    val pendingRatings: Int,
    val appVersion: String = BuildConfig.VERSION_NAME
)

@Composable
fun SettingsScreen(
    settings: AppSettings,
    storage: OfflineStorageUiState,
    streamCacheBytes: Long,
    diagnostics: DiagnosticsUiState,
    isRetestingDirect: Boolean,
    updateState: UpdateState,
    availableUpdate: AvailableUpdate?,
    onSelectStreamQuality: (StreamQuality) -> Unit,
    onSelectDownloadQuality: (DownloadQuality) -> Unit,
    onSelectStorageLimit: (OfflineStorageLimit) -> Unit,
    onToggleWarnLargeLteDownloads: () -> Unit,
    onClearStreamCache: () -> Unit,
    onRetestDirectConnections: () -> Unit,
    onToggleLoudnessLeveling: () -> Unit,
    onToggleRequireBluetooth: () -> Unit,
    onCheckForUpdates: () -> Unit,
    onInstallUpdate: (AvailableUpdate) -> Unit,
    onToggleAutoCheckUpdates: () -> Unit,
    onOpenServers: () -> Unit,
    onOpenAuth: () -> Unit,
    onOpenManual: () -> Unit,
    onRefreshLibrary: () -> Unit,
    onOpenAbout: () -> Unit,
    onLogout: () -> Unit
) {
    val columnState = rememberResponsiveColumnState()
    var confirmLogout by remember { mutableStateOf(false) }
    var showStreamQualityDialog by remember { mutableStateOf(false) }
    var showDownloadQualityDialog by remember { mutableStateOf(false) }
    var showStorageLimitDialog by remember { mutableStateOf(false) }

    ScreenScaffold(scrollState = columnState) {
        ScalingLazyColumn(columnState = columnState) {
            item {
                ResponsiveListHeader(contentPadding = ListHeaderDefaults.firstItemPadding()) {
                    Text("Settings")
                }
            }

            item {
                Chip(
                    onClick = { showStreamQualityDialog = true },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Stream Quality", maxLines = 1) },
                    secondaryLabel = { Text(settings.streamQuality.label, maxLines = 1) },
                    icon = { Icon(Icons.Rounded.CellTower, contentDescription = null) },
                    colors = ChipDefaults.secondaryChipColors()
                )
            }

            item {
                Chip(
                    onClick = { showDownloadQualityDialog = true },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Download Quality", maxLines = 1) },
                    secondaryLabel = { Text(settings.downloadQuality.label, maxLines = 1) },
                    icon = { Icon(Icons.Rounded.Download, contentDescription = null) },
                    colors = ChipDefaults.secondaryChipColors()
                )
            }

            item {
                ToggleChip(
                    checked = settings.loudnessLevelingEnabled,
                    onCheckedChange = { onToggleLoudnessLeveling() },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Loudness Level", maxLines = 1) },
                    secondaryLabel = {
                        Text(
                            if (settings.loudnessLevelingEnabled) "Attenuate loud tracks" else "Off",
                            maxLines = 1
                        )
                    },
                    appIcon = { Icon(Icons.Rounded.GraphicEq, contentDescription = null) },
                    toggleControl = {
                        Switch(checked = settings.loudnessLevelingEnabled)
                    },
                    colors = ToggleChipDefaults.toggleChipColors()
                )
            }

            item {
                ToggleChip(
                    checked = settings.requireBluetoothForPlayback,
                    onCheckedChange = { onToggleRequireBluetooth() },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Speaker Guard", maxLines = 1) },
                    secondaryLabel = {
                        Text(
                            if (settings.requireBluetoothForPlayback) "Bluetooth required" else "Allow speaker",
                            maxLines = 1
                        )
                    },
                    appIcon = { Icon(Icons.Rounded.Bluetooth, contentDescription = null) },
                    toggleControl = {
                        Switch(checked = settings.requireBluetoothForPlayback)
                    },
                    colors = ToggleChipDefaults.toggleChipColors()
                )
            }

            item {
                ResponsiveListHeader {
                    Text("Offline Storage")
                }
            }

            item {
                val limitText = if (settings.offlineStorageLimit.limitBytes != null) {
                    "${FormatUtils.formatBytes(storage.usedBytes)} / ${settings.offlineStorageLimit.shortLabel}"
                } else {
                    "${FormatUtils.formatBytes(storage.usedBytes)} used · No limit"
                }
                Chip(
                    onClick = { showStorageLimitDialog = true },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Storage Limit", maxLines = 1) },
                    secondaryLabel = {
                        Text(
                            text = "$limitText · ${FormatUtils.formatBytes(storage.availableBytes)} free",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    icon = { Icon(Icons.Rounded.Storage, contentDescription = null) },
                    colors = ChipDefaults.secondaryChipColors()
                )
            }

            item {
                Chip(
                    onClick = onClearStreamCache,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Clear Stream Cache", maxLines = 1) },
                    secondaryLabel = {
                        Text(
                            text = "${FormatUtils.formatBytes(streamCacheBytes)} / 64.0 MB",
                            maxLines = 1
                        )
                    },
                    icon = { Icon(Icons.Rounded.CleaningServices, contentDescription = null) },
                    colors = ChipDefaults.secondaryChipColors()
                )
            }

            item {
                ToggleChip(
                    checked = settings.warnLargeLteDownloads,
                    onCheckedChange = { onToggleWarnLargeLteDownloads() },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Warn Large LTE DL", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    secondaryLabel = {
                        Text(
                            text = if (settings.warnLargeLteDownloads) "Prompt > 15 tracks" else "Off",
                            maxLines = 1
                        )
                    },
                    appIcon = { Icon(Icons.Rounded.CellTower, contentDescription = null) },
                    toggleControl = {
                        Switch(checked = settings.warnLargeLteDownloads)
                    },
                    colors = ToggleChipDefaults.toggleChipColors()
                )
            }

            item {
                Chip(
                    onClick = if (settings.savedServers.isNotEmpty()) onOpenServers else onOpenAuth,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Media Server", maxLines = 1) },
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

            item {
                Chip(
                    onClick = onOpenManual,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Manual Server", maxLines = 1) },
                    secondaryLabel = { Text("URL & token override", maxLines = 1) },
                    icon = { Icon(Icons.Rounded.Key, contentDescription = null) },
                    colors = ChipDefaults.secondaryChipColors()
                )
            }

            if (settings.hasServerCredentials) {
                item {
                    Chip(
                        onClick = onRefreshLibrary,
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Refresh Library", maxLines = 1) },
                        secondaryLabel = {
                            Text(settings.activeSectionTitle.ifBlank { "Auto-detect" }, maxLines = 1)
                        },
                        icon = { Icon(Icons.Rounded.Refresh, contentDescription = null) },
                        colors = ChipDefaults.secondaryChipColors()
                    )
                }
            }

            item {
                ResponsiveListHeader {
                    Text("App Updates")
                }
            }

            item {
                val installedVersion = BuildConfig.VERSION_NAME
                val sizeLabel = availableUpdate
                    ?.takeIf { it.apkSizeBytes > 0L }
                    ?.let { FormatUtils.formatBytes(it.apkSizeBytes) }

                when {
                    updateState is UpdateState.Checking -> {
                        Chip(
                            onClick = {},
                            enabled = false,
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("Checking…", maxLines = 1) },
                            secondaryLabel = { Text("v$installedVersion", maxLines = 1) },
                            icon = {
                                CircularProgressIndicator(
                                    indicatorColor = WristTunesPalette.Primary,
                                    trackColor = WristTunesPalette.SurfaceElevated,
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(20.dp)
                                )
                            },
                            colors = ChipDefaults.secondaryChipColors()
                        )
                    }

                    updateState is UpdateState.Downloading -> {
                        val pct = (updateState.progress * 100f).toInt().coerceIn(0, 100)
                        Chip(
                            onClick = {},
                            enabled = false,
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("Downloading… $pct%", maxLines = 1) },
                            secondaryLabel = {
                                Text(
                                    text = "v${updateState.release.versionName}",
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            icon = {
                                CircularProgressIndicator(
                                    progress = updateState.progress.coerceIn(0f, 1f),
                                    indicatorColor = WristTunesPalette.Primary,
                                    trackColor = WristTunesPalette.SurfaceElevated,
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(20.dp)
                                )
                            },
                            colors = ChipDefaults.secondaryChipColors()
                        )
                    }

                    updateState is UpdateState.Committing -> {
                        Chip(
                            onClick = {},
                            enabled = false,
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("Installing…", maxLines = 1) },
                            secondaryLabel = {
                                Text(
                                    text = availableUpdate?.let { "v${it.versionName}" } ?: "Applying update",
                                    maxLines = 1
                                )
                            },
                            icon = {
                                CircularProgressIndicator(
                                    indicatorColor = WristTunesPalette.Primary,
                                    trackColor = WristTunesPalette.SurfaceElevated,
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(20.dp)
                                )
                            },
                            colors = ChipDefaults.secondaryChipColors()
                        )
                    }

                    availableUpdate != null -> {
                        Chip(
                            onClick = { onInstallUpdate(availableUpdate) },
                            modifier = Modifier.fillMaxWidth(),
                            label = {
                                Text(
                                    text = "Install Update v${availableUpdate.versionName}",
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            secondaryLabel = {
                                Text(
                                    text = if (updateState is UpdateState.AwaitingUserConfirmation) {
                                        "Confirm system prompt"
                                    } else if (sizeLabel != null) {
                                        "$sizeLabel · v$installedVersion"
                                    } else {
                                        "v$installedVersion → v${availableUpdate.versionName}"
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            icon = { Icon(Icons.Rounded.SystemUpdate, contentDescription = null) },
                            colors = ChipDefaults.primaryChipColors()
                        )
                    }

                    else -> {
                        val subtitle = when (updateState) {
                            is UpdateState.UpToDate -> "Up to date (v${updateState.currentVersion})"
                            else -> "v$installedVersion"
                        }
                        Chip(
                            onClick = onCheckForUpdates,
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("Check for Updates", maxLines = 1) },
                            secondaryLabel = {
                                Text(
                                    text = subtitle,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            icon = { Icon(Icons.Rounded.SystemUpdate, contentDescription = null) },
                            colors = ChipDefaults.secondaryChipColors()
                        )
                    }
                }
            }

            if (updateState is UpdateState.RequiresPermission) {
                item {
                    UpdateHelperCard(
                        title = "Allow Self-Updates",
                        body = "Run once via ADB:",
                        command = "adb shell appops set io.github.wristtunes REQUEST_INSTALL_PACKAGES allow"
                    )
                }
            }

            if (updateState is UpdateState.Error) {
                item {
                    if (updateState.isSignatureMismatch) {
                        UpdateHelperCard(
                            title = "Signing Key Mismatch",
                            body = "Uninstall this build once, then install the GitHub release APK:",
                            command = "adb install -r wrist-tunes-vX.Y.Z.apk"
                        )
                    } else {
                        Text(
                            text = updateState.message,
                            style = MaterialTheme.typography.caption2,
                            color = WristTunesPalette.Error,
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            item {
                ToggleChip(
                    checked = settings.autoCheckUpdates,
                    onCheckedChange = { onToggleAutoCheckUpdates() },
                    modifier = Modifier.fillMaxWidth(),
                    label = {
                        Text(
                            text = "Auto-Check Updates",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    secondaryLabel = {
                        Text(
                            text = if (settings.autoCheckUpdates) "Daily when opened" else "Manual only",
                            maxLines = 1
                        )
                    },
                    appIcon = { Icon(Icons.Rounded.Update, contentDescription = null) },
                    toggleControl = {
                        Switch(checked = settings.autoCheckUpdates)
                    },
                    colors = ToggleChipDefaults.toggleChipColors()
                )
            }

            item {
                Chip(
                    onClick = onOpenAbout,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("About", maxLines = 1) },
                    secondaryLabel = { Text("Disclaimer & license", maxLines = 1) },
                    icon = { Icon(Icons.Rounded.Info, contentDescription = null) },
                    colors = ChipDefaults.secondaryChipColors()
                )
            }

            if (settings.hasServerCredentials) {
                item {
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

            item {
                ResponsiveListHeader {
                    Text("Connection Diagnostics")
                }
            }

            if (diagnostics.endpointHealth.isRelay) {
                item {
                    UpdateHelperCard(
                        title = "Plex Relay Active",
                        body = diagnostics.endpointHealth.warningMessage
                            ?: "Warning: Connected via Plex Relay (throttled). Check remote port-forwarding.",
                        command = "2 Mbps Relay limit"
                    )
                }
                item {
                    Chip(
                        onClick = onRetestDirectConnections,
                        enabled = !isRetestingDirect,
                        modifier = Modifier.fillMaxWidth(),
                        label = {
                            Text(
                                text = if (isRetestingDirect) "Testing…" else "Re-test Direct Connections",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        icon = {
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
                                    tint = WristTunesPalette.Secondary
                                )
                            }
                        },
                        colors = ChipDefaults.secondaryChipColors()
                    )
                }
            }

            item {
                DiagnosticsCard(diagnostics = diagnostics)
            }
        }
    }

    Dialog(showDialog = showStreamQualityDialog, onDismissRequest = { showStreamQualityDialog = false }) {
        Alert(title = { Text("Stream Quality", textAlign = TextAlign.Center) }) {
            StreamQuality.entries.forEach { preset ->
                item {
                    ToggleChip(
                        checked = settings.streamQuality == preset,
                        onCheckedChange = {
                            onSelectStreamQuality(preset)
                            showStreamQualityDialog = false
                        },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(preset.label, maxLines = 1) },
                        secondaryLabel = {
                            val hint = when (preset) {
                                StreamQuality.EFFICIENT -> "Smart direct play ≤160k"
                                StreamQuality.HIGH -> "Default · Smart direct"
                                StreamQuality.ORIGINAL -> "Direct Play lossless"
                            }
                            Text(hint, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        },
                        toggleControl = { RadioButton(selected = settings.streamQuality == preset) },
                        colors = ToggleChipDefaults.toggleChipColors()
                    )
                }
            }
        }
    }

    Dialog(showDialog = showDownloadQualityDialog, onDismissRequest = { showDownloadQualityDialog = false }) {
        Alert(title = { Text("Download Quality", textAlign = TextAlign.Center) }) {
            DownloadQuality.entries.forEach { preset ->
                item {
                    ToggleChip(
                        checked = settings.downloadQuality == preset,
                        onCheckedChange = {
                            onSelectDownloadQuality(preset)
                            showDownloadQualityDialog = false
                        },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(preset.label, maxLines = 1) },
                        secondaryLabel = {
                            val hint = when (preset) {
                                DownloadQuality.EFFICIENT -> "Smallest storage"
                                DownloadQuality.HIGH -> "Default · Best balance"
                                DownloadQuality.ORIGINAL -> "Untouched source file"
                            }
                            Text(hint, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        },
                        toggleControl = { RadioButton(selected = settings.downloadQuality == preset) },
                        colors = ToggleChipDefaults.toggleChipColors()
                    )
                }
            }
        }
    }

    Dialog(showDialog = showStorageLimitDialog, onDismissRequest = { showStorageLimitDialog = false }) {
        Alert(title = { Text("Storage Limit", textAlign = TextAlign.Center) }) {
            OfflineStorageLimit.entries.forEach { preset ->
                item {
                    ToggleChip(
                        checked = settings.offlineStorageLimit == preset,
                        onCheckedChange = {
                            onSelectStorageLimit(preset)
                            showStorageLimitDialog = false
                        },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(preset.label, maxLines = 1) },
                        secondaryLabel = {
                            val hint = if (preset == OfflineStorageLimit.FOUR_GB) "Default" else null
                            if (hint != null) Text(hint, maxLines = 1)
                        },
                        toggleControl = { RadioButton(selected = settings.offlineStorageLimit == preset) },
                        colors = ToggleChipDefaults.toggleChipColors()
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
                text = "Clears saved server credentials. Offline downloads stay on your watch.",
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.caption2,
                color = WristTunesPalette.OnSurfaceMuted
            )
        }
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
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = body,
            style = MaterialTheme.typography.caption3,
            color = WristTunesPalette.OnSurfaceMuted,
            textAlign = TextAlign.Center,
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

@Composable
private fun DiagnosticsCard(diagnostics: DiagnosticsUiState) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(WristTunesPalette.Surface, RoundedCornerShape(14.dp))
            .border(
                1.dp,
                if (diagnostics.endpointHealth.isRelay) {
                    WristTunesPalette.Secondary.copy(alpha = 0.6f)
                } else {
                    WristTunesPalette.SurfaceElevated
                },
                RoundedCornerShape(14.dp)
            )
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        DiagnosticsRow("Endpoint", diagnostics.endpointHealth.type.label, highlightWarning = diagnostics.endpointHealth.isRelay)
        DiagnosticsRow("Codec/Tier", diagnostics.streamCodecTier)
        DiagnosticsRow("Stream Cache", FormatUtils.formatBytes(diagnostics.streamCacheBytes))
        DiagnosticsRow("Offline Used", FormatUtils.formatBytes(diagnostics.offlineUsedBytes))
        DiagnosticsRow("Pending Scrobbles", diagnostics.pendingScrobbles.toString())
        if (diagnostics.pendingRatings > 0) {
            DiagnosticsRow("Pending Ratings", diagnostics.pendingRatings.toString())
        }
        DiagnosticsRow("Version", "v${diagnostics.appVersion}")
    }
}

@Composable
private fun DiagnosticsRow(
    label: String,
    value: String,
    highlightWarning: Boolean = false
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.caption3,
            color = WristTunesPalette.OnSurfaceMuted,
            maxLines = 1
        )
        Text(
            text = value,
            style = MaterialTheme.typography.caption3,
            color = if (highlightWarning) WristTunesPalette.Secondary else WristTunesPalette.Primary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun AboutScreen() {
    val columnState = rememberResponsiveColumnState()
    ScreenScaffold(scrollState = columnState) {
        ScalingLazyColumn(columnState = columnState) {
            item {
                ResponsiveListHeader(contentPadding = ListHeaderDefaults.firstItemPadding()) {
                    Text("About")
                }
            }
            item {
                Text(
                    text = "WristTunes v${BuildConfig.VERSION_NAME}",
                    style = MaterialTheme.typography.title3,
                    color = WristTunesPalette.Primary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            item {
                Text(
                    text = "Independent open-source audio client (MIT License).",
                    style = MaterialTheme.typography.caption2,
                    color = WristTunesPalette.OnSurface,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp)
                )
            }
            item {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = stringResource(R.string.disclaimer_text),
                    style = MaterialTheme.typography.caption3,
                    color = WristTunesPalette.OnSurfaceMuted,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp)
                )
            }
        }
    }
}
