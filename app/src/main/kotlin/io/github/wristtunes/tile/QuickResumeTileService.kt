package io.github.wristtunes.tile

import android.content.Context
import androidx.wear.protolayout.ActionBuilders
import androidx.wear.protolayout.ColorBuilders
import androidx.wear.protolayout.DimensionBuilders
import androidx.wear.protolayout.LayoutElementBuilders
import androidx.wear.protolayout.ModifiersBuilders
import androidx.wear.protolayout.ResourceBuilders
import androidx.wear.protolayout.TimelineBuilders
import androidx.wear.protolayout.material.Colors
import androidx.wear.protolayout.material.CompactChip
import androidx.wear.protolayout.material.Text
import androidx.wear.protolayout.material.Typography
import androidx.wear.protolayout.material.layouts.PrimaryLayout
import androidx.wear.tiles.RequestBuilders
import androidx.wear.tiles.TileBuilders
import com.google.android.horologist.tiles.SuspendingTileService
import io.github.wristtunes.MainActivity
import io.github.wristtunes.WristTunesApp
import io.github.wristtunes.playback.PlaybackService
import kotlinx.coroutines.flow.first

/**
 * Quick Resume Tile providing 1-tap access back to the last played offline or streaming track.
 */
class QuickResumeTileService : SuspendingTileService() {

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
        val offlineCount = app.container.offlineRepository.downloadedKeysFlow.first().size
        val title = settings.lastPlayedTitle.ifBlank { "WristTunes" }
        val subtitle = when {
            settings.lastPlayedArtist.isNotBlank() && settings.lastPlayedOfflineOnly ->
                "${settings.lastPlayedArtist} · Offline"
            settings.lastPlayedArtist.isNotBlank() -> settings.lastPlayedArtist
            offlineCount == 1 -> "1 track offline"
            offlineCount > 1 -> "$offlineCount tracks offline"
            else -> "Ready to listen"
        }

        val layout = buildLayout(this, title, subtitle, requestParams.deviceConfiguration)

        return TileBuilders.Tile.Builder()
            .setResourcesVersion(RESOURCES_VERSION)
            .setFreshnessIntervalMillis(FRESHNESS_MS)
            .setTileTimeline(
                TimelineBuilders.Timeline.Builder()
                    .addTimelineEntry(
                        TimelineBuilders.TimelineEntry.Builder()
                            .setLayout(
                                LayoutElementBuilders.Layout.Builder()
                                    .setRoot(layout)
                                    .build()
                            )
                            .build()
                    )
                    .build()
            )
            .build()
    }

    private fun buildLayout(
        context: Context,
        title: String,
        subtitle: String,
        deviceParams: androidx.wear.protolayout.DeviceParametersBuilders.DeviceParameters
    ): LayoutElementBuilders.LayoutElement {
        val launchAction = ActionBuilders.LaunchAction.Builder()
            .setAndroidActivity(
                ActionBuilders.AndroidActivity.Builder()
                    .setPackageName(context.packageName)
                    .setClassName(MainActivity::class.java.name)
                    .addKeyToExtraMapping(
                        PlaybackService.EXTRA_OPEN_PLAYER,
                        ActionBuilders.booleanExtra(true)
                    )
                    .build()
            )
            .build()

        val clickable = ModifiersBuilders.Clickable.Builder()
            .setId("open_player")
            .setOnClick(launchAction)
            .build()

        val colors = Colors(
            /* primary = */ 0xFF2DD4BF.toInt(),
            /* onPrimary = */ 0xFF042F2E.toInt(),
            /* surface = */ 0xFF161D24.toInt(),
            /* onSurface = */ 0xFFF8FAFC.toInt()
        )

        val content = LayoutElementBuilders.Column.Builder()
            .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_CENTER)
            .addContent(
                Text.Builder(context, title)
                    .setTypography(Typography.TYPOGRAPHY_TITLE3)
                    .setColor(ColorBuilders.argb(0xFFF8FAFC.toInt()))
                    .setMaxLines(2)
                    .build()
            )
            .addContent(
                LayoutElementBuilders.Spacer.Builder()
                    .setHeight(DimensionBuilders.dp(4f))
                    .build()
            )
            .addContent(
                Text.Builder(context, subtitle)
                    .setTypography(Typography.TYPOGRAPHY_CAPTION1)
                    .setColor(ColorBuilders.argb(0xFF94A3B8.toInt()))
                    .setMaxLines(1)
                    .build()
            )
            .build()

        return PrimaryLayout.Builder(deviceParams)
            .setResponsiveContentInsetEnabled(true)
            .setPrimaryLabelTextContent(
                Text.Builder(context, "QUICK RESUME")
                    .setTypography(Typography.TYPOGRAPHY_CAPTION2)
                    .setColor(ColorBuilders.argb(0xFF2DD4BF.toInt()))
                    .build()
            )
            .setContent(content)
            .setPrimaryChipContent(
                CompactChip.Builder(context, "Open Player", clickable, deviceParams)
                    .setChipColors(
                        androidx.wear.protolayout.material.ChipColors.primaryChipColors(colors)
                    )
                    .build()
            )
            .build()
    }

    companion object {
        private const val RESOURCES_VERSION = "1"
        private const val FRESHNESS_MS = 15 * 60 * 1000L
    }
}
