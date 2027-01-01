package io.github.wristtunes.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.FilledTonalButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text
import io.github.wristtunes.BuildConfig
import io.github.wristtunes.data.api.EndpointHealth
import io.github.wristtunes.data.model.AppSettings
import io.github.wristtunes.data.network.DataUsageSnapshot
import io.github.wristtunes.data.network.NetworkTransport
import io.github.wristtunes.playback.AudioOffloadRuntimeState
import io.github.wristtunes.playback.DiagnosticEvent
import io.github.wristtunes.playback.WalkLogExportFormatter
import io.github.wristtunes.playback.WalkLogExportServer
import io.github.wristtunes.ui.theme.WristTunesPalette
import io.github.wristtunes.ui.util.QrCodeBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicReference

private enum class WalkLogExportStatus {
    STARTING,
    SERVING,
    NO_WIFI,
    EXPIRED,
    ERROR
}

@Composable
fun WalkLogExportScreen(
    activeTransport: NetworkTransport,
    endpointHealth: EndpointHealth,
    settings: AppSettings,
    audioOffloadRuntimeState: AudioOffloadRuntimeState,
    dataUsage: DataUsageSnapshot,
    pendingScrobbleCount: Int,
    pendingRatingCount: Int,
    streamCacheBytes: Long,
    recentEvents: List<DiagnosticEvent>,
    onClose: () -> Unit
) {
    val context = LocalContext.current.applicationContext
    val view = LocalView.current
    val isAmbient = rememberIsAmbient()
    val scrollState = rememberScrollState()
    val uiScope = rememberCoroutineScope()

    val serverRef = remember { AtomicReference<WalkLogExportServer?>(null) }
    var status by remember { mutableStateOf(WalkLogExportStatus.STARTING) }
    var exportUrl by remember { mutableStateOf<String?>(null) }
    var restartToken by remember { mutableIntStateOf(0) }

    val latestEndpointHealth by rememberUpdatedState(endpointHealth)
    val latestSettings by rememberUpdatedState(settings)
    val latestOffloadState by rememberUpdatedState(audioOffloadRuntimeState)
    val latestDataUsage by rememberUpdatedState(dataUsage)
    val latestPendingScrobbles by rememberUpdatedState(pendingScrobbleCount)
    val latestPendingRatings by rememberUpdatedState(pendingRatingCount)
    val latestCacheBytes by rememberUpdatedState(streamCacheBytes)
    val latestEvents by rememberUpdatedState(recentEvents)

    val isWifiActive = activeTransport == NetworkTransport.WIFI

    LaunchedEffect(isWifiActive, restartToken) {
        serverRef.getAndSet(null)?.close()
        exportUrl = null
        if (!isWifiActive) {
            status = WalkLogExportStatus.NO_WIFI
            return@LaunchedEffect
        }
        status = WalkLogExportStatus.STARTING

        val payload = WalkLogExportFormatter.formatWalkLogExport(
            versionName = BuildConfig.VERSION_NAME,
            versionCode = BuildConfig.VERSION_CODE,
            exportedAtMs = System.currentTimeMillis(),
            activeTransport = activeTransport,
            endpointHealth = latestEndpointHealth,
            streamQualityLabel = latestSettings.streamQuality.label,
            audioOffloadSettingEnabled = latestSettings.audioOffloadEnabled,
            audioOffloadRuntimeState = latestOffloadState,
            dataUsage = latestDataUsage,
            streamCacheBytes = latestCacheBytes,
            pendingScrobbleCount = latestPendingScrobbles,
            pendingRatingCount = latestPendingRatings,
            chronologicalEvents = latestEvents.asReversed()
        )

        val started = withContext(Dispatchers.IO) {
            val wifiIp = WalkLogExportServer.findPrivateWifiIpv4(context)
                ?: return@withContext null
            runCatching {
                WalkLogExportServer(
                    bindAddress = wifiIp,
                    payload = payload,
                    onExpired = {
                        uiScope.launch {
                            serverRef.set(null)
                            exportUrl = null
                            status = WalkLogExportStatus.EXPIRED
                        }
                    }
                )
            }.getOrNull()
        }

        if (started == null) {
            val hasWifiIp = withContext(Dispatchers.IO) {
                WalkLogExportServer.findPrivateWifiIpv4(context) != null
            }
            status = if (hasWifiIp) WalkLogExportStatus.ERROR else WalkLogExportStatus.NO_WIFI
        } else {
            val previous = serverRef.getAndSet(started)
            previous?.close()
            exportUrl = started.url
            status = WalkLogExportStatus.SERVING
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            serverRef.getAndSet(null)?.close()
        }
    }

    val qrBitmap = remember(exportUrl) {
        exportUrl?.let { url ->
            runCatching { QrCodeBitmap.renderBitmap(url).asImageBitmap() }.getOrNull()
        }
    }

    ScreenScaffold(scrollState = scrollState) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scrollState)
                .padding(start = 16.dp, end = 16.dp, top = 22.dp, bottom = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            when (status) {
                WalkLogExportStatus.STARTING -> {
                    Spacer(modifier = Modifier.height(24.dp))
                    if (!isAmbient) {
                        SmallIndeterminateSpinner(modifier = Modifier.size(22.dp))
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Starting Wi-Fi link…",
                        style = MaterialTheme.typography.bodySmall,
                        color = WristTunesPalette.OnSurfaceMuted,
                        textAlign = TextAlign.Center,
                        maxLines = 2
                    )
                }

                WalkLogExportStatus.SERVING -> {
                    val currentUrl = exportUrl.orEmpty()
                    if (qrBitmap != null) {
                        Box(
                            modifier = Modifier
                                .size(108.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color.White)
                                .padding(6.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Image(
                                bitmap = qrBitmap,
                                contentDescription = "Walk log QR code",
                                filterQuality = FilterQuality.None,
                                contentScale = ContentScale.FillBounds,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                    }
                    Text(
                        text = "Scan on same Wi-Fi",
                        style = MaterialTheme.typography.labelSmall,
                        color = WristTunesPalette.OnSurface,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = currentUrl,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 9.sp,
                        lineHeight = 11.sp,
                        color = WristTunesPalette.OnSurfaceMuted,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    FilledTonalButton(
                        onClick = {
                            performWatchHaptic(view, isAmbient)
                            serverRef.getAndSet(null)?.close()
                            onClose()
                        },
                        label = {
                            Text(
                                text = "Stop & Close",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        modifier = Modifier.fillMaxWidth(0.84f)
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Auto-stops after 3 min",
                        style = MaterialTheme.typography.bodyExtraSmall,
                        color = WristTunesPalette.OnSurfaceMuted,
                        textAlign = TextAlign.Center,
                        maxLines = 1
                    )
                }

                WalkLogExportStatus.NO_WIFI -> {
                    Icon(
                        imageVector = Icons.Rounded.WifiOff,
                        contentDescription = null,
                        tint = WristTunesPalette.OnSurfaceMuted,
                        modifier = Modifier.size(28.dp)
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Connect to Wi-Fi",
                        style = MaterialTheme.typography.titleSmall,
                        color = WristTunesPalette.OnSurface,
                        textAlign = TextAlign.Center,
                        maxLines = 1
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Join the same Wi-Fi as your phone to export.",
                        style = MaterialTheme.typography.bodyExtraSmall,
                        color = WristTunesPalette.OnSurfaceMuted,
                        textAlign = TextAlign.Center,
                        maxLines = 2
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    FilledTonalButton(
                        onClick = {
                            performWatchHaptic(view, isAmbient)
                            onClose()
                        },
                        label = { Text("Close", maxLines = 1) },
                        modifier = Modifier.fillMaxWidth(0.75f)
                    )
                }

                WalkLogExportStatus.EXPIRED -> {
                    Text(
                        text = "Link expired",
                        style = MaterialTheme.typography.titleSmall,
                        color = WristTunesPalette.OnSurface,
                        textAlign = TextAlign.Center,
                        maxLines = 1
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Button(
                        onClick = {
                            performWatchHaptic(view, isAmbient)
                            restartToken++
                        },
                        label = { Text("Restart", maxLines = 1) },
                        modifier = Modifier.fillMaxWidth(0.75f)
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    FilledTonalButton(
                        onClick = {
                            performWatchHaptic(view, isAmbient)
                            onClose()
                        },
                        label = { Text("Close", maxLines = 1) },
                        modifier = Modifier.fillMaxWidth(0.75f)
                    )
                }

                WalkLogExportStatus.ERROR -> {
                    Text(
                        text = "Couldn't start link",
                        style = MaterialTheme.typography.titleSmall,
                        color = WristTunesPalette.Error,
                        textAlign = TextAlign.Center,
                        maxLines = 2
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    FilledTonalButton(
                        onClick = {
                            performWatchHaptic(view, isAmbient)
                            onClose()
                        },
                        label = { Text("Close", maxLines = 1) },
                        modifier = Modifier.fillMaxWidth(0.75f)
                    )
                }
            }
        }
    }
}
