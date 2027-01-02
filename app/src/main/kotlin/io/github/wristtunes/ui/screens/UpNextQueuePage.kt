package io.github.wristtunes.ui.screens

import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.VerticalAlignBottom
import androidx.compose.material.icons.rounded.VerticalAlignTop
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.rotary.onPreRotaryScrollEvent
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import androidx.wear.compose.foundation.hierarchicalFocusGroup
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnState
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.FilledTonalButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.ListHeaderDefaults
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.SurfaceTransformation
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.lazy.rememberTransformationSpec
import io.github.wristtunes.playback.QueueItemUi
import io.github.wristtunes.playback.SleepTimerState
import io.github.wristtunes.ui.theme.WristTunesPalette
import io.github.wristtunes.ui.util.FormatUtils
import io.github.wristtunes.ui.util.QueueRotaryBooster
import io.github.wristtunes.ui.util.QueueScrollDirection
import io.github.wristtunes.ui.util.QueueScrollHelper
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.hypot

@Composable
internal fun UpNextQueuePage(
    queueItems: List<QueueItemUi>,
    currentQueueIndex: Int,
    downloadedKeys: Set<String>,
    isPageActive: Boolean = true,
    hasActiveOverlay: Boolean = false,
    isAmbient: Boolean = false,
    isLowBitAmbient: Boolean = false,
    onJumpToIndex: (Int) -> Unit,
    onRemoveIndex: ((Int) -> Unit)? = null,
    hasActiveItem: Boolean = false,
    shuffleEnabled: Boolean = false,
    repeatMode: Int = Player.REPEAT_MODE_OFF,
    isCurrentDownloaded: Boolean = false,
    sleepTimerStateFlow: StateFlow<SleepTimerState>? = null,
    onToggleShuffle: (() -> Unit)? = null,
    onCycleRepeat: (() -> Unit)? = null,
    onOpenSleepTimer: (() -> Unit)? = null,
    onDownloadCurrent: (() -> Unit)? = null
) {
    val listState = rememberTransformingLazyColumnState()
    val transformationSpec = rememberTransformationSpec()
    val scope = rememberCoroutineScope()
    val view = LocalView.current
    val isCompactRound = LocalConfiguration.current.screenWidthDp < 200
    val showQuickControls = onToggleShuffle != null &&
        onCycleRepeat != null &&
        onOpenSleepTimer != null &&
        onDownloadCurrent != null
    val headerItemsCount = if (showQuickControls) 2 else 1
    val quickScrollEnabled = queueItems.size >= QueueScrollHelper.QUICK_SCROLL_THRESHOLD
    val latestQueueSize by rememberUpdatedState(queueItems.size)
    val latestHeaderItemsCount by rememberUpdatedState(headerItemsCount)
    val scrubFractionState = remember { mutableFloatStateOf(0f) }
    var isScrubbing by remember { mutableStateOf(false) }
    var isRecentlyScrolling by remember { mutableStateOf(false) }
    var scrollDirection by remember { mutableStateOf(QueueScrollDirection.NONE) }
    var lastHapticBucket by remember { mutableIntStateOf(-1) }
    var lastHapticTimeMs by remember { mutableLongStateOf(0L) }
    val rotaryBooster = remember { QueueRotaryBooster() }
    val rotaryState = remember { QueueRotaryExtraState() }
    val scrollDirectionConnection = remember {
        object : NestedScrollConnection {
            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource
            ): Offset {
                if (consumed.y > 0.5f) {
                    scrollDirection = QueueScrollDirection.UP
                } else if (consumed.y < -0.5f) {
                    scrollDirection = QueueScrollDirection.DOWN
                }
                return Offset.Zero
            }
        }
    }

    val showScrollToTop by remember(queueItems.size, headerItemsCount) {
        derivedStateOf {
            QueueScrollHelper.shouldShowScrollToTop(
                queueSize = queueItems.size,
                centerItemIndex = listState.anchorItemIndex,
                headerItemsCount = headerItemsCount,
                isScrubbing = isScrubbing,
                isRecentlyScrolling = isRecentlyScrolling,
                scrollDirection = scrollDirection,
                canScrollBackward = listState.canScrollBackward
            )
        }
    }
    val showScrollToBottom by remember(queueItems.size, headerItemsCount) {
        derivedStateOf {
            QueueScrollHelper.shouldShowScrollToBottom(
                queueSize = queueItems.size,
                centerItemIndex = listState.anchorItemIndex,
                headerItemsCount = headerItemsCount,
                isScrubbing = isScrubbing,
                isRecentlyScrolling = isRecentlyScrolling,
                scrollDirection = scrollDirection,
                canScrollForward = listState.canScrollForward
            )
        }
    }

    LaunchedEffect(isPageActive, isAmbient) {
        if (!isPageActive || isAmbient) {
            rotaryBooster.reset()
            rotaryState.cancelAndReset()
            isScrubbing = false
            scrollDirection = QueueScrollDirection.NONE
            return@LaunchedEffect
        }
        if (!listState.isScrollInProgress &&
            !isScrubbing &&
            queueItems.isNotEmpty() &&
            currentQueueIndex in queueItems.indices
        ) {
            val targetItem = if (showQuickControls && currentQueueIndex == 0) {
                0
            } else {
                (currentQueueIndex + headerItemsCount).coerceAtLeast(0)
            }
            listState.scrollToItem(targetItem)
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            rotaryBooster.reset()
            rotaryState.cancelAndReset()
        }
    }

    if (isAmbient) {
        UpNextAmbientView(
            queueItems = queueItems,
            currentQueueIndex = currentQueueIndex,
            isLowBitAmbient = isLowBitAmbient
        )
        return
    }

    LaunchedEffect(listState.isScrollInProgress) {
        if (listState.isScrollInProgress) {
            isRecentlyScrolling = true
        } else if (isRecentlyScrolling) {
            delay(2_200L)
            isRecentlyScrolling = false
            scrollDirection = QueueScrollDirection.NONE
        }
    }

    val maybeFireScrubHaptic: (trackNumber: Int, nowMs: Long) -> Unit = remember(view) {
        { trackNumber, nowMs ->
            val qSize = latestQueueSize
            val bucket = (trackNumber - 1) / QueueScrollHelper.hapticBucketSize(qSize)
            if (bucket != lastHapticBucket && (nowMs - lastHapticTimeMs) >= 60L) {
                lastHapticBucket = bucket
                lastHapticTimeMs = nowMs
                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            }
        }
    }

    // Gesture listener lives on the ancestor Box with hit-region checks so taps on row X buttons
    // and horizontal back-swipes pass straight through untouched.
    // Touch-bezel rotary events pass through (return false) to Wear Compose's native spring/fling
    // handler while a single frame-paced vsync coroutine adds a capped speed boost on sustained spins.
    // Right-edge scrubbing yields immediately to active rotary scroll and only commits on clean release.
    Box(
        modifier = Modifier
            .fillMaxSize()
            .hierarchicalFocusGroup(active = isPageActive && !hasActiveOverlay && !isAmbient)
            .nestedScroll(scrollDirectionConnection)
            .onPreRotaryScrollEvent { event ->
                if (isPageActive && !hasActiveOverlay) {
                    if (isScrubbing) {
                        rotaryState.scrubCanceledByRotary = true
                        isScrubbing = false
                    }
                    val deltaPx = event.verticalScrollPixels
                    if (deltaPx > 0.5f) {
                        scrollDirection = QueueScrollDirection.DOWN
                    } else if (deltaPx < -0.5f) {
                        scrollDirection = QueueScrollDirection.UP
                    }
                    val extraDelta = rotaryBooster.computeExtraDelta(
                        deltaPx = deltaPx,
                        eventTimeMs = event.uptimeMillis,
                        queueSize = latestQueueSize
                    )
                    if (extraDelta != 0f) {
                        val canScroll = if (extraDelta > 0f) {
                            listState.canScrollForward
                        } else {
                            listState.canScrollBackward
                        }
                        if (canScroll) {
                            if (rotaryState.pendingExtraDeltaPx != 0f &&
                                (rotaryState.pendingExtraDeltaPx > 0f) != (extraDelta > 0f)
                            ) {
                                rotaryState.pendingExtraDeltaPx = 0f
                            }
                            rotaryState.pendingExtraDeltaPx = (rotaryState.pendingExtraDeltaPx + extraDelta)
                                .coerceIn(
                                    -QueueScrollHelper.MAX_FRAME_EXTRA_DELTA_PX,
                                    QueueScrollHelper.MAX_FRAME_EXTRA_DELTA_PX
                                )
                            if (rotaryState.drainJob?.isActive != true) {
                                rotaryState.drainJob = scope.launch {
                                    while (abs(rotaryState.pendingExtraDeltaPx) >= 0.5f) {
                                        withFrameNanos { }
                                        val raw = rotaryState.pendingExtraDeltaPx
                                        rotaryState.pendingExtraDeltaPx = 0f
                                        val allowScroll = if (raw > 0f) {
                                            listState.canScrollForward
                                        } else {
                                            listState.canScrollBackward
                                        }
                                        if (!allowScroll) break
                                        val step = raw.coerceIn(
                                            -QueueScrollHelper.MAX_FRAME_EXTRA_DELTA_PX,
                                            QueueScrollHelper.MAX_FRAME_EXTRA_DELTA_PX
                                        )
                                        if (abs(step) >= 0.5f) {
                                            listState.dispatchRawDelta(step)
                                        }
                                    }
                                }
                            }
                        } else {
                            rotaryState.pendingExtraDeltaPx = 0f
                        }
                    }
                }
                false
            }
            .pointerInput(quickScrollEnabled) {
                if (!quickScrollEnabled) return@pointerInput
                val touchSlop = viewConfiguration.touchSlop
                val scrubZoneWidthPx = 24.dp.toPx()
                awaitEachGesture {
                    val down = awaitFirstDown(
                        requireUnconsumed = false,
                        pass = PointerEventPass.Initial
                    )
                    if (listState.isScrollInProgress) {
                        return@awaitEachGesture
                    }
                    if (!QueueScrollHelper.isInRightEdgeScrubZone(
                            touchX = down.position.x,
                            touchY = down.position.y,
                            containerWidthPx = size.width.toFloat(),
                            containerHeightPx = size.height.toFloat(),
                            scrubZoneWidthPx = scrubZoneWidthPx
                        )
                    ) {
                        return@awaitEachGesture
                    }
                    val pointerId = down.id
                    var totalDx = 0f
                    var totalDy = 0f
                    var claimed = false
                    rotaryState.scrubCanceledByRotary = false
                    val heightPx = size.height.toFloat().coerceAtLeast(1f)

                    fun updateScrubPreview(yPx: Float, nowMs: Long) {
                        val qSize = latestQueueSize
                        val hdrCount = latestHeaderItemsCount
                        val frac = QueueScrollHelper.scrubFractionFromY(
                            touchY = yPx,
                            containerHeightPx = heightPx
                        )
                        scrubFractionState.floatValue = frac
                        val targetItem = QueueScrollHelper.mapScrubFractionToItemIndex(
                            fraction = frac,
                            queueSize = qSize,
                            headerItemsCount = hdrCount
                        )
                        val trackNum = QueueScrollHelper.trackNumberForItemIndex(
                            itemIndex = targetItem,
                            queueSize = qSize,
                            headerItemsCount = hdrCount
                        )
                        maybeFireScrubHaptic(trackNum, nowMs)
                    }

                    try {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            if (rotaryState.scrubCanceledByRotary) {
                                break
                            }
                            val change = event.changes.firstOrNull { it.id == pointerId } ?: break
                            if (!change.pressed) {
                                if (claimed &&
                                    !rotaryState.scrubCanceledByRotary &&
                                    !listState.isScrollInProgress
                                ) {
                                    updateScrubPreview(change.position.y, change.uptimeMillis)
                                    val targetItem = QueueScrollHelper.mapScrubFractionToItemIndex(
                                        fraction = scrubFractionState.floatValue,
                                        queueSize = latestQueueSize,
                                        headerItemsCount = latestHeaderItemsCount
                                    )
                                    change.consume()
                                    isScrubbing = false
                                    scope.launch { listState.scrollToItem(targetItem) }
                                }
                                break
                            }
                            val delta = change.positionChange()
                            if (!claimed) {
                                totalDx += delta.x
                                totalDy += delta.y
                                if (hypot(totalDx, totalDy) > touchSlop) {
                                    if (QueueScrollHelper.shouldClaimVerticalScrub(totalDx, totalDy) &&
                                        !listState.isScrollInProgress
                                    ) {
                                        claimed = true
                                        isScrubbing = true
                                        lastHapticBucket = -1
                                        updateScrubPreview(change.position.y, change.uptimeMillis)
                                        change.consume()
                                    } else {
                                        return@awaitEachGesture
                                    }
                                }
                            } else {
                                updateScrubPreview(change.position.y, change.uptimeMillis)
                                change.consume()
                            }
                        }
                    } finally {
                        if (claimed) {
                            isScrubbing = false
                        }
                    }
                }
            }
    ) {
        ScreenScaffold(
            scrollState = listState,
            scrollIndicator = if (quickScrollEnabled) ({}) else null
        ) { contentPadding ->
            TransformingLazyColumn(
                state = listState,
                contentPadding = contentPadding,
                verticalArrangement = Arrangement.spacedBy(ListRowMetrics.ItemSpacing)
            ) {
                item(key = "queue_header") {
                    ListHeader(
                        transformation = SurfaceTransformation(transformationSpec),
                        modifier = Modifier.m3ItemModifier(this, transformationSpec, ListHeaderDefaults.minimumTopListContentPadding)
                            .clickable(
                                enabled = queueItems.isNotEmpty(),
                                role = Role.Button,
                                onClick = {
                                    val target = if (showQuickControls && currentQueueIndex == 0) {
                                        0
                                    } else {
                                        (currentQueueIndex + headerItemsCount).coerceIn(
                                            0,
                                            (queueItems.size + headerItemsCount - 1).coerceAtLeast(0)
                                        )
                                    }
                                    scope.launch { listState.scrollToItem(target) }
                                }
                            )
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = "Up Next",
                                style = MaterialTheme.typography.titleMedium,
                                color = WristTunesPalette.OnSurface,
                                textAlign = TextAlign.Center,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (queueItems.isNotEmpty()) {
                                Spacer(modifier = Modifier.height(2.dp))
                                val position = (currentQueueIndex + 1).coerceIn(1, queueItems.size)
                                Text(
                                    text = "${FormatUtils.formatCount(position)} / ${FormatUtils.formatCount(queueItems.size)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = WristTunesPalette.OnSurfaceMuted,
                                    textAlign = TextAlign.Center,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                if (showQuickControls) {
                    item(key = "queue_quick_controls") {
                        val circleSize = if (isCompactRound) 36.dp else 40.dp
                        val buttonGap = if (isCompactRound) 6.dp else 8.dp
                        Column(
                            modifier = Modifier.m3ContentModifier(this, transformationSpec, 2.dp)
                                .padding(vertical = 2.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(buttonGap, Alignment.CenterHorizontally),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                val repeatActive = repeatMode != Player.REPEAT_MODE_OFF
                                val (repeatIcon, repeatTint, repeatDesc) = when (repeatMode) {
                                    Player.REPEAT_MODE_ONE ->
                                        Triple(PlayerIcons.RepeatOne, WristTunesPalette.Primary, "Repeat one")
                                    Player.REPEAT_MODE_ALL ->
                                        Triple(PlayerIcons.Repeat, WristTunesPalette.Primary, "Repeat all")
                                    else ->
                                        Triple(PlayerIcons.Repeat, WristTunesPalette.OnSurface, "Repeat off")
                                }
                                Box(
                                    modifier = Modifier
                                        .size(circleSize)
                                        .clip(CircleShape)
                                        .background(
                                            if (repeatActive) WristTunesPalette.PrimaryContainer
                                            else WristTunesPalette.SurfaceElevated
                                        )
                                        .then(
                                            if (repeatActive) {
                                                Modifier.border(
                                                    width = 1.5.dp,
                                                    color = WristTunesPalette.Primary,
                                                    shape = CircleShape
                                                )
                                            } else {
                                                Modifier
                                            }
                                        )
                                        .clickable(role = Role.Button) {
                                            performWatchHaptic(view, isAmbient)
                                            onCycleRepeat()
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = repeatIcon,
                                        contentDescription = repeatDesc,
                                        tint = repeatTint,
                                        modifier = Modifier.size(19.dp)
                                    )
                                }

                                Box(
                                    modifier = Modifier
                                        .size(circleSize)
                                        .clip(CircleShape)
                                        .background(
                                            if (shuffleEnabled) WristTunesPalette.PrimaryContainer
                                            else WristTunesPalette.SurfaceElevated
                                        )
                                        .then(
                                            if (shuffleEnabled) {
                                                Modifier.border(
                                                    width = 1.5.dp,
                                                    color = WristTunesPalette.Primary,
                                                    shape = CircleShape
                                                )
                                            } else {
                                                Modifier
                                            }
                                        )
                                        .clickable(role = Role.Button) {
                                            performWatchHaptic(view, isAmbient)
                                            onToggleShuffle()
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = PlayerIcons.Shuffle,
                                        contentDescription = if (shuffleEnabled) "Shuffle on" else "Shuffle off",
                                        tint = if (shuffleEnabled) {
                                            WristTunesPalette.Primary
                                        } else {
                                            WristTunesPalette.OnSurface
                                        },
                                        modifier = Modifier.size(19.dp)
                                    )
                                }

                                Box(
                                    modifier = Modifier
                                        .size(circleSize)
                                        .clip(CircleShape)
                                        .background(
                                            if (isCurrentDownloaded) WristTunesPalette.PrimaryContainer
                                            else WristTunesPalette.SurfaceElevated
                                        )
                                        .then(
                                            if (isCurrentDownloaded) {
                                                Modifier.border(
                                                    width = 1.5.dp,
                                                    color = WristTunesPalette.Primary,
                                                    shape = CircleShape
                                                )
                                            } else {
                                                Modifier
                                            }
                                        )
                                        .clickable(
                                            enabled = hasActiveItem,
                                            role = Role.Button
                                        ) {
                                            performWatchHaptic(view, isAmbient)
                                            if (!isCurrentDownloaded) onDownloadCurrent()
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = if (isCurrentDownloaded) {
                                            Icons.Rounded.CheckCircle
                                        } else {
                                            Icons.Rounded.Download
                                        },
                                        contentDescription = if (isCurrentDownloaded) "Downloaded" else "Download track",
                                        tint = if (isCurrentDownloaded) {
                                            WristTunesPalette.Primary
                                        } else if (hasActiveItem) {
                                            WristTunesPalette.OnSurface
                                        } else {
                                            WristTunesPalette.OnSurfaceMuted.copy(alpha = 0.4f)
                                        },
                                        modifier = Modifier.size(19.dp)
                                    )
                                }

                                SleepTimerQuickButton(
                                    sleepTimerStateFlow = sleepTimerStateFlow,
                                    circleSize = circleSize,
                                    isAmbient = isAmbient,
                                    view = view,
                                    onOpenSleepTimer = onOpenSleepTimer
                                )
                            }

                            SleepTimerActiveLabel(sleepTimerStateFlow = sleepTimerStateFlow)
                        }
                    }
                }

                if (queueItems.isEmpty()) {
                    item(key = "queue_empty") {
                        EmptyStateItem("Queue is empty.")
                    }
                } else {
                    items(
                        items = queueItems,
                        key = { "${it.index}_${it.mediaId}" },
                        contentType = { "queue_row" }
                    ) { item ->
                        val isCurrent = item.index == currentQueueIndex
                        val isOffline = item.isOffline || item.mediaId in downloadedKeys
                        QueueRow(
                            item = item,
                            isCurrent = isCurrent,
                            isOffline = isOffline,
                            onJump = { onJumpToIndex(item.index) },
                            onRemove = if (!isCurrent && onRemoveIndex != null) {
                                { onRemoveIndex(item.index) }
                            } else {
                                null
                            },
                            transformation = SurfaceTransformation(transformationSpec),
                            modifier = Modifier.m3ItemModifier(
                                this,
                                transformationSpec,
                                ButtonDefaults.minimumVerticalListContentPadding
                            )
                        )
                    }
                }
            }
        }

        if (quickScrollEnabled) {
            QueueFastScrollbarOverlay(
                listState = listState,
                queueItems = queueItems,
                headerItemsCount = headerItemsCount,
                isScrubbing = isScrubbing,
                scrubFractionState = scrubFractionState
            )
        }

        // Minimalist icon-only Scroll-to-Top button tucked high below TimeText while scrolling up.
        AnimatedVisibility(
            visible = showScrollToTop,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 14.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .clickable(role = Role.Button) {
                        performWatchHaptic(view, isAmbient)
                        isRecentlyScrolling = false
                        scrollDirection = QueueScrollDirection.NONE
                        scope.launch { listState.animateScrollToItem(0) }
                    },
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.68f))
                        .border(1.dp, WristTunesPalette.Primary.copy(alpha = 0.60f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.VerticalAlignTop,
                        contentDescription = "Scroll to top",
                        tint = WristTunesPalette.Primary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        // Matching icon-only Scroll-to-Bottom button positioned cleanly above the tappable • • dot target.
        AnimatedVisibility(
            visible = showScrollToBottom,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 32.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .clickable(role = Role.Button) {
                        performWatchHaptic(view, isAmbient)
                        isRecentlyScrolling = false
                        scrollDirection = QueueScrollDirection.NONE
                        val lastItemIndex = (headerItemsCount + queueItems.size - 1).coerceAtLeast(0)
                        scope.launch { listState.animateScrollToItem(lastItemIndex) }
                    },
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.68f))
                        .border(1.dp, WristTunesPalette.Primary.copy(alpha = 0.60f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.VerticalAlignBottom,
                        contentDescription = "Scroll to bottom",
                        tint = WristTunesPalette.Primary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun SleepTimerQuickButton(
    sleepTimerStateFlow: StateFlow<SleepTimerState>?,
    circleSize: Dp,
    isAmbient: Boolean,
    view: android.view.View,
    onOpenSleepTimer: () -> Unit
) {
    val sleepTimerState = if (sleepTimerStateFlow != null) {
        sleepTimerStateFlow.collectAsStateWithLifecycle().value
    } else {
        SleepTimerState()
    }
    Box(
        modifier = Modifier
            .size(circleSize)
            .clip(CircleShape)
            .background(
                if (sleepTimerState.isActive) WristTunesPalette.PrimaryContainer
                else WristTunesPalette.SurfaceElevated
            )
            .then(
                if (sleepTimerState.isActive) {
                    Modifier.border(
                        width = 1.5.dp,
                        color = WristTunesPalette.Primary,
                        shape = CircleShape
                    )
                } else {
                    Modifier
                }
            )
            .clickable(role = Role.Button) {
                performWatchHaptic(view, isAmbient)
                onOpenSleepTimer()
            },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.Rounded.Bedtime,
            contentDescription = "Sleep timer: ${sleepTimerState.formattedBadge()}",
            tint = if (sleepTimerState.isActive) {
                WristTunesPalette.Primary
            } else {
                WristTunesPalette.OnSurface
            },
            modifier = Modifier.size(19.dp)
        )
    }
}

@Composable
private fun SleepTimerActiveLabel(
    sleepTimerStateFlow: StateFlow<SleepTimerState>?
) {
    if (sleepTimerStateFlow == null) return
    val sleepTimerState by sleepTimerStateFlow.collectAsStateWithLifecycle()
    if (sleepTimerState.isActive) {
        Spacer(modifier = Modifier.height(3.dp))
        Text(
            text = "Sleep: ${sleepTimerState.formattedBadge()}",
            style = MaterialTheme.typography.bodyExtraSmall,
            color = WristTunesPalette.Primary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun UpNextAmbientView(
    queueItems: List<QueueItemUi>,
    currentQueueIndex: Int,
    isLowBitAmbient: Boolean
) {
    val primaryColor = if (isLowBitAmbient) Color.White else Color(0xFFBFC7D1)
    val secondaryColor = if (isLowBitAmbient) Color.White else Color(0xFF7B8594)
    val currentItem = queueItems.getOrNull(currentQueueIndex)
    val nextItem = queueItems.getOrNull(currentQueueIndex + 1)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = "Up Next",
            style = MaterialTheme.typography.titleMedium,
            color = primaryColor,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (queueItems.isNotEmpty()) {
            Spacer(modifier = Modifier.height(2.dp))
            val position = (currentQueueIndex + 1).coerceIn(1, queueItems.size)
            Text(
                text = "${FormatUtils.formatCount(position)} / ${FormatUtils.formatCount(queueItems.size)}",
                style = MaterialTheme.typography.labelSmall,
                color = secondaryColor,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = currentItem?.title ?: "Queue is empty",
            style = MaterialTheme.typography.titleMedium,
            color = primaryColor,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        val artist = currentItem?.artist.orEmpty()
        if (artist.isNotBlank()) {
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = artist,
                style = MaterialTheme.typography.bodySmall,
                color = secondaryColor,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (nextItem != null) {
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = "Next: ${nextItem.title}",
                style = MaterialTheme.typography.bodyExtraSmall,
                color = secondaryColor,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

private class QueueRotaryExtraState {
    var pendingExtraDeltaPx: Float = 0f
    var drainJob: Job? = null
    var scrubCanceledByRotary: Boolean = false

    fun cancelAndReset() {
        pendingExtraDeltaPx = 0f
        scrubCanceledByRotary = false
        drainJob?.cancel()
        drainJob = null
    }
}

@Composable
private fun QueueRow(
    item: QueueItemUi,
    isCurrent: Boolean,
    isOffline: Boolean,
    onJump: () -> Unit,
    onRemove: (() -> Unit)?,
    transformation: SurfaceTransformation,
    modifier: Modifier = Modifier
) {
    val colors = if (isCurrent) {
        ButtonDefaults.filledTonalButtonColors(
            containerColor = WristTunesPalette.PrimaryContainer,
            contentColor = WristTunesPalette.OnPrimaryContainer,
            secondaryContentColor = WristTunesPalette.OnPrimaryContainer.copy(alpha = 0.88f),
            iconColor = WristTunesPalette.Primary
        )
    } else {
        ButtonDefaults.filledTonalButtonColors()
    }
    val border = if (isCurrent) {
        BorderStroke(
            width = 1.dp,
            color = WristTunesPalette.Primary.copy(alpha = 0.65f)
        )
    } else {
        null
    }

    FilledTonalButton(
        onClick = onJump,
        colors = colors,
        border = border,
        shape = ButtonDefaults.shape,
        contentPadding = if (onRemove != null) {
            ListRowMetrics.TrailingActionRowContentPadding
        } else {
            ListRowMetrics.TrackRowContentPadding
        },
        transformation = transformation,
        modifier = modifier
    ) {
        if (isCurrent) {
            Box(
                modifier = Modifier
                    .size(ListRowMetrics.TrackArtworkSize)
                    .clip(RoundedCornerShape(ListRowMetrics.ArtworkCornerRadius))
                    .background(WristTunesPalette.Primary.copy(alpha = 0.25f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.GraphicEq,
                    contentDescription = "Now playing",
                    tint = WristTunesPalette.Primary,
                    modifier = Modifier.size(16.dp)
                )
            }
        } else {
            ArtworkThumb(
                model = item.artworkModel,
                contentDescription = null,
                size = ListRowMetrics.TrackArtworkSize
            )
        }
        Spacer(modifier = Modifier.width(ButtonDefaults.IconSpacing))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.title,
                style = ListRowMetrics.TitleStyle,
                color = if (isCurrent) {
                    WristTunesPalette.OnPrimaryContainer
                } else {
                    WristTunesPalette.OnSurface
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val secondaryColor = if (isCurrent) {
                WristTunesPalette.OnPrimaryContainer.copy(alpha = 0.88f)
            } else {
                WristTunesPalette.OnSurfaceMuted
            }
            val durationText = item.durationMs.takeIf { it > 0L }?.let(FormatUtils::formatDuration)
            val artistText = item.artist.ifBlank {
                if (durationText != null) "" else if (isOffline) "Offline" else "Queued"
            }
            SecondaryMetaRow(
                primaryText = artistText,
                trailingText = durationText,
                color = secondaryColor,
                style = ListRowMetrics.SubtitleStyle,
                modifier = Modifier.fillMaxWidth(),
                leadingContent = if (isOffline) {
                    {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = "Offline",
                            tint = WristTunesPalette.Primary,
                            modifier = Modifier.size(ListRowMetrics.MetaIconSize)
                        )
                        Spacer(modifier = Modifier.width(ListRowMetrics.MetaIconGap))
                    }
                } else {
                    null
                }
            )
        }
        if (onRemove != null) {
            Spacer(modifier = Modifier.width(2.dp))
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .clickable(role = Role.Button, onClick = onRemove),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(24.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.08f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Remove ${item.title} from queue",
                        tint = WristTunesPalette.OnSurfaceMuted,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun QueueFastScrollbarOverlay(
    listState: TransformingLazyColumnState,
    queueItems: List<QueueItemUi>,
    headerItemsCount: Int,
    isScrubbing: Boolean,
    scrubFractionState: FloatState
) {
    val primaryColor = WristTunesPalette.Primary
    val thumbColor = if (isScrubbing) primaryColor else Color.White.copy(alpha = 0.78f)
    val trackColor = if (isScrubbing) Color.White.copy(alpha = 0.28f) else Color.White.copy(alpha = 0.14f)
    val trackStrokeDp = if (isScrubbing) 4.5.dp else 2.75.dp
    val thumbExtraDp = if (isScrubbing) 1.dp else 0.5.dp

    // Draw-phase-only state reads ensure scrolling or dragging never recomposes TransformingLazyColumn.
    Box(modifier = Modifier.fillMaxSize()) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val queueSize = queueItems.size
            val activeFraction = if (isScrubbing) {
                scrubFractionState.floatValue
            } else {
                QueueScrollHelper.mapItemIndexToFraction(
                    firstVisibleIndex = listState.anchorItemIndex.coerceAtLeast(0),
                    queueSize = queueSize,
                    headerItemsCount = headerItemsCount
                )
            }
            val visibleCount = listState.layoutInfo.visibleItems.size.coerceAtLeast(1)
            val thumbSweepDeg = QueueScrollHelper.computeThumbSweepDeg(
                visibleCount = visibleCount,
                totalListItems = queueSize + headerItemsCount
            )
            val trackStroke = trackStrokeDp.toPx()
            val edgeInset = 7.dp.toPx()
            val diameter = (minOf(size.width, size.height) - edgeInset * 2f).coerceAtLeast(1f)
            val topLeft = Offset(
                x = (size.width - diameter) / 2f,
                y = (size.height - diameter) / 2f
            )
            val arcSize = androidx.compose.ui.geometry.Size(diameter, diameter)

            drawArc(
                color = trackColor,
                startAngle = QueueScrollHelper.ARC_START_DEG,
                sweepAngle = QueueScrollHelper.MAX_ARC_SWEEP_DEG,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = trackStroke, cap = StrokeCap.Round)
            )

            val movableSweep = (QueueScrollHelper.MAX_ARC_SWEEP_DEG - thumbSweepDeg).coerceAtLeast(0f)
            val thumbStart = QueueScrollHelper.ARC_START_DEG + activeFraction * movableSweep
            drawArc(
                color = thumbColor,
                startAngle = thumbStart,
                sweepAngle = thumbSweepDeg,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = trackStroke + thumbExtraDp.toPx(), cap = StrokeCap.Round)
            )
        }

        AnimatedVisibility(
            visible = isScrubbing,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 26.dp)
        ) {
            val previewTrackNumber by remember(queueItems.size, headerItemsCount) {
                derivedStateOf {
                    val idx = QueueScrollHelper.mapScrubFractionToItemIndex(
                        fraction = scrubFractionState.floatValue,
                        queueSize = queueItems.size,
                        headerItemsCount = headerItemsCount
                    )
                    QueueScrollHelper.trackNumberForItemIndex(idx, queueItems.size, headerItemsCount)
                }
            }
            val previewTitle = queueItems.getOrNull(previewTrackNumber - 1)?.title.orEmpty()
            Column(
                modifier = Modifier
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color.Black.copy(alpha = 0.90f))
                    .border(1.dp, primaryColor.copy(alpha = 0.80f), RoundedCornerShape(16.dp))
                    .padding(horizontal = 12.dp, vertical = 5.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "${FormatUtils.formatCount(previewTrackNumber)} / ${FormatUtils.formatCount(queueItems.size)}",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = primaryColor,
                    maxLines = 1
                )
                if (previewTitle.isNotBlank()) {
                    Text(
                        text = previewTitle,
                        style = MaterialTheme.typography.bodyExtraSmall,
                        color = Color.White.copy(alpha = 0.85f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 2.dp)
                    )
                }
            }
        }
    }
}
