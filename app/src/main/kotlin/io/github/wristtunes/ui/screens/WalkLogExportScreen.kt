package io.github.wristtunes.ui.screens

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.WindowManager
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import androidx.wear.compose.foundation.rotary.RotaryScrollableDefaults
import androidx.wear.compose.foundation.rotary.rotaryScrollable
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
import io.github.wristtunes.data.network.WifiIpv4Lease
import io.github.wristtunes.data.network.WifiNetworkBinder
import io.github.wristtunes.playback.ActiveStreamInfo
import io.github.wristtunes.playback.AudioOffloadRuntimeState
import io.github.wristtunes.playback.DiagnosticEvent
import io.github.wristtunes.playback.WalkLogExportFormatter
import io.github.wristtunes.playback.WalkLogExportServer
import io.github.wristtunes.ui.theme.WristTunesPalette
import io.github.wristtunes.ui.util.QrCodeBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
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
    activeStream: ActiveStreamInfo? = null,
    onClose: () -> Unit
) {
    val hostContext = LocalContext.current
    val context = hostContext.applicationContext
    val activity = remember(hostContext) { hostContext.findActivity() }
    val view = LocalView.current
    val lifecycleState by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val isAmbient = rememberIsAmbient()
    val isCompactRound = LocalConfiguration.current.screenWidthDp < 200
    val uiScope = rememberCoroutineScope()

    val serverRef = remember { AtomicReference<WalkLogExportServer?>(null) }
    val wifiLeaseRef = remember { AtomicReference<WifiIpv4Lease?>(null) }
    val wifiBinder = remember(context) { WifiNetworkBinder(context) }
    var status by remember { mutableStateOf(WalkLogExportStatus.STARTING) }
    var exportUrl by remember { mutableStateOf<String?>(null) }
    var restartToken by remember { mutableIntStateOf(0) }
    val scrollState = rememberScrollState()
    val focusRequester = remember { FocusRequester() }

    val latestActiveTransport by rememberUpdatedState(activeTransport)
    val latestEndpointHealth by rememberUpdatedState(endpointHealth)
    val latestSettings by rememberUpdatedState(settings)
    val latestOffloadState by rememberUpdatedState(audioOffloadRuntimeState)
    val latestDataUsage by rememberUpdatedState(dataUsage)
    val latestPendingScrobbles by rememberUpdatedState(pendingScrobbleCount)
    val latestPendingRatings by rememberUpdatedState(pendingRatingCount)
    val latestCacheBytes by rememberUpdatedState(streamCacheBytes)
    val latestEvents by rememberUpdatedState(recentEvents)
    val latestActiveStream by rememberUpdatedState(activeStream)

    fun releaseSessionResources() {
        serverRef.getAndSet(null)?.close()
        wifiLeaseRef.getAndSet(null)?.release()
    }

    // Keyed strictly on restartToken (not activeTransport) so Wear OS switching default network
    // from BT-proxy to Wi-Fi after requestNetwork wakes the radio never restarts the HTTP server
    // or rotates the QR URL mid-scan.
    LaunchedEffect(restartToken) {
        releaseSessionResources()
        exportUrl = null
        status = WalkLogExportStatus.STARTING
        scrollState.scrollTo(0)

        val acquiredLease = wifiBinder.acquireLocalWifiIpv4(
            timeoutMs = WifiNetworkBinder.DEFAULT_LOCAL_WIFI_TIMEOUT_MS
        )
        if (acquiredLease == null) {
            status = WalkLogExportStatus.NO_WIFI
            return@LaunchedEffect
        }
        wifiLeaseRef.getAndSet(acquiredLease)?.release()

        val exportedAtMs = System.currentTimeMillis()
        val payload = WalkLogExportFormatter.formatWalkLogExport(
            versionName = BuildConfig.VERSION_NAME,
            versionCode = BuildConfig.VERSION_CODE,
            exportedAtMs = exportedAtMs,
            activeTransport = latestActiveTransport,
            endpointHealth = latestEndpointHealth,
            streamQualityLabel = latestSettings.streamQuality.label,
            audioOffloadSettingEnabled = latestSettings.audioOffloadEnabled,
            audioOffloadRuntimeState = latestOffloadState,
            dataUsage = latestDataUsage,
            streamCacheBytes = latestCacheBytes,
            pendingScrobbleCount = latestPendingScrobbles,
            pendingRatingCount = latestPendingRatings,
            chronologicalEvents = latestEvents.asReversed(),
            activeStream = latestActiveStream
        )

        val started = withContext(Dispatchers.IO) {
            runCatching {
                WalkLogExportServer(
                    bindAddress = acquiredLease.address,
                    payload = payload,
                    exportedAtMs = exportedAtMs,
                    onExpired = {
                        uiScope.launch {
                            releaseSessionResources()
                            exportUrl = null
                            status = WalkLogExportStatus.EXPIRED
                        }
                    }
                )
            }.getOrNull()
        }

        if (started == null) {
            releaseSessionResources()
            status = WalkLogExportStatus.ERROR
        } else if (!isActive) {
            started.close()
            releaseSessionResources()
        } else {
            serverRef.getAndSet(started)?.close()
            exportUrl = started.url
            status = WalkLogExportStatus.SERVING
        }
    }

    LaunchedEffect(status) {
        try {
            focusRequester.requestFocus()
        } catch (_: IllegalStateException) {
            // Focus target not attached yet.
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            releaseSessionResources()
        }
    }

    val qrBitmap = remember(exportUrl) {
        exportUrl?.let { url ->
            runCatching { QrCodeBitmap.renderBitmap(url).asImageBitmap() }.getOrNull()
        }
    }

    val keepScreenOn = status == WalkLogExportStatus.SERVING &&
        qrBitmap != null &&
        lifecycleState.isAtLeast(Lifecycle.State.RESUMED)
    DisposableEffect(activity, view, keepScreenOn) {
        val window = activity?.window
        if (keepScreenOn) {
            window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            view.keepScreenOn = false
        }
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            view.keepScreenOn = false
        }
    }

    val qrCardSize = if (isCompactRound) 56.dp else 80.dp
    val qrInnerPadding = 3.dp
    val qrTopPadding = if (isCompactRound) 42.dp else 44.dp
    val qrBottomPadding = 20.dp
    val urlFontSize = if (isCompactRound) 8.sp else 9.5.sp
    val urlLineHeight = if (isCompactRound) 10.sp else 12.sp

    ScreenScaffold(scrollState = scrollState) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .rotaryScrollable(
                    behavior = RotaryScrollableDefaults.behavior(scrollState),
                    focusRequester = focusRequester
                )
                .focusRequester(focusRequester)
                .focusable()
                .verticalScroll(scrollState),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = if (status == WalkLogExportStatus.SERVING) {
                Arrangement.Top
            } else {
                Arrangement.Center
            }
        ) {
            when (status) {
                WalkLogExportStatus.STARTING -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        if (!isAmbient) {
                            SmallIndeterminateSpinner(modifier = Modifier.size(22.dp))
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "Connecting to Wi-Fi…",
                            style = MaterialTheme.typography.bodySmall,
                            color = WristTunesPalette.OnSurfaceMuted,
                            textAlign = TextAlign.Center,
                            maxLines = 2
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        FilledTonalButton(
                            onClick = {
                                performWatchHaptic(view, isAmbient)
                                releaseSessionResources()
                                onClose()
                            },
                            label = {
                                Text(
                                    text = "Close",
                                    maxLines = 1,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            },
                            modifier = Modifier.fillMaxWidth(0.75f)
                        )
                    }
                }

                WalkLogExportStatus.SERVING -> {
                    val currentUrl = exportUrl.orEmpty()
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(
                                start = if (isCompactRound) 10.dp else 16.dp,
                                end = if (isCompactRound) 10.dp else 16.dp,
                                top = qrTopPadding,
                                bottom = qrBottomPadding
                            ),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        if (qrBitmap != null) {
                            Box(
                                modifier = Modifier
                                    .size(qrCardSize)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Color.White)
                                    .padding(qrInnerPadding),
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
                            Spacer(modifier = Modifier.height(4.dp))
                        }
                        Text(
                            text = if (isCompactRound) "Same Wi-Fi · 3 min" else "Scan on same Wi-Fi · 3 min",
                            style = MaterialTheme.typography.labelSmall,
                            color = WristTunesPalette.OnSurface,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(1.dp))
                        Text(
                            text = currentUrl,
                            fontFamily = FontFamily.Monospace,
                            fontSize = urlFontSize,
                            lineHeight = urlLineHeight,
                            color = WristTunesPalette.OnSurfaceMuted,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = if (isCompactRound) 4.dp else 6.dp)
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Button(
                            onClick = {
                                performWatchHaptic(view, isAmbient)
                                releaseSessionResources()
                                onClose()
                            },
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                            modifier = Modifier.heightIn(min = if (isCompactRound) 34.dp else 36.dp),
                            label = {
                                Text(
                                    text = "Stop & Close",
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis,
                                    textAlign = TextAlign.Center
                                )
                            }
                        )
                    }
                }

                WalkLogExportStatus.NO_WIFI -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.WifiOff,
                            contentDescription = null,
                            tint = WristTunesPalette.OnSurfaceMuted,
                            modifier = Modifier.size(26.dp)
                        )
                        Spacer(modifier = Modifier.height(6.dp))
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
                        Spacer(modifier = Modifier.height(8.dp))
                        Button(
                            onClick = {
                                performWatchHaptic(view, isAmbient)
                                restartToken++
                            },
                            label = {
                                Text(
                                    text = "Retry",
                                    maxLines = 1,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            },
                            modifier = Modifier.fillMaxWidth(0.75f)
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        FilledTonalButton(
                            onClick = {
                                performWatchHaptic(view, isAmbient)
                                releaseSessionResources()
                                onClose()
                            },
                            label = {
                                Text(
                                    text = "Close",
                                    maxLines = 1,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            },
                            modifier = Modifier.fillMaxWidth(0.75f)
                        )
                    }
                }

                WalkLogExportStatus.EXPIRED -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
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
                            label = {
                                Text(
                                    text = "Restart",
                                    maxLines = 1,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            },
                            modifier = Modifier.fillMaxWidth(0.75f)
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        FilledTonalButton(
                            onClick = {
                                performWatchHaptic(view, isAmbient)
                                releaseSessionResources()
                                onClose()
                            },
                            label = {
                                Text(
                                    text = "Close",
                                    maxLines = 1,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            },
                            modifier = Modifier.fillMaxWidth(0.75f)
                        )
                    }
                }

                WalkLogExportStatus.ERROR -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Text(
                            text = "Couldn't start link",
                            style = MaterialTheme.typography.titleSmall,
                            color = WristTunesPalette.Error,
                            textAlign = TextAlign.Center,
                            maxLines = 2
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Button(
                            onClick = {
                                performWatchHaptic(view, isAmbient)
                                restartToken++
                            },
                            label = {
                                Text(
                                    text = "Retry",
                                    maxLines = 1,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            },
                            modifier = Modifier.fillMaxWidth(0.75f)
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        FilledTonalButton(
                            onClick = {
                                performWatchHaptic(view, isAmbient)
                                releaseSessionResources()
                                onClose()
                            },
                            label = {
                                Text(
                                    text = "Close",
                                    maxLines = 1,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            },
                            modifier = Modifier.fillMaxWidth(0.75f)
                        )
                    }
                }
            }
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
