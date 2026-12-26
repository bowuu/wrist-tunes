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
        val hasTrack = (live.hasActiveItem && live.title.isNotBlank()) || settings.lastPlayedTitle.isNotBlank()
        val title = live.title
            .takeIf { live.hasActiveItem && it.isNotBlank() }
            ?: settings.lastPlayedTitle.ifBlank { "WristTunes" }
        val artist = if (hasTrack) {
            live.artist
                .takeIf { live.hasActiveItem && it.isNotBlank() }
                ?: settings.lastPlayedArtist
        } else {
            ""
        }

        val tapIntent = Intent(this, MainActivity::class.java).apply {
            action = PlaybackService.ACTION_OPEN_PLAYER
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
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
        val spec = ComplicationMapper.map(
            type = type,
            title = title,
            artist = artist,
            isPlaying = isPlaying
        ) ?: return null
        val colorIcon = Icon.createWithResource(this, spec.colorIconRes)
        val monoIcon = Icon.createWithResource(this, spec.monoIconRes)
        val monoImage = MonochromaticImage.Builder(monoIcon).build()
        val smallImage = SmallImage.Builder(colorIcon, SmallImageType.ICON)
            .setAmbientImage(monoIcon)
            .build()
        val contentDesc = PlainComplicationText.Builder(spec.contentDescription).build()

        return when (type) {
            ComplicationType.SHORT_TEXT -> ShortTextComplicationData.Builder(
                text = PlainComplicationText.Builder(spec.shortText).build(),
                contentDescription = contentDesc
            )
                .apply {
                    if (spec.includeMonochromaticImage) setMonochromaticImage(monoImage)
                    if (spec.includeSmallImage) setSmallImage(smallImage)
                }
                .setTapAction(tapAction)
                .build()

            ComplicationType.LONG_TEXT -> LongTextComplicationData.Builder(
                text = PlainComplicationText.Builder(spec.longText).build(),
                contentDescription = contentDesc
            )
                .apply {
                    // Omit monochromaticImage on LONG_TEXT so Samsung One UI Watch renders full-color SmallImage.
                    if (spec.includeMonochromaticImage) setMonochromaticImage(monoImage)
                    if (spec.includeSmallImage) setSmallImage(smallImage)
                }
                .setTapAction(tapAction)
                .build()

            ComplicationType.MONOCHROMATIC_IMAGE -> MonochromaticImageComplicationData.Builder(
                monochromaticImage = monoImage,
                contentDescription = contentDesc
            )
                .setTapAction(tapAction)
                .build()

            ComplicationType.SMALL_IMAGE -> SmallImageComplicationData.Builder(
                smallImage = smallImage,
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

internal data class ComplicationTextPayload(
    val shortText: String,
    val shortTitle: String?,
    val longText: String,
    val contentDescription: String
)

internal data class ComplicationVisualSpec(
    val type: ComplicationType,
    val shortText: String,
    val longText: String,
    val contentDescription: String,
    val colorIconRes: Int,
    val monoIconRes: Int,
    val includeSmallImage: Boolean,
    val includeMonochromaticImage: Boolean
)

/**
 * Pure mapper used by [NowPlayingComplicationService].
 * Tap action opens the Player screen (status display, not a play/pause toggle), so icons
 * reflect current playback state: green Play when playing, red Pause when paused.
 */
internal object ComplicationMapper {
    fun map(
        type: ComplicationType,
        title: String,
        artist: String,
        isPlaying: Boolean
    ): ComplicationVisualSpec? {
        val (includeSmallImage, includeMonochromaticImage) = when (type) {
            ComplicationType.LONG_TEXT -> true to false
            ComplicationType.SHORT_TEXT -> true to true
            ComplicationType.SMALL_IMAGE -> true to false
            ComplicationType.MONOCHROMATIC_IMAGE -> false to true
            else -> return null
        }
        val payload = ComplicationTextFormatter.format(
            title = title,
            artist = artist,
            isPlaying = isPlaying
        )
        val colorIconRes = if (isPlaying) {
            R.drawable.ic_complication_play_color
        } else {
            R.drawable.ic_complication_pause_color
        }
        val monoIconRes = if (isPlaying) {
            R.drawable.ic_complication_play_mono
        } else {
            R.drawable.ic_complication_pause_mono
        }
        return ComplicationVisualSpec(
            type = type,
            shortText = payload.shortText,
            longText = payload.longText,
            contentDescription = payload.contentDescription,
            colorIconRes = colorIconRes,
            monoIconRes = monoIconRes,
            includeSmallImage = includeSmallImage,
            includeMonochromaticImage = includeMonochromaticImage
        )
    }
}

internal object ComplicationTextFormatter {
    fun format(
        title: String,
        artist: String,
        isPlaying: Boolean
    ): ComplicationTextPayload {
        val cleanTitle = title.trim().ifBlank { "WristTunes" }
        val cleanArtist = artist.trim()
        val shortText = cleanTitle
        val longText = if (cleanArtist.isNotEmpty()) {
            "$cleanTitle • $cleanArtist"
        } else {
            cleanTitle
        }
        val contentDescription = buildString {
            append(if (isPlaying) "Playing " else "Paused ")
            append(cleanTitle)
            if (cleanArtist.isNotEmpty()) {
                append(" by ")
                append(cleanArtist)
            }
        }
        return ComplicationTextPayload(
            shortText = shortText,
            shortTitle = null,
            longText = longText,
            contentDescription = contentDescription
        )
    }
}
