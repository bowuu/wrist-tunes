package io.github.wristtunes.complication

import android.app.PendingIntent
import android.content.Intent
import android.graphics.drawable.Icon
import android.util.Log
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
import java.util.concurrent.atomic.AtomicReference

/**
 * In-memory snapshot updated synchronously by [PlaybackService] before notifying the
 * complication host so async DataStore writes or lagging MediaController callbacks never
 * cause stale Play/Pause or track-title renders.
 */
data class NowPlayingSnapshot(
    val hasActiveItem: Boolean,
    val title: String,
    val artist: String,
    val isPlaying: Boolean
)

object NowPlayingSnapshotHolder {
    private val current = AtomicReference<NowPlayingSnapshot?>(null)

    fun update(snapshot: NowPlayingSnapshot) {
        current.set(snapshot)
    }

    fun get(): NowPlayingSnapshot? = current.get()

    fun clear() {
        current.set(null)
    }
}

/**
 * Deduplicates complication push requests by `(title, artist, isPlaying)` so Wear OS does
 * not throttle redundant identical broadcasts while genuine state flips are always delivered.
 */
class ComplicationUpdateDeduplicator {
    private data class Key(val title: String, val artist: String, val isPlaying: Boolean)

    private val last = AtomicReference<Key?>(null)

    fun shouldDispatch(snapshot: NowPlayingSnapshot, force: Boolean = false): Boolean {
        val next = Key(
            title = snapshot.title.trim(),
            artist = snapshot.artist.trim(),
            isPlaying = snapshot.isPlaying
        )
        if (force) {
            last.set(next)
            return true
        }
        while (true) {
            val prev = last.get()
            if (prev == next) return false
            if (last.compareAndSet(prev, next)) return true
        }
    }

    fun reset() {
        last.set(null)
    }
}

/**
 * Lightweight push-updated Watchface Complication showing the active or last-played track
 * (`Track • Artist`) + packaged green Play / coral-red Pause state icons, deep-linking straight
 * into the watch Player screen.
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
        val snapshot = NowPlayingSnapshotHolder.get()
        val live = app.container.playbackController.uiState.value
        val settings = app.container.settingsRepository.settingsFlow.first()

        val title: String
        val artist: String
        val isPlaying: Boolean

        when {
            snapshot != null && snapshot.hasActiveItem && snapshot.title.isNotBlank() -> {
                title = snapshot.title
                artist = snapshot.artist
                isPlaying = snapshot.isPlaying
            }
            live.hasActiveItem && live.title.isNotBlank() -> {
                title = live.title
                artist = live.artist
                isPlaying = live.isPlaying
            }
            settings.lastPlayedTitle.isNotBlank() -> {
                title = settings.lastPlayedTitle
                artist = settings.lastPlayedArtist
                isPlaying = false
            }
            else -> {
                title = "WristTunes"
                artist = ""
                isPlaying = false
            }
        }

        Log.d(
            TAG,
            "onComplicationRequest type=${request.complicationType} playing=$isPlaying title=$title"
        )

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
            isPlaying = isPlaying,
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
        val monoSlotIcon = Icon.createWithResource(this, spec.monochromaticIconRes)
        val monoImage = MonochromaticImage.Builder(monoSlotIcon)
            .setAmbientImage(monoIcon)
            .build()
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
        private const val TAG = "WristTunesComplication"
        private const val REQUEST_CODE_OPEN_PLAYER = 3001
        const val PLAY_ICON_COLOR_HEX = 0xFF4ADE80.toInt()
        const val PAUSE_ICON_COLOR_HEX = 0xFFFF6B57.toInt()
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
    val monochromaticIconRes: Int,
    val includeSmallImage: Boolean,
    val includeMonochromaticImage: Boolean
)

/**
 * Pure mapper used by [NowPlayingComplicationService].
 * Tap action opens the Player screen (status display, not a play/pause toggle), so icons
 * reflect current playback state: vibrant green Play when playing, coral-red Pause when paused.
 * Both `SmallImage` and `MonochromaticImage` are always populated on text slots using packaged
 * drawable resources so watchfaces that bind either slot never drop the icon.
 */
internal object ComplicationMapper {
    fun map(
        type: ComplicationType,
        title: String,
        artist: String,
        isPlaying: Boolean
    ): ComplicationVisualSpec? {
        val (includeSmallImage, includeMonochromaticImage) = when (type) {
            ComplicationType.LONG_TEXT -> true to true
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
        // Supply the colored vector resource in MonochromaticImage on text slots so untinted
        // One UI Watch curved slots render color directly, while tinted slots fall back cleanly
        // to the same crisp silhouette (and ambient mode always uses monoIconRes).
        val monochromaticIconRes = if (type == ComplicationType.MONOCHROMATIC_IMAGE) {
            monoIconRes
        } else {
            colorIconRes
        }
        return ComplicationVisualSpec(
            type = type,
            shortText = payload.shortText,
            longText = payload.longText,
            contentDescription = payload.contentDescription,
            colorIconRes = colorIconRes,
            monoIconRes = monoIconRes,
            monochromaticIconRes = monochromaticIconRes,
            includeSmallImage = includeSmallImage,
            includeMonochromaticImage = includeMonochromaticImage
        )
    }
}

internal object ComplicationTextFormatter {
    const val SEPARATOR = " • "

    fun format(
        title: String,
        artist: String,
        isPlaying: Boolean
    ): ComplicationTextPayload {
        val cleanTitle = title.trim().ifBlank { "WristTunes" }
        val cleanArtist = artist.trim()
        // Pass the full "Track • Artist" string with no early truncation so the watchface fills
        // the entire curved slot and ellipsizes cleanly at its physical boundary. The bullet
        // separator avoids blending into 'I'/'l' on curved watchface fonts.
        val combined = if (cleanArtist.isNotEmpty()) {
            "$cleanTitle$SEPARATOR$cleanArtist"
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
            shortText = combined,
            shortTitle = null,
            longText = combined,
            contentDescription = contentDescription
        )
    }
}
