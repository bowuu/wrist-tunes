package io.github.wristtunes.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.foundation.lazy.items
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
import io.github.wristtunes.data.model.AccentColor
import io.github.wristtunes.data.model.AppSettings
import io.github.wristtunes.data.model.DownloadQuality
import io.github.wristtunes.data.model.LibrarySection
import io.github.wristtunes.data.model.OfflineStorageLimit
import io.github.wristtunes.data.model.PlayerBackgroundMode
import io.github.wristtunes.data.model.ProgressRingStyle
import io.github.wristtunes.data.model.RatingControlMode
import io.github.wristtunes.data.model.StreamQuality
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import io.github.wristtunes.data.update.AvailableUpdate
import io.github.wristtunes.data.update.UpdateState
import io.github.wristtunes.playback.SleepTimerState
import io.github.wristtunes.ui.state.OfflineStorageUiState
import io.github.wristtunes.ui.state.UiLoadState
import io.github.wristtunes.ui.theme.WristTunesPalette
import io.github.wristtunes.ui.util.FormatUtils

@Composable
fun SettingsScreen(
    settings: AppSettings,
    storage: OfflineStorageUiState,
    streamCacheBytes: Long,
    endpointHealth: EndpointHealth,
    isRetestingDirect: Boolean,
    updateState: UpdateState,
    availableUpdate: AvailableUpdate?,
    isSelfUpdateEnabled: Boolean = true,
    onOpenStreamQuality: () -> Unit,
    onOpenDownloadQuality: () -> Unit,
    onOpenAccentColor: () -> Unit,
    onOpenPlayerBackground: () -> Unit,
    onOpenProgressRing: () -> Unit = {},
    onOpenRatingControl: () -> Unit = {},
    onSelectStorageLimit: (OfflineStorageLimit) -> Unit,
    onToggleDownloadOnWifiOnly: () -> Unit = {},
    onToggleWarnLargeLteDownloads: () -> Unit,
    onOpenManageDownloads: () -> Unit = {},
    onClearStreamCache: () -> Unit,
    sleepTimerState: SleepTimerState = SleepTimerState(),
    onOpenSleepTimer: () -> Unit = {},
    onRetestDirectConnections: () -> Unit,
    onToggleLoudnessLeveling: () -> Unit,
    onToggleAudioOffload: () -> Unit = {},
    onToggleRequireBluetooth: () -> Unit,
    onCheckForUpdates: () -> Unit,
    onInstallUpdate: (AvailableUpdate) -> Unit,
    onToggleAutoCheckUpdates: () -> Unit,
    onOpenServers: () -> Unit,
    onOpenAuth: () -> Unit,
    onOpenManual: () -> Unit,
    onOpenMusicLibrary: () -> Unit,
    onRefreshLibrary: () -> Unit,
    onOpenDiagnostics: () -> Unit = {},
    onOpenAbout: () -> Unit,
    onLogout: () -> Unit
) {
    val columnState = rememberResponsiveColumnState()
    var confirmLogout by remember { mutableStateOf(false) }
    var confirmClearCache by remember { mutableStateOf(false) }
    var showStorageLimitDialog by remember { mutableStateOf(false) }

    ScreenScaffold(scrollState = columnState) {
        ScalingLazyColumn(columnState = columnState) {
            item {
                ResponsiveListHeader(contentPadding = ListHeaderDefaults.firstItemPadding()) {
                    Text("Settings")
                }
            }

            if (endpointHealth.isRelay) {
                item {
                    UpdateHelperCard(
                        title = "Plex Relay Active",
                        body = endpointHealth.warningMessage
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
                                text = if (isRetestingDirect) "Testing…" else "Retest Direct",
                                maxLines = 2,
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
                Chip(
                    onClick = onOpenStreamQuality,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Stream Quality", maxLines = 2, overflow = TextOverflow.Ellipsis) },
                    secondaryLabel = {
                        Text(settings.streamQuality.label, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    },
                    icon = { Icon(Icons.Rounded.CellTower, contentDescription = null) },
                    colors = ChipDefaults.secondaryChipColors()
                )
            }

            item {
                Chip(
                    onClick = onOpenDownloadQuality,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Download Quality", maxLines = 2, overflow = TextOverflow.Ellipsis) },
                    secondaryLabel = {
                        Text(settings.downloadQuality.label, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    },
                    icon = { Icon(Icons.Rounded.Download, contentDescription = null) },
                    colors = ChipDefaults.secondaryChipColors()
                )
            }

            item {
                Chip(
                    onClick = onOpenAccentColor,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Accent Color", maxLines = 2, overflow = TextOverflow.Ellipsis) },
                    secondaryLabel = {
                        Text(settings.accentColor.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    },
                    icon = {
                        Box(
                            modifier = Modifier
                                .size(18.dp)
                                .clip(CircleShape)
                                .background(Color(settings.accentColor.primaryArgb))
                                .border(1.dp, Color.White.copy(alpha = 0.35f), CircleShape)
                        )
                    },
                    colors = ChipDefaults.secondaryChipColors()
                )
            }

            item {
                Chip(
                    onClick = onOpenPlayerBackground,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Player Background", maxLines = 2, overflow = TextOverflow.Ellipsis) },
                    secondaryLabel = {
                        Text(settings.playerBackgroundMode.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    },
                    icon = { Icon(Icons.Rounded.Wallpaper, contentDescription = null) },
                    colors = ChipDefaults.secondaryChipColors()
                )
            }

            item {
                Chip(
                    onClick = onOpenProgressRing,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Progress Ring", maxLines = 2, overflow = TextOverflow.Ellipsis) },
                    secondaryLabel = {
                        Text(settings.progressRingStyle.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    },
                    icon = {
                        ProgressRingSwatch(
                            style = settings.progressRingStyle,
                            accent = WristTunesPalette.Primary
                        )
                    },
                    colors = ChipDefaults.secondaryChipColors()
                )
            }

            item {
                Chip(
                    onClick = onOpenRatingControl,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Rating Control", maxLines = 2, overflow = TextOverflow.Ellipsis) },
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

            item {
                ToggleChip(
                    checked = settings.loudnessLevelingEnabled,
                    onCheckedChange = { onToggleLoudnessLeveling() },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Loudness", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    secondaryLabel = {
                        Text(
                            text = if (settings.loudnessLevelingEnabled) "Match track volume" else "Original volume",
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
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
                    checked = settings.audioOffloadEnabled,
                    onCheckedChange = { onToggleAudioOffload() },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Audio Offload", maxLines = 2, overflow = TextOverflow.Ellipsis) },
                    secondaryLabel = {
                        Text(
                            text = "Saves battery; turn off if audio stutters",
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    appIcon = { Icon(Icons.Rounded.BatterySaver, contentDescription = null) },
                    toggleControl = {
                        Switch(checked = settings.audioOffloadEnabled)
                    },
                    colors = ToggleChipDefaults.toggleChipColors()
                )
            }

            item {
                ToggleChip(
                    checked = settings.requireBluetoothForPlayback,
                    onCheckedChange = { onToggleRequireBluetooth() },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Bluetooth Only", maxLines = 2, overflow = TextOverflow.Ellipsis) },
                    secondaryLabel = {
                        Text(
                            text = if (settings.requireBluetoothForPlayback) "Block watch speaker" else "Allow watch speaker",
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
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
                    label = { Text("Storage Limit", maxLines = 2, overflow = TextOverflow.Ellipsis) },
                    secondaryLabel = {
                        Text(
                            text = "$limitText · ${FormatUtils.formatBytes(storage.availableBytes)} free",
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    icon = { Icon(Icons.Rounded.Storage, contentDescription = null) },
                    colors = ChipDefaults.secondaryChipColors()
                )
            }

            item {
                Chip(
                    onClick = onOpenManageDownloads,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Manage Downloads", maxLines = 2, overflow = TextOverflow.Ellipsis) },
                    secondaryLabel = {
                        Text(
                            text = "${storage.trackCount} tracks · ${FormatUtils.formatBytes(storage.usedBytes)}",
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    icon = { Icon(Icons.Rounded.DownloadDone, contentDescription = null) },
                    colors = ChipDefaults.secondaryChipColors()
                )
            }

            item {
                Chip(
                    onClick = { confirmClearCache = true },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Clear Offline Cache", maxLines = 2, overflow = TextOverflow.Ellipsis) },
                    secondaryLabel = {
                        Text(
                            text = "${FormatUtils.formatBytes(streamCacheBytes)} / 64.0 MB",
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    icon = { Icon(Icons.Rounded.CleaningServices, contentDescription = null) },
                    colors = ChipDefaults.secondaryChipColors()
                )
            }

            item {
                ToggleChip(
                    checked = settings.downloadOnWifiOnly,
                    onCheckedChange = { onToggleDownloadOnWifiOnly() },
                    modifier = Modifier.fillMaxWidth(),
                    label = {
                        Text(
                            text = "Wi-Fi Only Downloads",
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    secondaryLabel = {
                        Text(
                            text = if (settings.downloadOnWifiOnly) {
                                "Protect watch LTE data"
                            } else {
                                "Allow cellular downloads"
                            },
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    appIcon = { Icon(Icons.Rounded.Wifi, contentDescription = null) },
                    toggleControl = {
                        Switch(checked = settings.downloadOnWifiOnly)
                    },
                    colors = ToggleChipDefaults.toggleChipColors()
                )
            }

            item {
                ToggleChip(
                    checked = settings.warnLargeLteDownloads,
                    onCheckedChange = { onToggleWarnLargeLteDownloads() },
                    modifier = Modifier.fillMaxWidth(),
                    label = {
                        Text(
                            text = "LTE Download Prompt",
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    secondaryLabel = {
                        Text(
                            text = if (settings.warnLargeLteDownloads) {
                                "Ask before downloading 15+ tracks on mobile"
                            } else {
                                "Download immediately"
                            },
                            maxLines = 3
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
                    label = { Text("Media Server", maxLines = 2, overflow = TextOverflow.Ellipsis) },
                    secondaryLabel = {
                        Text(
                            text = settings.activeServerName.ifBlank { "Not connected" },
                            maxLines = 2,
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
                    label = { Text("Manual Server", maxLines = 2, overflow = TextOverflow.Ellipsis) },
                    secondaryLabel = {
                        Text("URL & token override", maxLines = 2, overflow = TextOverflow.Ellipsis)
                    },
                    icon = { Icon(Icons.Rounded.Key, contentDescription = null) },
                    colors = ChipDefaults.secondaryChipColors()
                )
            }

            if (settings.hasServerCredentials) {
                item {
                    Chip(
                        onClick = onOpenMusicLibrary,
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Music Library", maxLines = 2, overflow = TextOverflow.Ellipsis) },
                        secondaryLabel = {
                            Text(
                                text = settings.activeSectionTitle.ifBlank { "Choose library" },
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        icon = { Icon(Icons.Rounded.LibraryMusic, contentDescription = null) },
                        colors = ChipDefaults.secondaryChipColors()
                    )
                }

                item {
                    Chip(
                        onClick = onRefreshLibrary,
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Refresh Library", maxLines = 2, overflow = TextOverflow.Ellipsis) },
                        secondaryLabel = {
                            Text("Reload sections", maxLines = 2, overflow = TextOverflow.Ellipsis)
                        },
                        icon = { Icon(Icons.Rounded.Refresh, contentDescription = null) },
                        colors = ChipDefaults.secondaryChipColors()
                    )
                }
            }

            if (isSelfUpdateEnabled) {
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
                                secondaryLabel = { Text("v$installedVersion", maxLines = 2, overflow = TextOverflow.Ellipsis) },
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
                            val downloadLabel = if (updateState.isAcquiringWifi) {
                                "Connecting Wi-Fi…"
                            } else {
                                "Downloading… $pct%"
                            }
                            val versionText = if (!updateState.transportLabel.isNullOrBlank()) {
                                "v${updateState.release.versionName} · ${updateState.transportLabel}"
                            } else {
                                "v${updateState.release.versionName}"
                            }
                            Chip(
                                onClick = {},
                                enabled = false,
                                modifier = Modifier.fillMaxWidth(),
                                label = { Text(downloadLabel, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                                secondaryLabel = {
                                    Text(
                                        text = versionText,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                icon = {
                                    if (updateState.isAcquiringWifi) {
                                        CircularProgressIndicator(
                                            indicatorColor = WristTunesPalette.Primary,
                                            trackColor = WristTunesPalette.SurfaceElevated,
                                            strokeWidth = 2.dp,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    } else {
                                        CircularProgressIndicator(
                                            progress = updateState.progress.coerceIn(0f, 1f),
                                            indicatorColor = WristTunesPalette.Primary,
                                            trackColor = WristTunesPalette.SurfaceElevated,
                                            strokeWidth = 2.dp,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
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
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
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
                                        maxLines = 2,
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
                                        maxLines = 2,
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
                                label = { Text("Check for Updates", maxLines = 2, overflow = TextOverflow.Ellipsis) },
                                secondaryLabel = {
                                    Text(
                                        text = subtitle,
                                        maxLines = 2,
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
                                text = "Auto Update",
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        secondaryLabel = {
                            Text(
                                text = if (settings.autoCheckUpdates) "Check daily on open" else "Manual check only",
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        appIcon = { Icon(Icons.Rounded.Update, contentDescription = null) },
                        toggleControl = {
                            Switch(checked = settings.autoCheckUpdates)
                        },
                        colors = ToggleChipDefaults.toggleChipColors()
                    )
                }
            }

            item {
                Chip(
                    onClick = onOpenDiagnostics,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Diagnostics & Data", maxLines = 2, overflow = TextOverflow.Ellipsis) },
                    secondaryLabel = {
                        Text("Status, data & events", maxLines = 2, overflow = TextOverflow.Ellipsis)
                    },
                    icon = { Icon(Icons.Rounded.Analytics, contentDescription = null) },
                    colors = ChipDefaults.secondaryChipColors()
                )
            }

            item {
                Chip(
                    onClick = onOpenAbout,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("About", maxLines = 1) },
                    secondaryLabel = {
                        Text("Disclaimer & license", maxLines = 2, overflow = TextOverflow.Ellipsis)
                    },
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
                        label = { Text(preset.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        secondaryLabel = {
                            val hint = if (preset == OfflineStorageLimit.FOUR_GB) "Default" else null
                            if (hint != null) Text(hint, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        },
                        toggleControl = { RadioButton(selected = settings.offlineStorageLimit == preset) },
                        colors = ToggleChipDefaults.toggleChipColors()
                    )
                }
            }
        }
    }

    Dialog(showDialog = confirmClearCache, onDismissRequest = { confirmClearCache = false }) {
        Alert(
            title = { Text("Clear offline cache?", textAlign = TextAlign.Center) },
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
                text = "Clears ${FormatUtils.formatBytes(streamCacheBytes)} of cached streams. Downloaded tracks stay saved.",
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.caption2,
                color = WristTunesPalette.OnSurfaceMuted
            )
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
fun StreamQualityScreen(
    selected: StreamQuality,
    onSelect: (StreamQuality) -> Unit
) {
    val columnState = rememberResponsiveColumnState()
    ScreenScaffold(scrollState = columnState) {
        ScalingLazyColumn(columnState = columnState) {
            item {
                ResponsiveListHeader(contentPadding = ListHeaderDefaults.firstItemPadding()) {
                    Text("Stream Quality")
                }
            }
            items(StreamQuality.entries, key = { it.name }) { preset ->
                val subtitle = when (preset) {
                    StreamQuality.EFFICIENT -> "Data saver"
                    StreamQuality.HIGH -> "Recommended"
                    StreamQuality.ORIGINAL -> "Direct play source"
                }
                ToggleChip(
                    checked = selected == preset,
                    onCheckedChange = { onSelect(preset) },
                    modifier = Modifier.fillMaxWidth(),
                    label = {
                        Text(
                            text = preset.label,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    secondaryLabel = {
                        Text(
                            text = subtitle,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    toggleControl = { RadioButton(selected = selected == preset) },
                    colors = ToggleChipDefaults.toggleChipColors()
                )
            }
        }
    }
}

@Composable
fun DownloadQualityScreen(
    selected: DownloadQuality,
    onSelect: (DownloadQuality) -> Unit
) {
    val columnState = rememberResponsiveColumnState()
    ScreenScaffold(scrollState = columnState) {
        ScalingLazyColumn(columnState = columnState) {
            item {
                ResponsiveListHeader(contentPadding = ListHeaderDefaults.firstItemPadding()) {
                    Text("Download Quality")
                }
            }
            items(DownloadQuality.entries, key = { it.name }) { preset ->
                val subtitle = when (preset) {
                    DownloadQuality.EFFICIENT -> "Saves watch storage"
                    DownloadQuality.HIGH -> "Recommended"
                    DownloadQuality.ORIGINAL -> "Uncompressed source"
                }
                ToggleChip(
                    checked = selected == preset,
                    onCheckedChange = { onSelect(preset) },
                    modifier = Modifier.fillMaxWidth(),
                    label = {
                        Text(
                            text = preset.label,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    secondaryLabel = {
                        Text(
                            text = subtitle,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    toggleControl = { RadioButton(selected = selected == preset) },
                    colors = ToggleChipDefaults.toggleChipColors()
                )
            }
        }
    }
}

@Composable
fun AccentColorScreen(
    selected: AccentColor,
    onSelect: (AccentColor) -> Unit
) {
    val columnState = rememberResponsiveColumnState()
    ScreenScaffold(scrollState = columnState) {
        ScalingLazyColumn(columnState = columnState) {
            item {
                ResponsiveListHeader(contentPadding = ListHeaderDefaults.firstItemPadding()) {
                    Text("Accent Color")
                }
            }
            items(AccentColor.entries, key = { it.name }) { preset ->
                ToggleChip(
                    checked = selected == preset,
                    onCheckedChange = { onSelect(preset) },
                    modifier = Modifier.fillMaxWidth(),
                    label = {
                        Text(
                            text = preset.label,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    secondaryLabel = if (preset == AccentColor.DEFAULT) {
                        { Text("Default", maxLines = 1) }
                    } else {
                        null
                    },
                    appIcon = {
                        Box(
                            modifier = Modifier
                                .size(18.dp)
                                .clip(CircleShape)
                                .background(Color(preset.primaryArgb))
                                .border(1.dp, Color.White.copy(alpha = 0.4f), CircleShape)
                        )
                    },
                    toggleControl = { RadioButton(selected = selected == preset) },
                    colors = ToggleChipDefaults.toggleChipColors()
                )
            }
        }
    }
}

@Composable
fun PlayerBackgroundScreen(
    selected: PlayerBackgroundMode,
    onSelect: (PlayerBackgroundMode) -> Unit
) {
    val columnState = rememberResponsiveColumnState()
    val accent = WristTunesPalette.Primary
    ScreenScaffold(scrollState = columnState) {
        ScalingLazyColumn(columnState = columnState) {
            item {
                ResponsiveListHeader(contentPadding = ListHeaderDefaults.firstItemPadding()) {
                    Text("Player Background", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            items(PlayerBackgroundMode.entries, key = { it.name }) { mode ->
                ToggleChip(
                    checked = selected == mode,
                    onCheckedChange = { onSelect(mode) },
                    modifier = Modifier.fillMaxWidth(),
                    label = {
                        Text(
                            text = mode.label,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    secondaryLabel = {
                        Text(
                            text = mode.subtitle,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    appIcon = {
                        PlayerBackgroundSwatch(mode = mode, accent = accent)
                    },
                    toggleControl = { RadioButton(selected = selected == mode) },
                    colors = ToggleChipDefaults.toggleChipColors()
                )
            }
        }
    }
}

@Composable
private fun PlayerBackgroundSwatch(
    mode: PlayerBackgroundMode,
    accent: Color
) {
    val borderBrush = Color.White.copy(alpha = 0.4f)
    when (mode) {
        PlayerBackgroundMode.PURE_BLACK -> {
            Box(
                modifier = Modifier
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(Color.Black)
                    .border(1.dp, borderBrush, CircleShape)
            )
        }
        PlayerBackgroundMode.SUBTLE_ART -> {
            Box(
                modifier = Modifier
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.verticalGradient(
                            0.0f to accent.copy(alpha = 0.90f),
                            0.55f to accent.copy(alpha = 0.45f),
                            1.0f to Color.Black
                        )
                    )
                    .border(1.dp, borderBrush, CircleShape)
            )
        }
        PlayerBackgroundMode.FOCUSED_ART -> {
            Box(
                modifier = Modifier
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.radialGradient(
                            0.0f to accent,
                            0.55f to accent.copy(alpha = 0.72f),
                            0.95f to Color.Black
                        )
                    )
                    .border(1.dp, borderBrush, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(9.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(Color.White.copy(alpha = 0.85f))
                )
            }
        }
    }
}

@Composable
fun ProgressRingStyleScreen(
    selected: ProgressRingStyle,
    onSelect: (ProgressRingStyle) -> Unit
) {
    val columnState = rememberResponsiveColumnState()
    val accent = WristTunesPalette.Primary
    ScreenScaffold(scrollState = columnState) {
        ScalingLazyColumn(columnState = columnState) {
            item {
                ResponsiveListHeader(contentPadding = ListHeaderDefaults.firstItemPadding()) {
                    Text("Progress Ring", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            items(ProgressRingStyle.entries, key = { it.name }) { style ->
                ToggleChip(
                    checked = selected == style,
                    onCheckedChange = { onSelect(style) },
                    modifier = Modifier.fillMaxWidth(),
                    label = {
                        Text(
                            text = style.label,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    secondaryLabel = {
                        Text(
                            text = style.subtitle,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    appIcon = {
                        ProgressRingSwatch(style = style, accent = accent)
                    },
                    toggleControl = { RadioButton(selected = selected == style) },
                    colors = ToggleChipDefaults.toggleChipColors()
                )
            }
        }
    }
}

@Composable
private fun ProgressRingSwatch(
    style: ProgressRingStyle,
    accent: Color
) {
    val wavePath = remember { Path() }
    Canvas(modifier = Modifier.size(20.dp)) {
        val strokeWidth = if (style == ProgressRingStyle.MINIMAL_RING) 3.dp.toPx() else 2.2.dp.toPx()
        val inset = 2.5.dp.toPx()
        val diameter = (size.minDimension - inset * 2f).coerceAtLeast(1f)
        val radius = diameter / 2f
        val cx = size.width / 2f
        val cy = size.height / 2f
        val topLeft = Offset(cx - radius, cy - radius)
        val arcSize = Size(diameter, diameter)
        val trackColor = Color.White.copy(alpha = 0.28f)

        drawArc(
            color = trackColor,
            startAngle = 0f,
            sweepAngle = 360f,
            useCenter = false,
            topLeft = topLeft,
            size = arcSize,
            style = Stroke(width = strokeWidth)
        )

        val sweep = 215f
        if (style == ProgressRingStyle.WAVE_RING) {
            val amp = 1.2.dp.toPx()
            val waveStroke = 1.9.dp.toPx()
            wavePath.reset()
            var deg = 0f
            var first = true
            while (deg <= sweep - 12f) {
                val theta = (-90.0 + deg) * PI / 180.0
                val wave = sin((deg / 360.0) * 2.0 * PI * 8.0)
                val r = radius + (amp * wave).toFloat()
                val px = cx + (r * cos(theta)).toFloat()
                val py = cy + (r * sin(theta)).toFloat()
                if (first) {
                    wavePath.moveTo(px, py)
                    first = false
                } else {
                    wavePath.lineTo(px, py)
                }
                deg += 6f
            }
            drawPath(
                path = wavePath,
                color = accent,
                style = Stroke(width = waveStroke, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
        } else {
            drawArc(
                color = accent,
                startAngle = -90f,
                sweepAngle = sweep,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
            )
        }

        val angle = (-90.0 + sweep) * PI / 180.0
        val cosA = cos(angle).toFloat()
        val sinA = sin(angle).toFloat()
        when (style) {
            ProgressRingStyle.CLASSIC_DOT -> {
                drawCircle(
                    color = Color.White,
                    radius = 2.4.dp.toPx(),
                    center = Offset(cx + radius * cosA, cy + radius * sinA)
                )
            }
            ProgressRingStyle.CLASSIC_FLAT, ProgressRingStyle.WAVE_RING -> {
                val halfLen = 2.8.dp.toPx()
                drawLine(
                    color = Color.White,
                    start = Offset(cx + (radius - halfLen) * cosA, cy + (radius - halfLen) * sinA),
                    end = Offset(cx + (radius + halfLen) * cosA, cy + (radius + halfLen) * sinA),
                    strokeWidth = 1.8.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }
            ProgressRingStyle.MINIMAL_RING -> Unit
        }
    }
}

@Composable
fun RatingControlModeScreen(
    selected: RatingControlMode,
    onSelect: (RatingControlMode) -> Unit
) {
    val columnState = rememberResponsiveColumnState()
    ScreenScaffold(scrollState = columnState) {
        ScalingLazyColumn(columnState = columnState) {
            item {
                ResponsiveListHeader(contentPadding = ListHeaderDefaults.firstItemPadding()) {
                    Text("Rating Control", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            items(RatingControlMode.entries, key = { it.name }) { mode ->
                ToggleChip(
                    checked = selected == mode,
                    onCheckedChange = { onSelect(mode) },
                    modifier = Modifier.fillMaxWidth(),
                    label = {
                        Text(
                            text = mode.label,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    secondaryLabel = {
                        Text(
                            text = mode.subtitle,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    toggleControl = { RadioButton(selected = selected == mode) },
                    colors = ToggleChipDefaults.toggleChipColors()
                )
            }
        }
    }
}

@Composable
fun MusicLibraryPickerScreen(
    state: UiLoadState<List<LibrarySection>>,
    activeSectionId: String,
    onRetry: () -> Unit,
    onSelect: (LibrarySection) -> Unit
) {
    val columnState = rememberResponsiveColumnState()
    ScreenScaffold(scrollState = columnState) {
        ScalingLazyColumn(columnState = columnState) {
            item {
                ResponsiveListHeader(contentPadding = ListHeaderDefaults.firstItemPadding()) {
                    Text("Music Library")
                }
            }
            when (state) {
                UiLoadState.Idle, UiLoadState.Loading -> item { LoadingStateItem("Loading libraries…") }
                is UiLoadState.Error -> item {
                    ErrorStateItem(
                        message = state.message,
                        actionLabel = "Retry",
                        onAction = onRetry
                    )
                }
                is UiLoadState.Loaded -> {
                    if (state.data.isEmpty()) {
                        item { EmptyStateItem("No music libraries found.") }
                    } else {
                        items(state.data, key = { it.id }) { section ->
                            val isSelected = section.id == activeSectionId
                            ToggleChip(
                                checked = isSelected,
                                onCheckedChange = { onSelect(section) },
                                modifier = Modifier.fillMaxWidth(),
                                label = {
                                    Text(
                                        text = section.title,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                secondaryLabel = if (isSelected) {
                                    { Text("Active", maxLines = 1) }
                                } else {
                                    null
                                },
                                toggleControl = { RadioButton(selected = isSelected) },
                                colors = ToggleChipDefaults.toggleChipColors()
                            )
                        }
                    }
                }
            }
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
