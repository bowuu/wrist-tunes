package io.github.wristtunes.complication

import android.app.PendingIntent
import android.content.Intent
import android.graphics.drawable.Icon
import androidx.wear.watchface.complications.data.ComplicationData
import androidx.wear.watchface.complications.data.ComplicationType
import androidx.wear.watchface.complications.data.LongTextComplicationData
import androidx.wear.watchface.complications.data.MonochromaticImage
import androidx.wear.watchface.complications.data.MonochromaticImageComplicationData
import androidx.wear.watchface.complications.data.PlainComplicationText
import androidx.wear.watchface.complications.data.ShortTextComplicationData
import androidx.wear.watchface.complications.data.SmallImage
import androidx.wear.watchface.complications.data.SmallImageComplicationData
import androidx.wear.watchface.complications.data.SmallImageType
import androidx.wear.watchface.complications.datasource.ComplicationRequest
import androidx.wear.watchface.complications.datasource.SuspendingComplicationDataSourceService
import io.github.wristtunes.MainActivity
import io.github.wristtunes.R
import io.github.wristtunes.WristTunesApp
import io.github.wristtunes.playback.PlaybackService
import kotlinx.coroutines.flow.first

/**
 * Lightweight push-updated Watchface Complication showing the active or last-played track
 * title + play state, deep-linking straight into the watch Player screen on tap.
 */
class NowPlayingComplicationService : SuspendingComplicationDataSourceService() {

    private val app by lazy { application as WristTunesApp }

    override fun getPreviewData(type: ComplicationType): ComplicationData? =
        buildComplicationData(
            type = type,
            title = "Signal Dawn",
            artist = "Echo Harbor",
            isPlaying = true,
            tapAction = null
        )

    override suspend fun onComplicationRequest(request: ComplicationRequest): ComplicationData? {
        val live = app.container.playbackController.uiState.value
        val settings = app.container.settingsRepository.settingsFlow.first()
        val title = live.title
            .takeIf { live.hasActiveItem && it.isNotBlank() }
            ?: settings.lastPlayedTitle.ifBlank { "WristTunes" }
        val artist = live.artist
            .takeIf { live.hasActiveItem && it.isNotBlank() }
            ?: settings.lastPlayedArtist.ifBlank {
                if (settings.lastPlayedOfflineOnly) "Offline" else "Tap to listen"
            }

        val tapIntent = Intent(this, MainActivity::class.java).apply {
            action = PlaybackService.ACTION_OPEN_PLAYER
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(PlaybackService.EXTRA_OPEN_PLAYER, true)
        }
        val tapPendingIntent = PendingIntent.getActivity(
            this,
            REQUEST_CODE_OPEN_PLAYER,
            tapIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return buildComplicationData(
            type = request.complicationType,
            title = title,
            artist = artist,
            isPlaying = live.hasActiveItem && live.isPlaying,
            tapAction = tapPendingIntent
        )
    }

    private fun buildComplicationData(
        type: ComplicationType,
        title: String,
        artist: String,
        isPlaying: Boolean,
        tapAction: PendingIntent?
    ): ComplicationData? {
        val icon = Icon.createWithResource(this, R.drawable.ic_stat_wristtunes)
        val monoImage = MonochromaticImage.Builder(icon).build()
        val stateSymbol = if (isPlaying) "▶" else "⏸"
        val shortLabel = "$stateSymbol $title".let { if (it.length > 7) title.take(7) else it }
        val contentDesc = PlainComplicationText.Builder(
            if (isPlaying) "Playing $title by $artist" else "$title by $artist"
        ).build()

        return when (type) {
            ComplicationType.SHORT_TEXT -> ShortTextComplicationData.Builder(
                text = PlainComplicationText.Builder(shortLabel).build(),
                contentDescription = contentDesc
            )
                .setTitle(PlainComplicationText.Builder(stateSymbol).build())
                .setMonochromaticImage(monoImage)
                .setTapAction(tapAction)
                .build()

            ComplicationType.LONG_TEXT -> LongTextComplicationData.Builder(
                text = PlainComplicationText.Builder("$stateSymbol $title").build(),
                contentDescription = contentDesc
            )
                .setTitle(PlainComplicationText.Builder(artist).build())
                .setMonochromaticImage(monoImage)
                .setTapAction(tapAction)
                .build()

            ComplicationType.MONOCHROMATIC_IMAGE -> MonochromaticImageComplicationData.Builder(
                monochromaticImage = monoImage,
                contentDescription = contentDesc
            )
                .setTapAction(tapAction)
                .build()

            ComplicationType.SMALL_IMAGE -> SmallImageComplicationData.Builder(
                smallImage = SmallImage.Builder(icon, SmallImageType.ICON).build(),
                contentDescription = contentDesc
            )
                .setTapAction(tapAction)
                .build()

            else -> null
        }
    }

    companion object {
        private const val REQUEST_CODE_OPEN_PLAYER = 3001
    }
}
