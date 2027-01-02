package io.github.wristtunes.tile

import android.content.Context
import androidx.wear.protolayout.ActionBuilders
import androidx.wear.protolayout.DeviceParametersBuilders
import androidx.wear.protolayout.DimensionBuilders
import androidx.wear.protolayout.LayoutElementBuilders
import androidx.wear.protolayout.ModifiersBuilders
import androidx.wear.protolayout.ResourceBuilders
import androidx.wear.protolayout.TimelineBuilders
import androidx.wear.protolayout.material3.ButtonColors
import androidx.wear.protolayout.material3.ColorScheme
import androidx.wear.protolayout.material3.MaterialScope
import androidx.wear.protolayout.material3.Typography
import androidx.wear.protolayout.material3.buttonGroup
import androidx.wear.protolayout.material3.materialScope
import androidx.wear.protolayout.material3.primaryLayout
import androidx.wear.protolayout.material3.text
import androidx.wear.protolayout.material3.textButton
import androidx.wear.protolayout.material3.textEdgeButton
import androidx.wear.protolayout.types.LayoutColor
import androidx.wear.protolayout.types.layoutString
import androidx.wear.tiles.RequestBuilders
import androidx.wear.tiles.TileBuilders
import androidx.wear.tiles.TileService
import com.google.common.util.concurrent.ListenableFuture
import io.github.wristtunes.MainActivity
import io.github.wristtunes.WristTunesApp
import io.github.wristtunes.complication.NowPlayingSnapshot
import io.github.wristtunes.complication.NowPlayingSnapshotHolder
import io.github.wristtunes.data.model.AccentColor
import io.github.wristtunes.data.offline.OfflineCollectionEntity
import io.github.wristtunes.playback.PlaybackService
import io.github.wristtunes.playback.PlaybackUiState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.guava.future

data class TilePlaylistItem(
    val playlistKey: String,
    val title: String
)

/**
 * Pure selector picking up to [maxItems] playlists for the Quick Walk Launch Tile:
 * prioritizes pinned playlists from DataStore (matching downloaded collections first, then
 * cached pinned titles), filling remaining slots with most-recent downloaded playlists.
 */
object TilePlaylistSelector {
    fun selectPlaylists(
        pinnedKeys: Set<String>,
        pinnedTitles: Map<String, String>,
        offlineCollections: List<OfflineCollectionEntity>,
        maxItems: Int = 2
    ): List<TilePlaylistItem> {
        if (maxItems <= 0) return emptyList()
        val offlinePlaylists = offlineCollections
            .filter { it.type == "playlist" }
            .sortedByDescending { it.createdAtEpochMs }
        val offlineByRawKey = offlinePlaylists.associateBy {
            it.collectionKey.removePrefix("playlist:")
        }

        val result = ArrayList<TilePlaylistItem>(maxItems)
        val seenKeys = HashSet<String>()

        pinnedKeys.sortedBy {
            (offlineByRawKey[it]?.title ?: pinnedTitles[it] ?: it).lowercase()
        }.forEach { rawKey ->
            if (result.size >= maxItems) return@forEach
            val offlineMatch = offlineByRawKey[rawKey]
            val title = offlineMatch?.title?.takeIf { it.isNotBlank() }
                ?: pinnedTitles[rawKey]?.takeIf { it.isNotBlank() }
                ?: return@forEach
            if (seenKeys.add(rawKey)) {
                result.add(TilePlaylistItem(playlistKey = rawKey, title = title))
            }
        }

        for (collection in offlinePlaylists) {
            if (result.size >= maxItems) break
            val rawKey = collection.collectionKey.removePrefix("playlist:")
            if (rawKey.isNotBlank() && seenKeys.add(rawKey)) {
                result.add(TilePlaylistItem(playlistKey = rawKey, title = collection.title))
            }
        }
        return result
    }
}

/**
 * Resolves the Quick Walk Launch Tile header title snapshot-first so passive tile refreshes
 * prefer in-memory [NowPlayingSnapshotHolder] state over live controller UI state and
 * persisted DataStore fallbacks without binding `PlaybackService`.
 */
internal object TileHeaderTitleResolver {
    fun resolveTitle(
        snapshot: NowPlayingSnapshot?,
        livePlayback: PlaybackUiState?,
        persistedTitle: String
    ): String {
        val snapshotTitle = snapshot
            ?.takeIf { it.hasActiveItem && it.title.isNotBlank() }
            ?.title
        if (snapshotTitle != null) return snapshotTitle

        val liveTitle = livePlayback
            ?.takeIf { it.hasActiveItem && it.title.isNotBlank() }
            ?.title
        if (liveTitle != null) return liveTitle

        return persistedTitle
    }
}

/**
 * Material 3 Expressive "Quick Walk Launch" Wear OS Tile:
 * - Header: `"Resume: <Title>"` (opens Player & resumes playback)
 * - Row 1: `[Shuffle]` (zero-network offline shuffle) & `[Radio]` (1-tap Library Radio)
 * - Row 2: Up to 2 top pinned playlists (falling back to recent downloaded playlists or Downloaded hub)
 */
class WristTunesTileService : TileService() {

    private val app by lazy { application as WristTunesApp }
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onTileResourcesRequest(
        requestParams: RequestBuilders.ResourcesRequest
    ): ListenableFuture<ResourceBuilders.Resources> = serviceScope.future(Dispatchers.Default) {
        ResourceBuilders.Resources.Builder()
            .setVersion(RESOURCES_VERSION)
            .build()
    }

    override fun onTileRequest(
        requestParams: RequestBuilders.TileRequest
    ): ListenableFuture<TileBuilders.Tile> = serviceScope.future(Dispatchers.IO) {
        // Check the synchronous in-memory snapshot first so passive tile refreshes avoid
        // unnecessary playback-state reads and never trigger PlaybackService startup.
        val snapshot = NowPlayingSnapshotHolder.get()
        val livePlayback = if (snapshot?.hasActiveItem == true && snapshot.title.isNotBlank()) {
            null
        } else {
            app.container.playbackController.uiState.value
        }
        val settings = app.container.settingsRepository.settingsFlow.first()
        val collections = app.container.offlineRepository.collectionsFlow.first()
        val topPlaylists = TilePlaylistSelector.selectPlaylists(
            pinnedKeys = settings.pinnedPlaylistKeys,
            pinnedTitles = settings.pinnedPlaylistTitles,
            offlineCollections = collections,
            maxItems = 2
        )

        val lastTitle = TileHeaderTitleResolver.resolveTitle(
            snapshot = snapshot,
            livePlayback = livePlayback,
            persistedTitle = settings.lastPlayedTitle
        )
        val headerLabel = formatHeaderLabel(
            lastTitle = lastTitle,
            screenWidthDp = requestParams.deviceConfiguration.screenWidthDp
        )

        val root = buildTileLayout(
            context = this@WristTunesTileService,
            deviceParams = requestParams.deviceConfiguration,
            headerLabel = headerLabel,
            topPlaylists = topPlaylists,
            accentColor = settings.accentColor
        )

        TileBuilders.Tile.Builder()
            .setResourcesVersion(RESOURCES_VERSION)
            .setFreshnessIntervalMillis(FRESHNESS_MS)
            .setTileTimeline(
                TimelineBuilders.Timeline.Builder()
                    .addTimelineEntry(
                        TimelineBuilders.TimelineEntry.Builder()
                            .setLayout(
                                LayoutElementBuilders.Layout.Builder()
                                    .setRoot(root)
                                    .build()
                            )
                            .build()
                    )
                    .build()
            )
            .build()
    }

    private fun buildTileLayout(
        context: Context,
        deviceParams: DeviceParametersBuilders.DeviceParameters,
        headerLabel: String,
        topPlaylists: List<TilePlaylistItem>,
        accentColor: AccentColor
    ): LayoutElementBuilders.LayoutElement {
        val colorScheme = ColorScheme(
            primary = LayoutColor(accentColor.primaryArgb.toInt()),
            onPrimary = LayoutColor(accentColor.onPrimaryArgb.toInt()),
            primaryContainer = LayoutColor(accentColor.containerArgb.toInt()),
            onPrimaryContainer = LayoutColor(accentColor.onContainerArgb.toInt()),
            secondary = LayoutColor(accentColor.primaryArgb.toInt()),
            onSecondary = LayoutColor(accentColor.onPrimaryArgb.toInt()),
            secondaryContainer = LayoutColor(0xFF212933.toInt()),
            onSecondaryContainer = LayoutColor(0xFFF3F6FA.toInt()),
            surfaceContainerLow = LayoutColor(0xFF10151A.toInt()),
            surfaceContainer = LayoutColor(0xFF171D24.toInt()),
            surfaceContainerHigh = LayoutColor(0xFF212933.toInt()),
            onSurface = LayoutColor(0xFFF3F6FA.toInt()),
            onSurfaceVariant = LayoutColor(0xFF9EAAB8.toInt()),
            background = LayoutColor(0xFF000000.toInt()),
            onBackground = LayoutColor(0xFFF8FAFC.toInt())
        )

        return materialScope(
            context = context,
            deviceConfiguration = deviceParams,
            allowDynamicTheme = false,
            defaultColorScheme = colorScheme
        ) {
            primaryLayout(
                titleSlot = {
                    text(
                        text = headerLabel.layoutString,
                        typography = Typography.TITLE_SMALL,
                        color = colorScheme.primary,
                        maxLines = 1
                    )
                },
                mainSlot = {
                    val primaryRowHeightDp = if (deviceParams.screenHeightDp >= 210) 50f else 44f
                    LayoutElementBuilders.Column.Builder()
                        .setWidth(DimensionBuilders.expand())
                        .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_CENTER)
                        .addContent(
                            buttonGroup(
                                height = DimensionBuilders.dp(primaryRowHeightDp),
                                spacing = 6f
                            ) {
                                buttonGroupItem {
                                    tileActionButton(
                                        label = "Shuffle",
                                        clickable = launchClickable(
                                            context = context,
                                            id = "shuffle_offline",
                                            action = TILE_ACTION_SHUFFLE_OFFLINE
                                        ),
                                        style = TileButtonStyle.PRIMARY
                                    )
                                }
                                buttonGroupItem {
                                    tileActionButton(
                                        label = "Radio",
                                        clickable = launchClickable(
                                            context = context,
                                            id = "library_radio",
                                            action = TILE_ACTION_LIBRARY_RADIO
                                        ),
                                        style = TileButtonStyle.TONAL_ACCENT
                                    )
                                }
                            }
                        )
                        .addContent(
                            LayoutElementBuilders.Spacer.Builder()
                                .setHeight(DimensionBuilders.dp(6f))
                                .build()
                        )
                        .addContent(buildPlaylistsRow(context, topPlaylists, deviceParams))
                        .build()
                },
                bottomSlot = {
                    textEdgeButton(
                        onClick = launchClickable(
                            context = context,
                            id = "resume_player",
                            action = TILE_ACTION_RESUME
                        ),
                        colors = ButtonColors(
                            containerColor = colorScheme.primary,
                            labelColor = colorScheme.onPrimary,
                            iconColor = colorScheme.onPrimary,
                            secondaryLabelColor = colorScheme.onPrimary
                        )
                    ) {
                        text(
                            text = "Resume".layoutString,
                            typography = Typography.LABEL_SMALL,
                            color = colorScheme.onPrimary,
                            maxLines = 1
                        )
                    }
                }
            )
        }
    }

    private fun MaterialScope.buildPlaylistsRow(
        context: Context,
        topPlaylists: List<TilePlaylistItem>,
        deviceParams: DeviceParametersBuilders.DeviceParameters
    ): LayoutElementBuilders.LayoutElement {
        val rowHeightDp = if (deviceParams.screenHeightDp >= 210) 46f else 42f
        if (topPlaylists.isEmpty()) {
            return buttonGroup(
                height = DimensionBuilders.dp(rowHeightDp),
                spacing = 6f
            ) {
                buttonGroupItem {
                    tileActionButton(
                        label = "Downloaded",
                        clickable = launchClickable(
                            context = context,
                            id = "open_downloaded",
                            action = TILE_ACTION_DOWNLOADED
                        ),
                        style = TileButtonStyle.SURFACE
                    )
                }
            }
        }
        val maxLabelChars = if (topPlaylists.size == 1) 14 else 10
        return buttonGroup(
            height = DimensionBuilders.dp(rowHeightDp),
            spacing = 6f
        ) {
            topPlaylists.forEachIndexed { idx, playlist ->
                buttonGroupItem {
                    tileActionButton(
                        label = truncateLabel(playlist.title, maxLabelChars),
                        clickable = launchClickable(
                            context = context,
                            id = "playlist_$idx",
                            action = TILE_ACTION_PLAY_PLAYLIST,
                            playlistKey = playlist.playlistKey
                        ),
                        style = TileButtonStyle.SURFACE
                    )
                }
            }
        }
    }

    private enum class TileButtonStyle { PRIMARY, TONAL_ACCENT, SURFACE }

    private fun MaterialScope.tileActionButton(
        label: String,
        clickable: ModifiersBuilders.Clickable,
        style: TileButtonStyle
    ): LayoutElementBuilders.LayoutElement {
        val (container, content) = when (style) {
            TileButtonStyle.PRIMARY -> colorScheme.primary to colorScheme.onPrimary
            TileButtonStyle.TONAL_ACCENT -> colorScheme.primaryContainer to colorScheme.onPrimaryContainer
            TileButtonStyle.SURFACE -> colorScheme.surfaceContainerHigh to colorScheme.onSurface
        }
        return textButton(
            onClick = clickable,
            width = DimensionBuilders.expand(),
            height = DimensionBuilders.expand(),
            colors = ButtonColors(
                containerColor = container,
                labelColor = content,
                iconColor = content,
                secondaryLabelColor = content
            ),
            labelContent = {
                text(
                    text = label.layoutString,
                    typography = Typography.LABEL_SMALL,
                    color = content,
                    maxLines = 1
                )
            }
        )
    }

    private fun launchClickable(
        context: Context,
        id: String,
        action: String,
        playlistKey: String? = null
    ): ModifiersBuilders.Clickable {
        val activityBuilder = ActionBuilders.AndroidActivity.Builder()
            .setPackageName(context.packageName)
            .setClassName(MainActivity::class.java.name)
            .addKeyToExtraMapping(
                PlaybackService.EXTRA_OPEN_PLAYER,
                ActionBuilders.booleanExtra(action != TILE_ACTION_DOWNLOADED)
            )
            .addKeyToExtraMapping(
                EXTRA_TILE_ACTION,
                ActionBuilders.stringExtra(action)
            )
        if (!playlistKey.isNullOrBlank()) {
            activityBuilder.addKeyToExtraMapping(
                EXTRA_TILE_PLAYLIST_KEY,
                ActionBuilders.stringExtra(playlistKey)
            )
        }
        return ModifiersBuilders.Clickable.Builder()
            .setId(id)
            .setOnClick(
                ActionBuilders.LaunchAction.Builder()
                    .setAndroidActivity(activityBuilder.build())
                    .build()
            )
            .build()
    }

    companion object {
        private const val RESOURCES_VERSION = "4"
        private const val FRESHNESS_MS = 15 * 60 * 1000L

        const val EXTRA_TILE_ACTION = "extra_tile_action"
        const val EXTRA_TILE_PLAYLIST_KEY = "extra_tile_playlist_key"
        const val TILE_ACTION_RESUME = "resume"
        const val TILE_ACTION_SHUFFLE_OFFLINE = "shuffle_offline"
        const val TILE_ACTION_LIBRARY_RADIO = "library_radio"
        const val TILE_ACTION_PLAY_PLAYLIST = "play_playlist"
        const val TILE_ACTION_DOWNLOADED = "open_downloaded"

        internal fun formatHeaderLabel(lastTitle: String, screenWidthDp: Int): String {
            val clean = lastTitle.trim()
            if (clean.isEmpty()) return "WristTunes"
            val maxChars = if (screenWidthDp < 210) 11 else 14
            return "Resume: ${truncateLabel(clean, maxChars)}"
        }

        internal fun truncateLabel(raw: String, maxChars: Int): String {
            val clean = raw.trim()
            if (maxChars <= 1) return clean.takeIf { it.isNotEmpty() }?.let { "…" } ?: ""
            val cpCount = clean.codePointCount(0, clean.length)
            if (cpCount <= maxChars) return clean
            val endIndex = clean.offsetByCodePoints(0, maxChars - 1)
            return clean.substring(0, endIndex).trimEnd() + "…"
        }
    }
}
