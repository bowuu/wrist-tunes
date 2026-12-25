package io.github.wristtunes.ui.screens

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.CellTower
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material.Button
import androidx.wear.compose.material.ButtonDefaults
import androidx.wear.compose.material.Chip
import androidx.wear.compose.material.ChipDefaults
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
import io.github.wristtunes.R
import io.github.wristtunes.data.model.AppSettings
import io.github.wristtunes.data.model.DownloadQuality
import io.github.wristtunes.data.model.StreamQuality
import io.github.wristtunes.ui.theme.WristTunesPalette

@Composable
fun SettingsScreen(
    settings: AppSettings,
    onToggleStreamQuality: () -> Unit,
    onToggleDownloadQuality: () -> Unit,
    onToggleRequireBluetooth: () -> Unit,
    onOpenServers: () -> Unit,
    onOpenAuth: () -> Unit,
    onOpenManual: () -> Unit,
    onRefreshLibrary: () -> Unit,
    onOpenAbout: () -> Unit,
    onLogout: () -> Unit
) {
    val columnState = rememberResponsiveColumnState()
    var confirmLogout by remember { mutableStateOf(false) }

    ScreenScaffold(scrollState = columnState) {
        ScalingLazyColumn(columnState = columnState) {
            item {
                ResponsiveListHeader(contentPadding = ListHeaderDefaults.firstItemPadding()) {
                    Text("Settings")
                }
            }

            item {
                ToggleChip(
                    checked = settings.streamQuality == StreamQuality.LTE_128,
                    onCheckedChange = { onToggleStreamQuality() },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Stream Quality", maxLines = 1) },
                    secondaryLabel = { Text(settings.streamQuality.label, maxLines = 1) },
                    appIcon = { Icon(Icons.Rounded.CellTower, contentDescription = null) },
                    toggleControl = {
                        Switch(checked = settings.streamQuality == StreamQuality.LTE_128)
                    },
                    colors = ToggleChipDefaults.toggleChipColors()
                )
            }

            item {
                ToggleChip(
                    checked = settings.downloadQuality == DownloadQuality.DATA_SAVER_128,
                    onCheckedChange = { onToggleDownloadQuality() },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Download Quality", maxLines = 1) },
                    secondaryLabel = { Text(settings.downloadQuality.label, maxLines = 1) },
                    appIcon = { Icon(Icons.Rounded.Download, contentDescription = null) },
                    toggleControl = {
                        Switch(checked = settings.downloadQuality == DownloadQuality.DATA_SAVER_128)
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
