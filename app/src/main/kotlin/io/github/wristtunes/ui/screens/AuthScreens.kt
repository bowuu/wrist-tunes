package io.github.wristtunes.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.material.Chip
import androidx.wear.compose.material.ChipDefaults
import androidx.wear.compose.material.CircularProgressIndicator
import androidx.wear.compose.material.Icon
import androidx.wear.compose.material.MaterialTheme
import androidx.wear.compose.material.Text
import com.google.android.horologist.compose.layout.ScalingLazyColumn
import com.google.android.horologist.compose.layout.ScreenScaffold
import com.google.android.horologist.compose.layout.rememberResponsiveColumnState
import com.google.android.horologist.compose.material.ListHeaderDefaults
import com.google.android.horologist.compose.material.ResponsiveListHeader
import io.github.wristtunes.data.model.AppSettings
import io.github.wristtunes.data.model.SavedServer
import io.github.wristtunes.data.model.SavedServerConnection
import io.github.wristtunes.ui.state.AuthUiState
import io.github.wristtunes.ui.theme.WristTunesPalette

@Composable
fun PinAuthScreen(
    authState: AuthUiState,
    onRequestPin: () -> Unit,
    onOpenManual: () -> Unit,
    onOpenDownloaded: () -> Unit,
    onLinked: () -> Unit,
    onNeedsServerPick: () -> Unit
) {
    val columnState = rememberResponsiveColumnState()

    LaunchedEffect(Unit) {
        if (authState is AuthUiState.Idle) {
            onRequestPin()
        }
    }

    LaunchedEffect(authState) {
        when (authState) {
            AuthUiState.Linked -> onLinked()
            AuthUiState.NeedsServerSelection -> onNeedsServerPick()
            else -> Unit
        }
    }

    ScreenScaffold(scrollState = columnState) {
        ScalingLazyColumn(columnState = columnState) {
            item {
                ResponsiveListHeader(contentPadding = ListHeaderDefaults.firstItemPadding()) {
                    Text("Link Account")
                }
            }

            when (authState) {
                AuthUiState.Idle, AuthUiState.RequestingPin -> {
                    item { LoadingStateItem("Getting 4-char code...") }
                }

                is AuthUiState.WaitingForLink -> {
                    item {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = "Link at plex.tv/link",
                                style = MaterialTheme.typography.caption2,
                                color = WristTunesPalette.OnSurfaceMuted,
                                textAlign = TextAlign.Center
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Box(
                                modifier = Modifier
                                    .background(
                                        WristTunesPalette.SurfaceElevated,
                                        RoundedCornerShape(14.dp)
                                    )
                                    .border(
                                        1.5.dp,
                                        WristTunesPalette.Primary,
                                        RoundedCornerShape(14.dp)
                                    )
                                    .padding(horizontal = 20.dp, vertical = 10.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = authState.challenge.code,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 26.sp,
                                    letterSpacing = 4.sp,
                                    color = WristTunesPalette.Primary
                                )
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            CircularProgressIndicator(
                                indicatorColor = WristTunesPalette.Secondary,
                                trackColor = WristTunesPalette.Surface,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    item {
                        Chip(
                            onClick = onRequestPin,
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("New Code", maxLines = 1) },
                            icon = { Icon(Icons.Rounded.Refresh, contentDescription = null) },
                            colors = ChipDefaults.secondaryChipColors()
                        )
                    }
                }

                AuthUiState.DiscoveringServers -> {
                    item { LoadingStateItem("Probing servers...") }
                }

                AuthUiState.Linked -> {
                    item { LoadingStateItem("Connected!") }
                }

                AuthUiState.NeedsServerSelection -> {
                    item { LoadingStateItem("Choose a server...") }
                }

                is AuthUiState.Error -> {
                    item {
                        ErrorStateItem(
                            message = authState.message,
                            actionLabel = "Try Again",
                            onAction = onRequestPin
                        )
                    }
                }
            }

            item {
                Chip(
                    onClick = onOpenManual,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Manual Server", maxLines = 1) },
                    secondaryLabel = { Text("URL & token", maxLines = 1) },
                    icon = { Icon(Icons.Rounded.Key, contentDescription = null) },
                    colors = ChipDefaults.secondaryChipColors()
                )
            }

            item {
                Chip(
                    onClick = onOpenDownloaded,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Downloaded", maxLines = 1) },
                    icon = { Icon(Icons.Rounded.DownloadDone, contentDescription = null) },
                    colors = ChipDefaults.secondaryChipColors()
                )
            }
        }
    }
}

@Composable
fun ManualServerScreen(
    initialUrl: String,
    isBusy: Boolean,
    errorMessage: String?,
    onSave: (url: String, token: String) -> Unit
) {
    val columnState = rememberResponsiveColumnState()
    var urlText by remember { mutableStateOf(initialUrl.ifBlank { "http://192.168.1." }) }
    var tokenText by remember { mutableStateOf("") }

    ScreenScaffold(scrollState = columnState) {
        ScalingLazyColumn(columnState = columnState) {
            item {
                ResponsiveListHeader(contentPadding = ListHeaderDefaults.firstItemPadding()) {
                    Text("Manual Server")
                }
            }

            item {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "Server URL",
                        style = MaterialTheme.typography.caption2,
                        color = WristTunesPalette.OnSurfaceMuted,
                        modifier = Modifier.padding(start = 8.dp, bottom = 2.dp)
                    )
                    WatchInputBox(
                        value = urlText,
                        onValueChange = { urlText = it },
                        placeholder = "http://host:32400"
                    )
                }
            }

            item {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "Access Token",
                        style = MaterialTheme.typography.caption2,
                        color = WristTunesPalette.OnSurfaceMuted,
                        modifier = Modifier.padding(start = 8.dp, bottom = 2.dp)
                    )
                    WatchInputBox(
                        value = tokenText,
                        onValueChange = { tokenText = it },
                        placeholder = "Paste server token"
                    )
                }
            }

            if (!errorMessage.isNullOrBlank()) {
                item {
                    Text(
                        text = errorMessage,
                        style = MaterialTheme.typography.caption2,
                        color = WristTunesPalette.Error,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp)
                    )
                }
            }

            item {
                Chip(
                    onClick = { onSave(urlText, tokenText) },
                    enabled = !isBusy,
                    modifier = Modifier.fillMaxWidth(),
                    label = {
                        Text(if (isBusy) "Testing..." else "Test & Save", maxLines = 1)
                    },
                    icon = { Icon(Icons.Rounded.CheckCircle, contentDescription = null) },
                    colors = ChipDefaults.primaryChipColors()
                )
            }
        }
    }
}

@Composable
private fun WatchInputBox(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(WristTunesPalette.SurfaceElevated, RoundedCornerShape(12.dp))
            .border(1.dp, WristTunesPalette.OnSurfaceMuted.copy(alpha = 0.4f), RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        if (value.isEmpty()) {
            Text(
                text = placeholder,
                style = MaterialTheme.typography.caption2,
                color = WristTunesPalette.OnSurfaceMuted
            )
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            cursorBrush = SolidColor(WristTunesPalette.Primary),
            textStyle = TextStyle(
                color = WristTunesPalette.OnSurface,
                fontSize = 12.sp
            ),
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
fun ServerPickerScreen(
    settings: AppSettings,
    isScanning: Boolean,
    onSelectConnection: (SavedServer, SavedServerConnection) -> Unit,
    onRescan: () -> Unit,
    onOpenManual: () -> Unit
) {
    val columnState = rememberResponsiveColumnState()

    ScreenScaffold(scrollState = columnState) {
        ScalingLazyColumn(columnState = columnState) {
            item {
                ResponsiveListHeader(contentPadding = ListHeaderDefaults.firstItemPadding()) {
                    Text("Servers")
                }
            }

            if (isScanning) {
                item { LoadingStateItem("Probing endpoints...") }
            }

            if (settings.savedServers.isEmpty()) {
                item { EmptyStateItem("No discovered servers yet.") }
            } else {
                settings.savedServers.forEach { server ->
                    item {
                        Text(
                            text = server.name + if (server.owned) "" else " (Shared)",
                            style = MaterialTheme.typography.caption1,
                            color = WristTunesPalette.Primary,
                            modifier = Modifier.padding(top = 6.dp, bottom = 2.dp)
                        )
                    }
                    server.connections.forEach { conn ->
                        val isActive = settings.activeServerId == server.clientIdentifier &&
                            settings.activeBaseUrl.equals(conn.uri, ignoreCase = true)
                        val kind = when {
                            conn.relay -> "Relay"
                            conn.uri.startsWith("https://", true) -> "Direct HTTPS"
                            conn.local -> "Local HTTP"
                            else -> "Direct HTTP"
                        }
                        val status = if (conn.reachable) {
                            "$kind · ${conn.latencyMs}ms"
                        } else {
                            "$kind · Unreachable"
                        }
                        item {
                            Chip(
                                onClick = { onSelectConnection(server, conn) },
                                modifier = Modifier.fillMaxWidth(),
                                label = {
                                    Text(
                                        text = conn.uri.removePrefix("https://").removePrefix("http://"),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                secondaryLabel = {
                                    Text(text = status, maxLines = 1)
                                },
                                icon = {
                                    Icon(
                                        imageVector = if (isActive) Icons.Rounded.CheckCircle else Icons.Rounded.Dns,
                                        contentDescription = null,
                                        tint = if (isActive) WristTunesPalette.Primary else WristTunesPalette.OnSurfaceMuted
                                    )
                                },
                                colors = if (isActive) ChipDefaults.primaryChipColors() else ChipDefaults.secondaryChipColors()
                            )
                        }
                    }
                }
            }

            item {
                Chip(
                    onClick = onRescan,
                    enabled = !isScanning,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Re-scan Servers", maxLines = 1) },
                    icon = { Icon(Icons.Rounded.Refresh, contentDescription = null) },
                    colors = ChipDefaults.secondaryChipColors()
                )
            }

            item {
                Chip(
                    onClick = onOpenManual,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Manual Server", maxLines = 1) },
                    icon = { Icon(Icons.Rounded.Key, contentDescription = null) },
                    colors = ChipDefaults.secondaryChipColors()
                )
            }
        }
    }
}
