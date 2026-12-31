package io.github.wristtunes.ui.screens

import android.app.Activity
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberOverscrollEffect
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.KeyboardActionHandler
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.Button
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
import io.github.wristtunes.data.api.MediaUrlBuilder
import io.github.wristtunes.data.model.AppSettings
import io.github.wristtunes.data.model.SavedServer
import io.github.wristtunes.data.model.SavedServerConnection
import io.github.wristtunes.ui.state.AuthUiState
import io.github.wristtunes.ui.theme.WristTunesPalette

@Composable
fun PinAuthScreen(
    authState: AuthUiState,
    onRequestPin: () -> Unit,
    onCancelPin: () -> Unit,
    onPausePin: () -> Unit = {},
    onResumePin: () -> Unit = {},
    onOpenManual: () -> Unit,
    onOpenDownloaded: () -> Unit,
    onLinked: () -> Unit,
    onNeedsServerPick: () -> Unit
) {
    val listState = rememberTransformingLazyColumnState()
    val transformationSpec = rememberTransformationSpec()
    val overscrollEffect = rememberOverscrollEffect()
    val context = LocalContext.current

    LaunchedEffect(Unit) {
        if (authState is AuthUiState.Idle) {
            onRequestPin()
        }
    }

    // Halt 2.5s PIN network polling while the watch screen sleeps without wiping the displayed code.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        onPausePin()
    }
    LifecycleEventEffect(Lifecycle.Event.ON_START) {
        onResumePin()
    }

    DisposableEffect(Unit) {
        onDispose {
            if ((context as? Activity)?.isChangingConfigurations != true) {
                onCancelPin()
            }
        }
    }

    LaunchedEffect(authState) {
        when (authState) {
            AuthUiState.Linked -> onLinked()
            AuthUiState.NeedsServerSelection -> onNeedsServerPick()
            else -> Unit
        }
    }

    val showRetryEdge = authState is AuthUiState.WaitingForLink || authState is AuthUiState.Error

    ScreenScaffold(
        scrollState = listState,
        overscrollEffect = overscrollEffect,
        edgeButton = if (showRetryEdge) {
            {
                EdgeButton(
                    onClick = onRequestPin,
                    buttonSize = EdgeButtonSize.Medium
                ) {
                    Text(
                        text = if (authState is AuthUiState.Error) "Retry" else "New Code",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        } else {
            {}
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
                    Text("Link Account", maxLines = 1)
                }
            }

            when (authState) {
                AuthUiState.Idle, AuthUiState.RequestingPin -> {
                    item(key = "requesting") { LoadingStateItem("Getting 4-char code...") }
                }

                is AuthUiState.WaitingForLink -> {
                    item(key = "pin_card") {
                        Column(
                            modifier = Modifier.m3ContentModifier(this, transformationSpec, 4.dp)
                                .padding(vertical = 4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = "Link at plex.tv/link",
                                style = MaterialTheme.typography.bodySmall,
                                color = WristTunesPalette.OnSurfaceMuted,
                                textAlign = TextAlign.Center
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Box(
                                modifier = Modifier
                                    .background(
                                        WristTunesPalette.SurfaceElevated,
                                        RoundedCornerShape(16.dp)
                                    )
                                    .border(
                                        1.5.dp,
                                        WristTunesPalette.Primary,
                                        RoundedCornerShape(16.dp)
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
                                colors = ProgressIndicatorDefaults.colors(
                                    indicatorColor = WristTunesPalette.Primary,
                                    trackColor = WristTunesPalette.Surface
                                ),
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }

                AuthUiState.DiscoveringServers -> {
                    item(key = "discovering") { LoadingStateItem("Probing servers...") }
                }

                AuthUiState.Linked -> {
                    item(key = "linked") { LoadingStateItem("Connected!") }
                }

                AuthUiState.NeedsServerSelection -> {
                    item(key = "choose") { LoadingStateItem("Choose a server...") }
                }

                is AuthUiState.Error -> {
                    item(key = "error") {
                        ErrorStateItem(
                            message = authState.message,
                            actionLabel = "Try Again",
                            onAction = onRequestPin
                        )
                    }
                }
            }

            item(key = "manual") {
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
                            text = "URL & token",
                            style = ListRowMetrics.SubtitleStyle,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    icon = {
                        Box(modifier = Modifier.size(ListRowMetrics.MenuIconBoxSize), contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Key,
                                contentDescription = null,
                                modifier = Modifier.size(ListRowMetrics.MenuIconSize)
                            )
                        }
                    },
                    transformation = SurfaceTransformation(transformationSpec),
                    modifier = Modifier.m3ItemModifier(this, transformationSpec, ButtonDefaults.minimumVerticalListContentPadding)
                )
            }

            item(key = "downloaded") {
                FilledTonalButton(
                    onClick = onOpenDownloaded,
                    label = {
                        Text(
                            text = "Downloaded",
                            style = ListRowMetrics.TitleStyle,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    icon = {
                        Box(modifier = Modifier.size(ListRowMetrics.MenuIconBoxSize), contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.DownloadDone,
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
fun ManualServerScreen(
    initialUrl: String,
    isBusy: Boolean,
    errorMessage: String?,
    onSave: (url: String, token: String) -> Unit
) {
    val listState = rememberTransformingLazyColumnState()
    val transformationSpec = rememberTransformationSpec()
    val overscrollEffect = rememberOverscrollEffect()
    val urlState = rememberTextFieldState(initialText = initialUrl.ifBlank { "http://192.168.1." })
    val tokenState = rememberTextFieldState(initialText = "")
    val tokenFocusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current

    ScreenScaffold(
        scrollState = listState,
        overscrollEffect = overscrollEffect,
        edgeButton = {
            EdgeButton(
                onClick = {
                    keyboardController?.hide()
                    focusManager.clearFocus()
                    onSave(urlState.text.toString(), tokenState.text.toString())
                },
                enabled = !isBusy,
                buttonSize = EdgeButtonSize.Medium
            ) {
                if (isBusy) {
                    CircularProgressIndicator(
                        colors = ProgressIndicatorDefaults.colors(
                            indicatorColor = WristTunesPalette.OnPrimary,
                            trackColor = WristTunesPalette.OnPrimary.copy(alpha = 0.25f)
                        ),
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                }
                Text(
                    text = if (isBusy) "Testing…" else "Connect",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    ) { contentPadding ->
        TransformingLazyColumn(
            state = listState,
            contentPadding = contentPadding,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            item(key = "hdr") {
                ListHeader(
                    transformation = SurfaceTransformation(transformationSpec),
                    modifier = Modifier.m3ItemModifier(this, transformationSpec, ListHeaderDefaults.minimumTopListContentPadding)
                ) {
                    Text("Manual Server", maxLines = 1)
                }
            }

            item(key = "url_field") {
                Column(modifier = Modifier.m3ContentModifier(this, transformationSpec, 2.dp)) {
                    Text(
                        text = "Server URL",
                        style = MaterialTheme.typography.labelSmall,
                        color = WristTunesPalette.OnSurfaceMuted,
                        modifier = Modifier.padding(start = 8.dp, bottom = 2.dp)
                    )
                    WatchInputBox(
                        state = urlState,
                        placeholder = "http://host:32400",
                        keyboardOptions = KeyboardOptions(
                            capitalization = KeyboardCapitalization.None,
                            keyboardType = KeyboardType.Uri,
                            autoCorrectEnabled = false,
                            imeAction = ImeAction.Next
                        ),
                        onKeyboardAction = {
                            try {
                                tokenFocusRequester.requestFocus()
                            } catch (_: IllegalStateException) {
                                // Target field not attached yet.
                            }
                        }
                    )
                }
            }

            item(key = "token_field") {
                Column(modifier = Modifier.m3ContentModifier(this, transformationSpec, 2.dp)) {
                    Text(
                        text = "Access Token",
                        style = MaterialTheme.typography.labelSmall,
                        color = WristTunesPalette.OnSurfaceMuted,
                        modifier = Modifier.padding(start = 8.dp, bottom = 2.dp)
                    )
                    WatchInputBox(
                        state = tokenState,
                        placeholder = "Paste server token",
                        focusRequester = tokenFocusRequester,
                        keyboardOptions = KeyboardOptions(
                            capitalization = KeyboardCapitalization.None,
                            keyboardType = KeyboardType.Password,
                            autoCorrectEnabled = false,
                            imeAction = ImeAction.Done
                        ),
                        onKeyboardAction = {
                            keyboardController?.hide()
                            focusManager.clearFocus()
                            if (!isBusy) {
                                onSave(urlState.text.toString(), tokenState.text.toString())
                            }
                        }
                    )
                }
            }

            if (!errorMessage.isNullOrBlank()) {
                item(key = "error_msg") {
                    Text(
                        text = errorMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = WristTunesPalette.Error,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.m3ContentModifier(this, transformationSpec, 2.dp)
                            .padding(horizontal = 8.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun WatchInputBox(
    state: TextFieldState,
    placeholder: String,
    focusRequester: FocusRequester? = null,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    onKeyboardAction: KeyboardActionHandler? = null
) {
    BasicTextField(
        state = state,
        lineLimits = TextFieldLineLimits.SingleLine,
        keyboardOptions = keyboardOptions,
        onKeyboardAction = onKeyboardAction,
        cursorBrush = SolidColor(WristTunesPalette.Primary),
        textStyle = TextStyle(
            color = WristTunesPalette.OnSurface,
            fontSize = 12.sp
        ),
        modifier = Modifier
            .fillMaxWidth()
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier),
        decorator = { innerTextField ->
            Box(
                contentAlignment = Alignment.CenterStart,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .background(WristTunesPalette.SurfaceElevated, RoundedCornerShape(14.dp))
                    .border(
                        1.dp,
                        WristTunesPalette.OnSurfaceMuted.copy(alpha = 0.4f),
                        RoundedCornerShape(14.dp)
                    )
                    .padding(horizontal = 12.dp, vertical = 12.dp)
            ) {
                if (state.text.isEmpty()) {
                    Text(
                        text = placeholder,
                        style = MaterialTheme.typography.bodySmall,
                        color = WristTunesPalette.OnSurfaceMuted
                    )
                }
                innerTextField()
            }
        }
    )
}

@Composable
fun ServerPickerScreen(
    settings: AppSettings,
    isScanning: Boolean,
    onSelectConnection: (SavedServer, SavedServerConnection) -> Unit,
    onRescan: () -> Unit,
    onOpenManual: () -> Unit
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
                    Text("Servers", maxLines = 1)
                }
            }

            if (isScanning) {
                item(key = "scanning") { LoadingStateItem("Probing endpoints...") }
            }

            if (settings.savedServers.isEmpty()) {
                item(key = "empty") { EmptyStateItem("No discovered servers yet.") }
            } else {
                settings.savedServers.forEach { server ->
                    item(key = "hdr_${server.clientIdentifier}") {
                        Text(
                            text = server.name + if (server.owned) "" else " (Shared)",
                            style = MaterialTheme.typography.titleSmall,
                            color = WristTunesPalette.Primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.m3ContentModifier(this, transformationSpec, 2.dp)
                                .padding(top = 6.dp, bottom = 2.dp, start = 8.dp, end = 8.dp)
                        )
                    }
                    server.connections.forEachIndexed { idx, conn ->
                        val isActive = settings.activeServerId == server.clientIdentifier &&
                            MediaUrlBuilder.sameOrigin(settings.activeBaseUrl, conn.uri)
                        val kind = when {
                            conn.relay -> "Relay"
                            conn.local && conn.uri.startsWith("https://", true) -> "Local HTTPS"
                            conn.local -> "Local HTTP"
                            conn.uri.startsWith("https://", true) -> "Direct HTTPS"
                            else -> "Direct HTTP"
                        }
                        val status = if (conn.reachable) {
                            "$kind · ${conn.latencyMs}ms"
                        } else {
                            "$kind · Offline"
                        }
                        item(key = "conn_${server.clientIdentifier}_${idx}_${conn.uri}") {
                            val labelContent: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = {
                                Text(
                                    text = conn.uri.removePrefix("https://").removePrefix("http://"),
                                    style = ListRowMetrics.TitleStyle,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            val secondaryContent: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = {
                                Text(
                                    text = status,
                                    style = ListRowMetrics.SubtitleStyle,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            val iconContent: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit = {
                                Box(modifier = Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = if (isActive) Icons.Rounded.CheckCircle else Icons.Rounded.Dns,
                                        contentDescription = null,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                            }
                            if (isActive) {
                                Button(
                                    onClick = { onSelectConnection(server, conn) },
                                    label = labelContent,
                                    secondaryLabel = secondaryContent,
                                    icon = iconContent,
                                    transformation = SurfaceTransformation(transformationSpec),
                                    modifier = Modifier.m3ItemModifier(this, transformationSpec, ButtonDefaults.minimumVerticalListContentPadding)
                                )
                            } else {
                                FilledTonalButton(
                                    onClick = { onSelectConnection(server, conn) },
                                    label = labelContent,
                                    secondaryLabel = secondaryContent,
                                    icon = iconContent,
                                    transformation = SurfaceTransformation(transformationSpec),
                                    modifier = Modifier.m3ItemModifier(this, transformationSpec, ButtonDefaults.minimumVerticalListContentPadding)
                                )
                            }
                        }
                    }
                }
            }

            item(key = "rescan") {
                FilledTonalButton(
                    onClick = onRescan,
                    enabled = !isScanning,
                    label = {
                        Text(
                            text = "Rescan Servers",
                            style = ListRowMetrics.TitleStyle,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    icon = {
                        Box(modifier = Modifier.size(ListRowMetrics.MenuIconBoxSize), contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = null,
                                modifier = Modifier.size(ListRowMetrics.MenuIconSize)
                            )
                        }
                    },
                    transformation = SurfaceTransformation(transformationSpec),
                    modifier = Modifier.m3ItemModifier(this, transformationSpec, ButtonDefaults.minimumVerticalListContentPadding)
                )
            }

            item(key = "manual") {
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
                    icon = {
                        Box(modifier = Modifier.size(ListRowMetrics.MenuIconBoxSize), contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Key,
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
