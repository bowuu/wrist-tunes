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
import com.google.android.horologist.tiles.SuspendingTileService
import io.github.wristtunes.MainActivity
import io.github.wristtunes.WristTunesApp
import io.github.wristtunes.data.model.AccentColor
import io.github.wristtunes.data.offline.OfflineCollectionEntity
import io.github.wristtunes.playback.PlaybackService
import kotlinx.coroutines.flow.first

/**
 * Material 3 Expressive "Quick Walk Launch" Wear OS Tile:
 * - Header: `"Resume: <Title>"` (opens Player & resumes playback)
 * - Row 1: `[Shuffle Offline]` (zero-network shuffle) & `[Library Radio]` (1-tap station)
 * - Row 2: Top 2 most-recent downloaded Playlists for 1-tap start
 */
class WristTunesTileService : SuspendingTileService() {

    private val app by lazy { application as WristTunesApp }

    override suspend fun resourcesRequest(
        requestParams: RequestBuilders.ResourcesRequest
    ): ResourceBuilders.Resources = ResourceBuilders.Resources.Builder()
        .setVersion(RESOURCES_VERSION)
        .build()

    override suspend fun tileRequest(
        requestParams: RequestBuilders.TileRequest
    ): TileBuilders.Tile {
        val settings = app.container.settingsRepository.settingsFlow.first()
        val collections = app.container.offlineRepository.collectionsFlow.first()
        val topPlaylists = collections
            .filter { it.type == "playlist" }
            .sortedByDescending { it.createdAtEpochMs }
            .take(2)

        val livePlayback = app.container.playbackController.uiState.value
        val lastTitle = livePlayback.title
            .takeIf { livePlayback.hasActiveItem && it.isNotBlank() }
            ?: settings.lastPlayedTitle
        val headerLabel = if (lastTitle.isNotBlank()) {
            "Resume: ${truncateLabel(lastTitle, 18)}"
        } else {
            "WristTunes"
        }

        val root = buildTileLayout(
            context = this,
            deviceParams = requestParams.deviceConfiguration,
            headerLabel = headerLabel,
            topPlaylists = topPlaylists,
            accentColor = settings.accentColor
        )

        return TileBuilders.Tile.Builder()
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
        topPlaylists: List<OfflineCollectionEntity>,
        accentColor: AccentColor
    ): LayoutElementBuilders.LayoutElement {
        val colorScheme = ColorScheme(
            primary = LayoutColor(accentColor.primaryArgb.toInt()),
            onPrimary = LayoutColor(accentColor.onPrimaryArgb.toInt()),
            primaryContainer = LayoutColor(accentColor.containerArgb.toInt()),
            onPrimaryContainer = LayoutColor(accentColor.onContainerArgb.toInt()),
            secondary = LayoutColor(accentColor.primaryArgb.toInt()),
            onSecondary = LayoutColor(accentColor.onPrimaryArgb.toInt()),
            secondaryContainer = LayoutColor(0xFF1F2A33.toInt()),
            onSecondaryContainer = LayoutColor(0xFFF8FAFC.toInt()),
            surfaceContainer = LayoutColor(0xFF161D24.toInt()),
            surfaceContainerHigh = LayoutColor(0xFF1F2A33.toInt()),
            onSurface = LayoutColor(0xFFF8FAFC.toInt()),
            onSurfaceVariant = LayoutColor(0xFF94A3B8.toInt()),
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
                    LayoutElementBuilders.Column.Builder()
                        .setWidth(DimensionBuilders.expand())
                        .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_CENTER)
                        .addContent(
                            buttonGroup(
                                height = DimensionBuilders.dp(48f),
                                spacing = 6f
                            ) {
                                buttonGroupItem {
                                    tileActionButton(
                                        id = "shuffle_offline",
                                        label = "Shuffle",
                                        clickable = launchClickable(
                                            context = context,
                                            id = "shuffle_offline",
                                            action = TILE_ACTION_SHUFFLE_OFFLINE
                                        ),
                                        filledPrimary = true
                                    )
                                }
                                buttonGroupItem {
                                    tileActionButton(
                                        id = "library_radio",
                                        label = "Radio",
                                        clickable = launchClickable(
                                            context = context,
                                            id = "library_radio",
                                            action = TILE_ACTION_LIBRARY_RADIO
                                        ),
                                        filledPrimary = false
                                    )
                                }
                            }
                        )
                        .addContent(
                            LayoutElementBuilders.Spacer.Builder()
                                .setHeight(DimensionBuilders.dp(6f))
                                .build()
                        )
                        .addContent(buildPlaylistsRow(context, topPlaylists))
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
        topPlaylists: List<OfflineCollectionEntity>
    ): LayoutElementBuilders.LayoutElement {
        if (topPlaylists.isEmpty()) {
            return text(
                text = "Download playlists for 1-tap walk launch".layoutString,
                typography = Typography.LABEL_SMALL,
                color = colorScheme.onSurfaceVariant,
                maxLines = 2
            )
        }
        return buttonGroup(
            height = DimensionBuilders.dp(42f),
            spacing = 6f
        ) {
            topPlaylists.forEachIndexed { idx, playlist ->
                buttonGroupItem {
                    tileActionButton(
                        id = "playlist_$idx",
                        label = truncateLabel(playlist.title, 10),
                        clickable = launchClickable(
                            context = context,
                            id = "playlist_$idx",
                            action = TILE_ACTION_PLAY_PLAYLIST,
                            playlistKey = playlist.collectionKey
                        ),
                        filledPrimary = false
                    )
                }
            }
        }
    }

    private fun MaterialScope.tileActionButton(
        id: String,
        label: String,
        clickable: ModifiersBuilders.Clickable,
        filledPrimary: Boolean
    ): LayoutElementBuilders.LayoutElement = textButton(
        onClick = clickable,
        width = DimensionBuilders.expand(),
        height = DimensionBuilders.expand(),
        colors = if (filledPrimary) {
            ButtonColors(
                containerColor = colorScheme.primary,
                labelColor = colorScheme.onPrimary,
                iconColor = colorScheme.onPrimary,
                secondaryLabelColor = colorScheme.onPrimary
            )
        } else {
            ButtonColors(
                containerColor = colorScheme.surfaceContainerHigh,
                labelColor = colorScheme.onSurface,
                iconColor = colorScheme.onSurface,
                secondaryLabelColor = colorScheme.onSurfaceVariant
            )
        },
        labelContent = {
            text(
                text = label.layoutString,
                typography = Typography.LABEL_SMALL,
                color = if (filledPrimary) {
                    colorScheme.onPrimary
                } else {
                    colorScheme.onSurface
                },
                maxLines = 1
            )
        }
    )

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
                ActionBuilders.booleanExtra(true)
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
        private const val RESOURCES_VERSION = "2"
        private const val FRESHNESS_MS = 15 * 60 * 1000L

        const val EXTRA_TILE_ACTION = "extra_tile_action"
        const val EXTRA_TILE_PLAYLIST_KEY = "extra_tile_playlist_key"
        const val TILE_ACTION_RESUME = "resume"
        const val TILE_ACTION_SHUFFLE_OFFLINE = "shuffle_offline"
        const val TILE_ACTION_LIBRARY_RADIO = "library_radio"
        const val TILE_ACTION_PLAY_PLAYLIST = "play_playlist"

        internal fun truncateLabel(raw: String, maxChars: Int): String {
            val clean = raw.trim()
            return if (clean.length <= maxChars) clean else clean.take(maxChars - 1).trimEnd() + "…"
        }
    }
}
