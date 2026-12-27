package io.github.wristtunes.complication

import android.app.PendingIntent
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.Icon
import android.util.Log
import androidx.core.graphics.createBitmap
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
 * (`🟢 Track | Artist` / `⏸️ Track | Artist`) using high-contrast color emojis on text slots,
 * deep-linking straight into the watch Player screen.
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
        val monoImage = if (spec.includeMonochromaticImage) {
            val monoIcon = Icon.createWithResource(this, spec.monoIconRes)
            MonochromaticImage.Builder(monoIcon)
                .setAmbientImage(monoIcon)
                .build()
        } else {
            null
        }
        val smallImage = if (spec.includeSmallImage) {
            val colorIcon = Icon.createWithBitmap(if (isPlaying) playColorBitmap else pauseColorBitmap)
            val monoIcon = Icon.createWithResource(this, spec.monoIconRes)
            SmallImage.Builder(colorIcon, SmallImageType.ICON)
                .setAmbientImage(monoIcon)
                .build()
        } else {
            null
        }
        val contentDesc = PlainComplicationText.Builder(spec.contentDescription).build()

        return when (type) {
            ComplicationType.SHORT_TEXT -> ShortTextComplicationData.Builder(
                text = PlainComplicationText.Builder(spec.shortText).build(),
                contentDescription = contentDesc
            )
                .apply {
                    // Text slots carry 🟢 / ⏸️ inline; omit image fields so curved One UI Watch
                    // slots drop the monochrome waveform and image-capable slots don't duplicate it.
                    if (monoImage != null) setMonochromaticImage(monoImage)
                    if (smallImage != null) setSmallImage(smallImage)
                }
                .setTapAction(tapAction)
                .build()

            ComplicationType.LONG_TEXT -> LongTextComplicationData.Builder(
                text = PlainComplicationText.Builder(spec.longText).build(),
                contentDescription = contentDesc
            )
                .apply {
                    if (monoImage != null) setMonochromaticImage(monoImage)
                    if (smallImage != null) setSmallImage(smallImage)
                }
                .setTapAction(tapAction)
                .build()

            ComplicationType.MONOCHROMATIC_IMAGE -> MonochromaticImageComplicationData.Builder(
                monochromaticImage = requireNotNull(monoImage),
                contentDescription = contentDesc
            )
                .setTapAction(tapAction)
                .build()

            ComplicationType.SMALL_IMAGE -> SmallImageComplicationData.Builder(
                smallImage = requireNotNull(smallImage),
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
        private const val ICON_BITMAP_SIZE_PX = 64
        const val PLAY_ICON_COLOR_HEX = 0xFF4ADE80.toInt()
        const val PAUSE_ICON_COLOR_HEX = 0xFFFF6B57.toInt()

        // Cache explicit ARGB_8888 Bitmaps in memory so Watch Face Format cannot treat a
        // single-color vector drawable as a monochrome tint mask.
        private val playColorBitmap: Bitmap by lazy {
            renderPlayBitmap(ICON_BITMAP_SIZE_PX, PLAY_ICON_COLOR_HEX)
        }
        private val pauseColorBitmap: Bitmap by lazy {
            renderPauseBitmap(ICON_BITMAP_SIZE_PX, PAUSE_ICON_COLOR_HEX)
        }

        private fun renderPlayBitmap(sizePx: Int, color: Int): Bitmap {
            val bitmap = createBitmap(sizePx, sizePx)
            val canvas = Canvas(bitmap)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.color = color
                style = Paint.Style.FILL
            }
            val s = sizePx / 24f
            // Matches ic_complication_play_color.xml / ic_complication_play_mono.xml (viewport 24x24).
            val path = Path().apply {
                moveTo(8.0f * s, 5.8f * s)
                cubicTo(8.0f * s, 5.0f * s, 8.85f * s, 4.5f * s, 9.55f * s, 4.9f * s)
                lineTo(19.0f * s, 11.1f * s)
                cubicTo(19.65f * s, 11.5f * s, 19.65f * s, 12.5f * s, 19.0f * s, 12.9f * s)
                lineTo(9.55f * s, 19.1f * s)
                cubicTo(8.85f * s, 19.5f * s, 8.0f * s, 19.0f * s, 8.0f * s, 18.2f * s)
                close()
            }
            canvas.drawPath(path, paint)
            return bitmap
        }

        private fun renderPauseBitmap(sizePx: Int, color: Int): Bitmap {
            val bitmap = createBitmap(sizePx, sizePx)
            val canvas = Canvas(bitmap)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.color = color
                style = Paint.Style.FILL
            }
            val s = sizePx / 24f
            // Slim 3.5dp bars with a 6dp gap matching ic_complication_pause_color.xml (viewport 24x24).
            val radius = 1.5f * s
            canvas.drawRoundRect(RectF(5.5f * s, 5f * s, 9.0f * s, 19f * s), radius, radius, paint)
            canvas.drawRoundRect(RectF(15.0f * s, 5f * s, 18.5f * s, 19f * s), radius, radius, paint)
            return bitmap
        }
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
 * Tap action opens the Player screen (status display, not a play/pause toggle), so state cues
 * reflect current playback state: Play when playing, Pause when paused.
 * Text slots omit both `SmallImage` and `MonochromaticImage` and embed color emoji glyphs
 * (`\uD83D\uDFE2` / `\u23F8\uFE0F`) directly in text so One UI Watch curved slots render distinct
 * high-contrast colors/shapes without wasting horizontal space on a monochrome waveform icon or
 * duplicating the icon on watchfaces that bind `SmallImage`.
 */
internal object ComplicationMapper {
    fun map(
        type: ComplicationType,
        title: String,
        artist: String,
        isPlaying: Boolean
    ): ComplicationVisualSpec? {
        val (includeSmallImage, includeMonochromaticImage) = when (type) {
            ComplicationType.LONG_TEXT -> false to false
            ComplicationType.SHORT_TEXT -> false to false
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
            monochromaticIconRes = monoIconRes,
            includeSmallImage = includeSmallImage,
            includeMonochromaticImage = includeMonochromaticImage
        )
    }
}

internal object ComplicationTextFormatter {
    // Distinct color/shape emojis (🟢 playing, ⏸️ paused) since Samsung renders ▶️/⏸️ as matching orange squares
    // and 🟥 shows a harsh glossy top edge.
    const val PLAYING_EMOJI = "\uD83D\uDFE2"
    const val PAUSED_EMOJI = "\u23F8\uFE0F"
    const val SEPARATOR = " | "

    fun format(
        title: String,
        artist: String,
        isPlaying: Boolean
    ): ComplicationTextPayload {
        val cleanTitle = title.trim().ifBlank { "WristTunes" }
        val cleanArtist = artist.trim()
        val stateEmoji = if (isPlaying) PLAYING_EMOJI else PAUSED_EMOJI
        // Keep shortTitle null so One UI Watch curved slots do not insert a "/" or duplicate the icon.
        // Pass the full "Track | Artist" string with no early truncation so the watchface fills the slot.
        val combined = if (cleanArtist.isNotEmpty()) {
            "$stateEmoji $cleanTitle$SEPARATOR$cleanArtist"
        } else {
            "$stateEmoji $cleanTitle"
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
