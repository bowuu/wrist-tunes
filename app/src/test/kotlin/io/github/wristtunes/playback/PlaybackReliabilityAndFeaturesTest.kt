package io.github.wristtunes.playback

import android.media.AudioDeviceInfo
import android.os.Build
import androidx.datastore.preferences.core.mutablePreferencesOf
import androidx.media3.common.C
import androidx.media3.common.ParserException
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.FileDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.sqlite.db.SupportSQLiteDatabase
import io.github.wristtunes.data.api.MediaUrlBuilder
import io.github.wristtunes.data.model.AppSettings
import io.github.wristtunes.data.model.MediaTrack
import io.github.wristtunes.data.model.StreamQuality
import io.github.wristtunes.data.network.NetworkTransport
import io.github.wristtunes.data.update.AvailableUpdate
import io.github.wristtunes.data.update.UpdateDownloadTransportPolicy
import io.github.wristtunes.data.update.UpdateState
import kotlinx.coroutines.CancellationException
import java.io.IOException
import java.net.SocketTimeoutException
import io.github.wristtunes.data.offline.OfflineCollectionEntity
import io.github.wristtunes.data.offline.StorageGuard
import io.github.wristtunes.data.offline.WristTunesDatabase
import io.github.wristtunes.data.settings.SettingsRepository
import io.github.wristtunes.tile.TilePlaylistSelector
import io.github.wristtunes.ui.util.AlphabetIndexer
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Proxy

@OptIn(ExperimentalCoroutinesApi::class)
class PlaybackReliabilityAndFeaturesTest {

    @Test
    fun `playback intent policy treats buffering as playing and idle or ended as paused`() {
        assertTrue(PlaybackIntentPolicy.isEffectivelyPlaying(playWhenReady = true, playbackState = Player.STATE_READY))
        assertTrue(PlaybackIntentPolicy.isEffectivelyPlaying(playWhenReady = true, playbackState = Player.STATE_BUFFERING))
        assertFalse(PlaybackIntentPolicy.isEffectivelyPlaying(playWhenReady = false, playbackState = Player.STATE_READY))
        assertFalse(PlaybackIntentPolicy.isEffectivelyPlaying(playWhenReady = false, playbackState = Player.STATE_BUFFERING))
        assertFalse(PlaybackIntentPolicy.isEffectivelyPlaying(playWhenReady = true, playbackState = Player.STATE_IDLE))
        assertFalse(PlaybackIntentPolicy.isEffectivelyPlaying(playWhenReady = true, playbackState = Player.STATE_ENDED))
    }

    @Test
    fun `auth failure helper detects HTTP 401 and 403 and ignores transient or 404 errors`() {
        assertTrue(PlaybackServiceHelpers.isAuthFailureHttpCode(401))
        assertTrue(PlaybackServiceHelpers.isAuthFailureHttpCode(403))
        assertFalse(PlaybackServiceHelpers.isAuthFailureHttpCode(400))
        assertFalse(PlaybackServiceHelpers.isAuthFailureHttpCode(404))
        assertFalse(PlaybackServiceHelpers.isAuthFailureHttpCode(502))
        assertFalse(PlaybackServiceHelpers.isAuthFailureError(listOf(IOException("timeout"))))
        assertFalse(PlaybackServiceHelpers.isAuthFailureError(emptyList()))
    }

    @Test
    fun `network retry backoff ramps exponentially and caps at max attempts`() {
        assertEquals(1_000L, NetworkRetryBackoff.delayForAttemptMs(0))
        assertEquals(2_000L, NetworkRetryBackoff.delayForAttemptMs(1))
        assertEquals(4_000L, NetworkRetryBackoff.delayForAttemptMs(2))
        assertEquals(8_000L, NetworkRetryBackoff.delayForAttemptMs(3))
        assertNull(NetworkRetryBackoff.delayForAttemptMs(4))
        assertNull(NetworkRetryBackoff.delayForAttemptMs(-1))
    }

    @Test
    fun `audio routing guard distinguishes speaker from bluetooth and wired outputs`() {
        assertTrue(AudioRoutingGuard.shouldPromptSpeakerGuard(requireBluetooth = true, hasExternalOutput = false))
        assertFalse(AudioRoutingGuard.shouldPromptSpeakerGuard(requireBluetooth = true, hasExternalOutput = true))
        assertFalse(AudioRoutingGuard.shouldPromptSpeakerGuard(requireBluetooth = false, hasExternalOutput = false))

        assertTrue(AudioRoutingGuard.isExternalOutputType(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, Build.VERSION_CODES.R))
        assertTrue(AudioRoutingGuard.isExternalOutputType(AudioDeviceInfo.TYPE_BLUETOOTH_SCO, Build.VERSION_CODES.R))
        assertTrue(AudioRoutingGuard.isExternalOutputType(AudioDeviceInfo.TYPE_WIRED_HEADPHONES, Build.VERSION_CODES.R))
        assertFalse(AudioRoutingGuard.isExternalOutputType(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, Build.VERSION_CODES.S))
        assertTrue(AudioRoutingGuard.isExternalOutputType(AudioDeviceInfo.TYPE_BLE_HEADSET, Build.VERSION_CODES.S))
        assertFalse(AudioRoutingGuard.isExternalOutputType(AudioDeviceInfo.TYPE_BLE_HEADSET, Build.VERSION_CODES.R))
    }

    @Test
    fun `wifi only download guard defaults true and blocks cellular only when enabled`() {
        assertTrue(AppSettings().downloadOnWifiOnly)
        val prefs = mutablePreferencesOf()
        assertTrue(SettingsRepository.readDownloadOnWifiOnly(prefs))
        SettingsRepository.writeDownloadOnWifiOnly(prefs, false)
        assertFalse(SettingsRepository.readDownloadOnWifiOnly(prefs))

        assertTrue(StorageGuard.isBlockedByWifiOnly(isCellular = true, isWifi = false, wifiOnlyEnabled = true))
        assertFalse(StorageGuard.isBlockedByWifiOnly(isCellular = true, isWifi = true, wifiOnlyEnabled = true))
        assertFalse(StorageGuard.isBlockedByWifiOnly(isCellular = false, isWifi = false, wifiOnlyEnabled = true))
        assertFalse(StorageGuard.isBlockedByWifiOnly(isCellular = true, isWifi = false, wifiOnlyEnabled = false))
    }

    @Test
    fun `tile playlist selector prefers pinned playlists then recent downloaded playlists`() {
        val offline = listOf(
            OfflineCollectionEntity("playlist:10", "playlist", "Old Downloaded", "10", createdAtEpochMs = 100L),
            OfflineCollectionEntity("playlist:20", "playlist", "Newest Downloaded", "20", createdAtEpochMs = 500L),
            OfflineCollectionEntity("album:99", "album", "Some Album", "Artist", createdAtEpochMs = 999L)
        )

        val withPinned = TilePlaylistSelector.selectPlaylists(
            pinnedKeys = setOf("30", "10"),
            pinnedTitles = mapOf("30" to "Cloud Pin"),
            offlineCollections = offline,
            maxItems = 2
        )
        assertEquals(listOf("Cloud Pin", "Old Downloaded"), withPinned.map { it.title })
        assertEquals(listOf("30", "10"), withPinned.map { it.playlistKey })

        val onePinned = TilePlaylistSelector.selectPlaylists(
            pinnedKeys = setOf("10"),
            pinnedTitles = emptyMap(),
            offlineCollections = offline,
            maxItems = 2
        )
        assertEquals(listOf("10", "20"), onePinned.map { it.playlistKey })

        val noPinned = TilePlaylistSelector.selectPlaylists(
            pinnedKeys = emptySet(),
            pinnedTitles = emptyMap(),
            offlineCollections = offline,
            maxItems = 2
        )
        assertEquals(listOf("20", "10"), noPinned.map { it.playlistKey })

        val empty = TilePlaylistSelector.selectPlaylists(
            pinnedKeys = emptySet(),
            pinnedTitles = emptyMap(),
            offlineCollections = emptyList(),
            maxItems = 2
        )
        assertTrue(empty.isEmpty())
    }

    @Test
    fun `sleep timer counts down expires cleanly handles end of track and cancels without firing`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = TestScope(dispatcher)
        var nowMs = 1_000L
        var expiredCount = 0
        val controller = SleepTimerController(
            scope = scope,
            clockMs = { nowMs },
            tickIntervalMs = 1_000L
        )
        controller.setOnExpireListener { expiredCount++ }

        controller.start(SleepTimerPreset.MIN_15)
        assertTrue(controller.state.value.isActive)
        assertEquals("15:00", controller.state.value.formattedBadge())

        nowMs += 5_000L
        assertFalse(controller.checkExpiryNow())
        assertEquals("14:55", controller.state.value.formattedBadge())

        nowMs += 15 * 60_000L
        assertTrue(controller.checkExpiryNow())
        assertEquals(1, expiredCount)
        assertFalse(controller.state.value.isActive)

        // End of track mode pauses only on track boundary.
        controller.start(SleepTimerPreset.END_OF_TRACK)
        assertEquals("End of track", controller.state.value.formattedBadge())
        assertTrue(controller.onTrackBoundary())
        assertEquals(2, expiredCount)
        assertFalse(controller.state.value.isActive)
        assertFalse(controller.onTrackBoundary())

        // Cancel stops pending timed expiry cleanly.
        controller.start(SleepTimerPreset.MIN_15)
        controller.cancel()
        nowMs += 20 * 60_000L
        advanceTimeBy(1_000L)
        runCurrent()
        assertEquals(2, expiredCount)
        assertFalse(controller.state.value.isActive)
    }

    @Test
    fun `alphabet indexer groups letters sorted with hash last and preserves header offset`() {
        val titles = listOf("Zebra", "alpha", "123 Beats", "Beta", "ambient", "gamma")
        val targets = AlphabetIndexer.buildTargets(titles, headerOffset = 3)
        assertEquals(listOf("A", "B", "G", "Z", "#"), targets.map { it.label })
        assertEquals(listOf(4, 6, 8, 3, 5), targets.map { it.itemIndex })
    }

    @Test
    fun `room migration 3 to 4 creates recent_played_tracks non-destructively`() {
        val executedSql = mutableListOf<String>()
        val fakeDb = Proxy.newProxyInstance(
            SupportSQLiteDatabase::class.java.classLoader,
            arrayOf(SupportSQLiteDatabase::class.java)
        ) { _, method, args ->
            if (method.name == "execSQL" && args != null && args.isNotEmpty()) {
                executedSql.add(args[0] as String)
            }
            null
        } as SupportSQLiteDatabase

        WristTunesDatabase.MIGRATION_3_4.migrate(fakeDb)

        assertEquals(1, executedSql.size)
        val sql = executedSql.first()
        assertTrue(sql.contains("CREATE TABLE IF NOT EXISTS `recent_played_tracks`"))
        assertFalse(sql.contains("DROP TABLE", ignoreCase = true))
        assertFalse(sql.contains("DELETE FROM", ignoreCase = true))
    }

    @androidx.annotation.OptIn(UnstableApi::class)
    @Test
    fun `load error policy skips retries for non-retryable http 4xx and file errors`() {
        assertFalse(NetworkRetryBackoff.isRetryableHttpCode(400))
        assertFalse(NetworkRetryBackoff.isRetryableHttpCode(401))
        assertFalse(NetworkRetryBackoff.isRetryableHttpCode(403))
        assertFalse(NetworkRetryBackoff.isRetryableHttpCode(404))
        assertFalse(NetworkRetryBackoff.isRetryableHttpCode(405))
        assertFalse(NetworkRetryBackoff.isRetryableHttpCode(410))
        assertTrue(NetworkRetryBackoff.isRetryableHttpCode(500))
        assertTrue(NetworkRetryBackoff.isRetryableHttpCode(502))
        assertTrue(NetworkRetryBackoff.isRetryableHttpCode(503))
        assertTrue(NetworkRetryBackoff.isRetryableHttpCode(504))

        val localErr = FileDataSource.FileDataSourceException(IOException("missing"), 0)
        assertFalse(NetworkRetryBackoff.isRetryableLoadError(localErr))
        assertTrue(NetworkRetryBackoff.isRetryableLoadError(IOException("socket reset")))
        assertTrue(NetworkRetryBackoff.isRetryableLoadError(null))

        val parseErr = ParserException.createForMalformedContainer("corrupt ogg", null)
        assertFalse(NetworkRetryBackoff.isRetryableLoadError(parseErr))
        assertFalse(
            PlaybackServiceHelpers.isFailoverEligibleError(
                errorCode = PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
                causes = listOf(parseErr),
                failoverHttpCodes = setOf(502, 503, 504)
            )
        )
        assertTrue(
            PlaybackServiceHelpers.isFailoverEligibleError(
                errorCode = PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
                causes = listOf(IOException("reset")),
                failoverHttpCodes = setOf(502, 503, 504)
            )
        )
    }

    @Test
    fun `transcode offset rewrite and clear preserve clean urls and compute effective position`() {
        val original = "https://host.example.test:32400/music/:/transcode/universal/start.ogg?path=%2Flibrary%2Fmetadata%2F1&session=wt-1-192&maxAudioBitrate=192"
        val rewritten = MediaUrlBuilder.withTranscodeOffsetAndFreshSession(original, positionMs = 48_900L, sessionId = "s-new")
        assertTrue(rewritten != null)
        assertTrue(rewritten!!.first.contains("offset=48"))
        assertTrue(rewritten.first.contains("session=s-new"))
        assertFalse(rewritten.first.contains("X-Plex-Token"))
        assertEquals(48_000L, rewritten.second)

        val cleared = MediaUrlBuilder.clearTranscodeOffset(rewritten.first, sessionId = "s-clean")
        assertTrue(cleared != null)
        assertFalse(cleared!!.contains("offset="))
        assertTrue(cleared.contains("session=s-clean"))

        assertNull(MediaUrlBuilder.withTranscodeOffsetAndFreshSession("https://host.example.test:32400/library/parts/1/file.mp3", 30_000L, "s2"))
        assertEquals(52_500L, PlaybackPositionResolver.effectivePositionMs(playerPositionMs = 4_500L, streamOffsetMs = 48_000L))
        assertEquals(0L, PlaybackPositionResolver.effectivePositionMs(playerPositionMs = -100L, streamOffsetMs = -50L))
    }

    @Test
    fun `queue batch planner chunks 1000 items safely and reconstructs exact order`() {
        val items = (0 until 1_000).toList()
        val appendChunks = QueueBatchPlanner.splitForAppend(items, batchSize = 80)
        assertTrue(appendChunks.all { it.size <= 80 })
        assertEquals(items, appendChunks.flatten())

        for (startIdx in listOf(0, 482, 999)) {
            val plan = QueueBatchPlanner.splitForSet(items, startIndex = startIdx, batchSize = 80)
            assertTrue(plan.initialChunk.size <= 80)
            assertTrue(plan.prefixChunksToPrepend.all { it.size <= 80 })
            assertTrue(plan.suffixChunksToAppend.all { it.size <= 80 })

            val reconstructed = plan.initialChunk.toMutableList()
            for (prefix in plan.prefixChunksToPrepend) {
                reconstructed.addAll(0, prefix)
            }
            for (suffix in plan.suffixChunksToAppend) {
                reconstructed.addAll(suffix)
            }
            assertEquals("Order mismatch for startIdx=$startIdx", items, reconstructed)
            assertEquals(startIdx, reconstructed[startIdx])
        }
    }

    @Test
    fun `media url builder replaces transcode session id cleanly without adding tokens`() {
        val original = "https://host.example.test:32400/music/:/transcode/universal/start.ogg?path=%2Flibrary%2Fmetadata%2F1&session=wt-1-192&maxAudioBitrate=192"
        assertTrue(MediaUrlBuilder.isUniversalTranscodeUrl(original))
        assertFalse(MediaUrlBuilder.isUniversalTranscodeUrl("https://host.example.test:32400/library/parts/1/file.flac"))

        val refreshed = MediaUrlBuilder.replaceQueryParameter(original, "session", "fresh-uuid-42")
        assertTrue(refreshed != null)
        assertTrue(refreshed!!.contains("session=fresh-uuid-42"))
        assertFalse(refreshed.contains("wt-1-192"))
        assertTrue(refreshed.contains("maxAudioBitrate=192"))
        assertFalse(refreshed.contains("X-Plex-Token"))
        assertNull(MediaUrlBuilder.replaceQueryParameter("file:///offline/1.ogg", "session", "x"))
    }

    @androidx.annotation.OptIn(UnstableApi::class)
    @Test
    fun `shouldRetryLoadError disables loader retries for live transcode urls and preserves direct play rules`() {
        val opusUrl = "https://host.example.test:32400/music/:/transcode/universal/start.ogg?path=%2Flibrary%2Fmetadata%2F1&session=s1"
        val mp3Url = "https://host.example.test:32400/music/:/transcode/universal/start.mp3?path=%2Flibrary%2Fmetadata%2F1&session=s2"
        val mixedCaseTranscodeUrl = "https://host.example.test:32400/MUSIC/:/Transcode/Universal/start.ogg?path=%2Flibrary%2Fmetadata%2F1&session=s3"
        val directUrl = "https://host.example.test:32400/library/parts/1/file.flac"

        val ioErr = IOException("connection reset")
        val timeoutErr = SocketTimeoutException("read timed out")
        // Android stub jar returns null for Uri.EMPTY in plain JVM tests, so construct
        // InvalidResponseCodeException via reflection with a null DataSpec (no Unsafe needed).
        val invalidResponseCtor = HttpDataSource.InvalidResponseCodeException::class.java.getConstructor(
            Int::class.javaPrimitiveType,
            String::class.java,
            IOException::class.java,
            Map::class.java,
            androidx.media3.datasource.DataSpec::class.java,
            ByteArray::class.java
        )
        fun httpErr(code: Int): HttpDataSource.InvalidResponseCodeException =
            invalidResponseCtor.newInstance(
                code,
                "HTTP $code",
                null,
                emptyMap<String, List<String>>(),
                null,
                ByteArray(0)
            )

        // Live universal transcode URLs must never auto-retry in Media3 Loader (avoids silent reset to 0:00).
        for (err in listOf(ioErr, timeoutErr, httpErr(503))) {
            assertFalse(NetworkRetryBackoff.shouldRetryLoadError(err, opusUrl, opusUrl))
            assertFalse(NetworkRetryBackoff.shouldRetryLoadError(err, mp3Url, mp3Url))
            assertFalse(NetworkRetryBackoff.shouldRetryLoadError(err, mixedCaseTranscodeUrl, mixedCaseTranscodeUrl))
            // Redirect mismatch where only requestUri OR only resolvedUri is a transcode URL.
            assertFalse(NetworkRetryBackoff.shouldRetryLoadError(err, opusUrl, directUrl))
            assertFalse(NetworkRetryBackoff.shouldRetryLoadError(err, directUrl, mp3Url))
            assertFalse(NetworkRetryBackoff.shouldRetryLoadError(err, opusUrl, null))
            assertFalse(NetworkRetryBackoff.shouldRetryLoadError(err, null, mixedCaseTranscodeUrl))
        }

        // Direct Play URLs keep normal retry behavior for transient IO and HTTP 503 errors.
        assertTrue(NetworkRetryBackoff.shouldRetryLoadError(ioErr, directUrl, directUrl))
        assertTrue(NetworkRetryBackoff.shouldRetryLoadError(timeoutErr, directUrl, directUrl))
        assertTrue(NetworkRetryBackoff.shouldRetryLoadError(httpErr(503), directUrl, directUrl))

        // Direct Play URLs still skip retries for parser, file, and non-retryable 4xx errors.
        val parseErr = ParserException.createForMalformedContainer("corrupt flac", null)
        val fileErr = FileDataSource.FileDataSourceException(IOException("missing"), 0)
        assertFalse(NetworkRetryBackoff.shouldRetryLoadError(parseErr, directUrl, directUrl))
        assertFalse(NetworkRetryBackoff.shouldRetryLoadError(fileErr, directUrl, directUrl))
        for (code in listOf(400, 401, 403, 404, 405, 410)) {
            assertFalse(NetworkRetryBackoff.shouldRetryLoadError(httpErr(code), directUrl, directUrl))
        }
    }

    @Test
    fun `isNetworkRetryEligible allows unvalidated active transports and blocks offline or suspended`() {
        // Truly offline / airplane mode: never spin retry timers.
        assertFalse(
            NetworkRetryBackoff.isNetworkRetryEligible(
                hasActiveNetwork = false,
                hasValidatedInternet = false,
                hasUsableTransport = false,
                isNotSuspended = false
            )
        )
        assertFalse(
            NetworkRetryBackoff.isNetworkRetryEligible(
                hasActiveNetwork = false,
                hasValidatedInternet = true,
                hasUsableTransport = true,
                isNotSuspended = true
            )
        )

        // Validated internet always permits bounded backoff retries.
        assertTrue(
            NetworkRetryBackoff.isNetworkRetryEligible(
                hasActiveNetwork = true,
                hasValidatedInternet = true,
                hasUsableTransport = false,
                isNotSuspended = false
            )
        )

        // Active, non-suspended BT-proxy or LAN-only Wi-Fi without VALIDATED still permits retries.
        assertTrue(
            NetworkRetryBackoff.isNetworkRetryEligible(
                hasActiveNetwork = true,
                hasValidatedInternet = false,
                hasUsableTransport = true,
                isNotSuspended = true
            )
        )

        // Suspended network or non-usable transport waits for ConnectivityManager callback.
        assertFalse(
            NetworkRetryBackoff.isNetworkRetryEligible(
                hasActiveNetwork = true,
                hasValidatedInternet = false,
                hasUsableTransport = true,
                isNotSuspended = false
            )
        )
        assertFalse(
            NetworkRetryBackoff.isNetworkRetryEligible(
                hasActiveNetwork = true,
                hasValidatedInternet = false,
                hasUsableTransport = false,
                isNotSuspended = true
            )
        )
    }

    @Test
    fun `queue rebase planner rebases ahead and behind active index while skipping excluded and local items`() {
        val urls = listOf(
            "https://relay.example.test/0",
            "file:///offline/1.ogg",
            "https://relay.example.test/2",
            "https://relay.example.test/3", // active index
            "https://direct.example.test/4", // already on target origin
            "https://relay.example.test/5",
            "https://relay.example.test/6",
            "file:///offline/7.ogg"
        )
        val batches = QueueRebasePlanner.planReplacements(
            itemCount = urls.size,
            excludeIndex = 3
        ) { idx ->
            val url = urls[idx]
            if (url.startsWith("https://relay.example.test/")) {
                url.replace("relay.example.test", "direct.example.test")
            } else {
                null
            }
        }

        // Expect three contiguous batches: [0,1), [2,3), [5,7) — never touching active index 3, local files, or already-matching item 4.
        assertEquals(3, batches.size)
        assertEquals(0, batches[0].fromIndex)
        assertEquals(1, batches[0].toIndexExclusive)
        assertEquals(listOf("https://direct.example.test/0"), batches[0].items)

        assertEquals(2, batches[1].fromIndex)
        assertEquals(3, batches[1].toIndexExclusive)
        assertEquals(listOf("https://direct.example.test/2"), batches[1].items)

        assertEquals(5, batches[2].fromIndex)
        assertEquals(7, batches[2].toIndexExclusive)
        assertEquals(listOf("https://direct.example.test/5", "https://direct.example.test/6"), batches[2].items)

        assertTrue(batches.none { 3 in it.fromIndex until it.toIndexExclusive })
    }

    @Test
    fun `direct retry policy retries non-relay direct twice before failover and skips relay or lan on cellular`() {
        assertEquals(
            600L,
            DirectRetryPolicy.nextDirectRetryDelayMs(
                isDirectNonRelay = true,
                isUnreachableLanOnCellular = false,
                hasRetryableNetwork = true,
                directRetriesUsed = 0
            )
        )
        assertEquals(
            1_200L,
            DirectRetryPolicy.nextDirectRetryDelayMs(
                isDirectNonRelay = true,
                isUnreachableLanOnCellular = false,
                hasRetryableNetwork = true,
                directRetriesUsed = 1
            )
        )
        // Exhausted after 2 direct retries -> fall back to failoverFrom().
        assertNull(
            DirectRetryPolicy.nextDirectRetryDelayMs(
                isDirectNonRelay = true,
                isUnreachableLanOnCellular = false,
                hasRetryableNetwork = true,
                directRetriesUsed = 2
            )
        )
        // Relay endpoints do not burn direct retries.
        assertNull(
            DirectRetryPolicy.nextDirectRetryDelayMs(
                isDirectNonRelay = false,
                isUnreachableLanOnCellular = false,
                hasRetryableNetwork = true,
                directRetriesUsed = 0
            )
        )
        // Unreachable private LAN IP on cellular jumps straight to failover.
        assertNull(
            DirectRetryPolicy.nextDirectRetryDelayMs(
                isDirectNonRelay = true,
                isUnreachableLanOnCellular = true,
                hasRetryableNetwork = true,
                directRetriesUsed = 0
            )
        )
        // No retryable network skips direct retries.
        assertNull(
            DirectRetryPolicy.nextDirectRetryDelayMs(
                isDirectNonRelay = true,
                isUnreachableLanOnCellular = false,
                hasRetryableNetwork = false,
                directRetriesUsed = 0
            )
        )
    }

    @androidx.annotation.OptIn(UnstableApi::class)
    @Test
    fun `error state policy suppresses raw player errors and diagnostics redact tokens and query strings`() {
        // Raw Media3 onPlayerError must not introduce or overwrite toast error message.
        assertNull(PlaybackErrorStatePolicy.onRawPlayerError(null))
        assertEquals("Existing terminal", PlaybackErrorStatePolicy.onRawPlayerError("Existing terminal"))

        // Explicit terminal error surfaces; recovery clears it.
        assertEquals("Connection lost", PlaybackErrorStatePolicy.onTerminalError("  Connection lost  "))
        assertNull(PlaybackErrorStatePolicy.onTerminalError("   "))
        assertNull(
            PlaybackErrorStatePolicy.resolveErrorOnPlayerState(
                existingError = "Connection lost",
                isEffectivelyPlaying = false,
                isReadyAndPlaying = true
            )
        )
        assertNull(
            PlaybackErrorStatePolicy.resolveErrorOnPlayerState(
                existingError = "Connection lost",
                isEffectivelyPlaying = true,
                isReadyAndPlaying = false
            )
        )
        assertEquals(
            "Connection lost",
            PlaybackErrorStatePolicy.resolveErrorOnPlayerState(
                existingError = "Connection lost",
                isEffectivelyPlaying = false,
                isReadyAndPlaying = false
            )
        )

        val invalidResponseCtor = HttpDataSource.InvalidResponseCodeException::class.java.getConstructor(
            Int::class.javaPrimitiveType,
            String::class.java,
            IOException::class.java,
            Map::class.java,
            androidx.media3.datasource.DataSpec::class.java,
            ByteArray::class.java
        )
        fun httpErr(code: Int): HttpDataSource.InvalidResponseCodeException =
            invalidResponseCtor.newInstance(
                code,
                "HTTP $code",
                null,
                emptyMap<String, List<String>>(),
                null,
                ByteArray(0)
            )

        assertEquals(
            "Session expired — sign in again",
            PlaybackErrorDiagnostics.formatUserErrorMessage(
                errorCode = PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
                causes = listOf(httpErr(401)),
                isLocal = false,
                isOfflineNoNetwork = false
            )
        )
        assertEquals(
            "Server error (HTTP 503)",
            PlaybackErrorDiagnostics.formatUserErrorMessage(
                errorCode = PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
                causes = listOf(httpErr(503)),
                isLocal = false,
                isOfflineNoNetwork = false
            )
        )
        assertEquals(
            "Connection lost — couldn't resume stream",
            PlaybackErrorDiagnostics.formatUserErrorMessage(
                errorCode = PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
                causes = listOf(IOException("reset")),
                isLocal = false,
                isOfflineNoNetwork = false
            )
        )
        assertEquals(
            "Offline — waiting for connection",
            PlaybackErrorDiagnostics.formatUserErrorMessage(
                errorCode = PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
                causes = listOf(IOException("network down")),
                isLocal = false,
                isOfflineNoNetwork = true
            )
        )

        val secretUrl = "https://host.example.test:32400/music/:/transcode/universal/start.ogg?session=s1&X-Plex-Token=SUPERSECRET"
        val host = PlaybackErrorDiagnostics.safeHostForLog(secretUrl)
        assertEquals("https://host.example.test:32400", host)
        assertFalse(host.contains("SUPERSECRET"))
        assertFalse(host.contains("session="))

        val cause = IOException("failed url=$secretUrl X-Plex-Token=SUPERSECRET")
        val logLine = PlaybackErrorDiagnostics.formatDiagnosticLog(
            errorCodeName = "ERROR_CODE_IO_NETWORK_CONNECTION_FAILED",
            httpStatus = 503,
            host = host,
            causeSummary = PlaybackErrorDiagnostics.summarizeCauseChain(cause),
            branch = PlaybackRecoveryBranch.DIRECT_OFFSET_RETRY,
            detail = "attempt=1/2"
        )
        assertTrue(logLine.contains("errorCode=ERROR_CODE_IO_NETWORK_CONNECTION_FAILED"))
        assertTrue(logLine.contains("http=503"))
        assertTrue(logLine.contains("branch=direct_offset_retry"))
        assertFalse(logLine.contains("SUPERSECRET"))
        assertFalse(logLine.contains("session=s1"))
    }

    @Test
    fun `audio offload preference defaults true and round trips in datastore preferences`() {
        assertTrue(AppSettings().audioOffloadEnabled)
        val prefs = mutablePreferencesOf()
        assertTrue(SettingsRepository.readAudioOffloadEnabled(prefs))
        SettingsRepository.writeAudioOffloadEnabled(prefs, false)
        assertFalse(SettingsRepository.readAudioOffloadEnabled(prefs))
        SettingsRepository.writeAudioOffloadEnabled(prefs, true)
        assertTrue(SettingsRepository.readAudioOffloadEnabled(prefs))
    }

    @Test
    fun `shouldRetryLoadError short circuits private lan and dashed plex direct hosts only on cellular`() {
        val ioErr = IOException("connection reset")
        val lanIpUrl = "http://192.168.1.42:32400/library/parts/1/file.flac"
        val rfc10Url = "http://10.0.0.15:32400/library/parts/1/file.flac"
        val linkLocalUrl = "http://169.254.1.9:32400/library/parts/1/file.flac"
        val dashedLanDirectUrl = "https://192-168-1-42.abcdef123456.plex.direct:32400/library/parts/1/file.flac"
        val publicDirectUrl = "https://203-0-113-10.abcdef123456.plex.direct:32400/library/parts/1/file.flac"
        val transcodeUrl = "https://203-0-113-10.abcdef123456.plex.direct:32400/music/:/transcode/universal/start.ogg?session=s1"

        // On cellular-only LTE, private/link-local/dashed-LAN direct-play hosts fail immediately to failover.
        for (lanUrl in listOf(lanIpUrl, rfc10Url, linkLocalUrl, dashedLanDirectUrl)) {
            assertFalse(NetworkRetryBackoff.shouldRetryLoadError(ioErr, lanUrl, lanUrl, isCellularOnly = true))
            assertTrue(NetworkRetryBackoff.shouldRetryLoadError(ioErr, lanUrl, lanUrl, isCellularOnly = false))
        }
        // Public direct-play host still retries on LTE; live universal transcode stays disabled everywhere.
        assertTrue(NetworkRetryBackoff.shouldRetryLoadError(ioErr, publicDirectUrl, publicDirectUrl, isCellularOnly = true))
        assertFalse(NetworkRetryBackoff.shouldRetryLoadError(ioErr, transcodeUrl, transcodeUrl, isCellularOnly = false))
        assertFalse(NetworkRetryBackoff.shouldRetryLoadError(ioErr, transcodeUrl, transcodeUrl, isCellularOnly = true))
    }

    @Test
    fun `relay direct retest policy enforces wifi or bt, relay state, and 60s cooldown`() {
        assertFalse(
            RelayDirectRetestPolicy.shouldTriggerRetest(
                isWifiOrBluetooth = false,
                isCurrentlyRelay = true,
                lastRetestElapsedMs = -1L,
                nowElapsedMs = 0L
            )
        )
        assertFalse(
            RelayDirectRetestPolicy.shouldTriggerRetest(
                isWifiOrBluetooth = true,
                isCurrentlyRelay = false,
                lastRetestElapsedMs = -1L,
                nowElapsedMs = 0L
            )
        )
        assertTrue(
            RelayDirectRetestPolicy.shouldTriggerRetest(
                isWifiOrBluetooth = true,
                isCurrentlyRelay = true,
                lastRetestElapsedMs = -1L,
                nowElapsedMs = 1_000L
            )
        )
        assertFalse(
            RelayDirectRetestPolicy.shouldTriggerRetest(
                isWifiOrBluetooth = true,
                isCurrentlyRelay = true,
                lastRetestElapsedMs = 1_000L,
                nowElapsedMs = 1_000L + RelayDirectRetestPolicy.COOLDOWN_MS - 1L
            )
        )
        assertTrue(
            RelayDirectRetestPolicy.shouldTriggerRetest(
                isWifiOrBluetooth = true,
                isCurrentlyRelay = true,
                lastRetestElapsedMs = 1_000L,
                nowElapsedMs = 1_000L + RelayDirectRetestPolicy.COOLDOWN_MS
            )
        )
    }

    @Test
    fun `network handoff policy evicts and retries on genuine switches without thrashing same transport`() {
        // Genuine transport switch on the same Network handle without offline gap (e.g. LTE -> Wi-Fi / BT).
        assertTrue(
            NetworkHandoffPolicy.shouldEvictConnectionPool(
                networkSwitched = false,
                prevTransport = NetworkTransport.CELLULAR,
                newTransport = NetworkTransport.WIFI,
                regainedInternet = false,
                regainedRetryable = false
            )
        )
        assertTrue(
            NetworkHandoffPolicy.shouldEvictConnectionPool(
                networkSwitched = false,
                prevTransport = NetworkTransport.CELLULAR,
                newTransport = NetworkTransport.BLUETOOTH,
                regainedInternet = false,
                regainedRetryable = false
            )
        )
        assertTrue(
            NetworkHandoffPolicy.shouldRetryPendingStream(
                networkSwitched = false,
                prevTransport = NetworkTransport.CELLULAR,
                newTransport = NetworkTransport.WIFI,
                regainedInternet = false,
                regainedRetryable = false,
                restoredFromOffline = false,
                isRetryable = true
            )
        )
        // Switching to a different Network handle always evicts and retries even for Wi-Fi -> Wi-Fi.
        assertTrue(
            NetworkHandoffPolicy.shouldEvictConnectionPool(
                networkSwitched = true,
                prevTransport = NetworkTransport.WIFI,
                newTransport = NetworkTransport.WIFI,
                regainedInternet = false,
                regainedRetryable = false
            )
        )
        assertTrue(
            NetworkHandoffPolicy.shouldRetryPendingStream(
                networkSwitched = true,
                prevTransport = NetworkTransport.WIFI,
                newTransport = NetworkTransport.WIFI,
                regainedInternet = false,
                regainedRetryable = false,
                restoredFromOffline = false,
                isRetryable = false
            )
        )
        // Noisy same-transport capability ticks (signal strength / bandwidth) must NOT evict or retry.
        assertFalse(
            NetworkHandoffPolicy.shouldEvictConnectionPool(
                networkSwitched = false,
                prevTransport = NetworkTransport.WIFI,
                newTransport = NetworkTransport.WIFI,
                regainedInternet = false,
                regainedRetryable = false
            )
        )
        assertFalse(
            NetworkHandoffPolicy.shouldRetryPendingStream(
                networkSwitched = false,
                prevTransport = NetworkTransport.CELLULAR,
                newTransport = NetworkTransport.CELLULAR,
                regainedInternet = false,
                regainedRetryable = false,
                restoredFromOffline = false,
                isRetryable = true
            )
        )
        // Dropping to OFFLINE does not trigger eviction or pending stream retry.
        assertFalse(
            NetworkHandoffPolicy.shouldEvictConnectionPool(
                networkSwitched = false,
                prevTransport = NetworkTransport.WIFI,
                newTransport = NetworkTransport.OFFLINE,
                regainedInternet = false,
                regainedRetryable = false
            )
        )
        assertFalse(
            NetworkHandoffPolicy.shouldRetryPendingStream(
                networkSwitched = false,
                prevTransport = NetworkTransport.WIFI,
                newTransport = NetworkTransport.OFFLINE,
                regainedInternet = false,
                regainedRetryable = false,
                restoredFromOffline = false,
                isRetryable = false
            )
        )
        // Regaining validation/retryability on the same transport evicts and retries cleanly.
        assertTrue(
            NetworkHandoffPolicy.shouldEvictConnectionPool(
                networkSwitched = false,
                prevTransport = NetworkTransport.CELLULAR,
                newTransport = NetworkTransport.CELLULAR,
                regainedInternet = true,
                regainedRetryable = false
            )
        )
        assertTrue(
            NetworkHandoffPolicy.shouldRetryPendingStream(
                networkSwitched = false,
                prevTransport = NetworkTransport.CELLULAR,
                newTransport = NetworkTransport.CELLULAR,
                regainedInternet = false,
                regainedRetryable = true,
                restoredFromOffline = false,
                isRetryable = true
            )
        )
    }

    @Test
    fun `update downloading state and active wifi drop fallback retry policy behave accurately`() {
        val release = AvailableUpdate(
            tagName = "v0.9.11",
            versionName = "0.9.11",
            title = "WristTunes v0.9.11",
            releaseNotes = "",
            publishedAt = "2026-12-30T00:00:00Z",
            apkName = "wrist-tunes-v0.9.11.apk",
            apkUrl = "https://github.com/bowuu/wrist-tunes/releases/download/v0.9.11/wrist-tunes-v0.9.11.apk",
            apkSizeBytes = 10_000L
        )
        val acquiring = UpdateState.Downloading(release = release, progress = 0f, isAcquiringWifi = true)
        assertTrue(acquiring.isAcquiringWifi)
        assertNull(acquiring.transportLabel)

        val wifiDl = UpdateState.Downloading(
            release = release,
            progress = 0.42f,
            isAcquiringWifi = false,
            transportLabel = UpdateDownloadTransportPolicy.labelFor(NetworkTransport.WIFI)
        )
        assertFalse(wifiDl.isAcquiringWifi)
        assertEquals("Wi-Fi", wifiDl.transportLabel)
        assertEquals("LTE", UpdateDownloadTransportPolicy.labelFor(NetworkTransport.CELLULAR))
        assertEquals("BT", UpdateDownloadTransportPolicy.labelFor(NetworkTransport.BLUETOOTH))
        assertNull(UpdateDownloadTransportPolicy.labelFor(NetworkTransport.OFFLINE))

        // Retry once on IOException when either a pinned lease OR active Wi-Fi dropped.
        assertTrue(
            UpdateDownloadTransportPolicy.shouldRetryOnDefaultNetwork(
                isHttpStatusException = false,
                alreadyRetried = false,
                hadWifiLease = true,
                startedOnActiveWifi = false
            )
        )
        assertTrue(
            UpdateDownloadTransportPolicy.shouldRetryOnDefaultNetwork(
                isHttpStatusException = false,
                alreadyRetried = false,
                hadWifiLease = false,
                startedOnActiveWifi = true
            )
        )
        assertFalse(
            UpdateDownloadTransportPolicy.shouldRetryOnDefaultNetwork(
                isHttpStatusException = true,
                alreadyRetried = false,
                hadWifiLease = false,
                startedOnActiveWifi = true
            )
        )
        assertFalse(
            UpdateDownloadTransportPolicy.shouldRetryOnDefaultNetwork(
                isHttpStatusException = false,
                alreadyRetried = true,
                hadWifiLease = true,
                startedOnActiveWifi = true
            )
        )
        assertFalse(
            UpdateDownloadTransportPolicy.shouldRetryOnDefaultNetwork(
                isHttpStatusException = false,
                alreadyRetried = false,
                hadWifiLease = false,
                startedOnActiveWifi = false
            )
        )
    }

    @Test
    fun `wake mode policy drops to none when idle paused suppressed ended or offline buffering`() {
        // Idle -> WAKE_MODE_NONE
        assertEquals(
            C.WAKE_MODE_NONE,
            PlaybackWakeModePolicy.resolveWakeMode(
                isPlaying = false,
                playWhenReady = false,
                playbackState = Player.STATE_IDLE,
                isRemote = true,
                hasRetryableNetwork = true
            )
        )
        // Remote buffering with retryable network -> WAKE_MODE_NETWORK
        assertEquals(
            C.WAKE_MODE_NETWORK,
            PlaybackWakeModePolicy.resolveWakeMode(
                isPlaying = false,
                playWhenReady = true,
                playbackState = Player.STATE_BUFFERING,
                isRemote = true,
                hasRetryableNetwork = true
            )
        )
        // Remote buffering with NO retryable network -> WAKE_MODE_NONE (never hold lock offline overnight)
        assertEquals(
            C.WAKE_MODE_NONE,
            PlaybackWakeModePolicy.resolveWakeMode(
                isPlaying = false,
                playWhenReady = true,
                playbackState = Player.STATE_BUFFERING,
                isRemote = true,
                hasRetryableNetwork = false
            )
        )
        // Active remote playback -> WAKE_MODE_NETWORK
        assertEquals(
            C.WAKE_MODE_NETWORK,
            PlaybackWakeModePolicy.resolveWakeMode(
                isPlaying = true,
                playWhenReady = true,
                playbackState = Player.STATE_READY,
                isRemote = true,
                hasRetryableNetwork = true
            )
        )
        // Suppressed (playWhenReady=true, STATE_READY, isPlaying=false) -> WAKE_MODE_NONE
        assertEquals(
            C.WAKE_MODE_NONE,
            PlaybackWakeModePolicy.resolveWakeMode(
                isPlaying = false,
                playWhenReady = true,
                playbackState = Player.STATE_READY,
                isRemote = true,
                hasRetryableNetwork = true
            )
        )
        // Paused (even while STATE_BUFFERING) -> WAKE_MODE_NONE
        assertEquals(
            C.WAKE_MODE_NONE,
            PlaybackWakeModePolicy.resolveWakeMode(
                isPlaying = false,
                playWhenReady = false,
                playbackState = Player.STATE_BUFFERING,
                isRemote = true,
                hasRetryableNetwork = true
            )
        )
        // Ended -> WAKE_MODE_NONE
        assertEquals(
            C.WAKE_MODE_NONE,
            PlaybackWakeModePolicy.resolveWakeMode(
                isPlaying = false,
                playWhenReady = true,
                playbackState = Player.STATE_ENDED,
                isRemote = true,
                hasRetryableNetwork = true
            )
        )
        // Offline local file:// playing or buffering in airplane mode -> WAKE_MODE_LOCAL
        assertEquals(
            C.WAKE_MODE_LOCAL,
            PlaybackWakeModePolicy.resolveWakeMode(
                isPlaying = true,
                playWhenReady = true,
                playbackState = Player.STATE_READY,
                isRemote = false,
                hasRetryableNetwork = false
            )
        )
        assertEquals(
            C.WAKE_MODE_LOCAL,
            PlaybackWakeModePolicy.resolveWakeMode(
                isPlaying = false,
                playWhenReady = true,
                playbackState = Player.STATE_BUFFERING,
                isRemote = false,
                hasRetryableNetwork = false
            )
        )
    }

    @Test
    fun `idle policy stops paused or suppressed service while preserving active playback`() {
        assertEquals(15L * 60L * 1_000L, PlaybackIdlePolicy.IDLE_STOP_DELAY_MS)
        assertTrue(
            PlaybackIdlePolicy.shouldStayActive(
                isPlaying = true,
                playWhenReady = true,
                playbackState = Player.STATE_READY,
                isRemote = true,
                hasRetryableNetwork = true
            )
        )
        assertTrue(
            PlaybackIdlePolicy.shouldStayActive(
                isPlaying = false,
                playWhenReady = true,
                playbackState = Player.STATE_BUFFERING,
                isRemote = true,
                hasRetryableNetwork = true
            )
        )
        assertFalse(
            PlaybackIdlePolicy.shouldStayActive(
                isPlaying = false,
                playWhenReady = true,
                playbackState = Player.STATE_READY,
                isRemote = true,
                hasRetryableNetwork = true
            )
        )
        assertFalse(
            PlaybackIdlePolicy.shouldStayActive(
                isPlaying = false,
                playWhenReady = false,
                playbackState = Player.STATE_READY,
                isRemote = false,
                hasRetryableNetwork = false
            )
        )
        assertFalse(
            PlaybackIdlePolicy.shouldStayActive(
                isPlaying = false,
                playWhenReady = true,
                playbackState = Player.STATE_BUFFERING,
                isRemote = true,
                hasRetryableNetwork = false
            )
        )
        // onTaskRemoved stops idle/paused/ended/stalled services but preserves active playback.
        assertFalse(
            PlaybackIdlePolicy.shouldStopOnTaskRemoved(
                isPlaying = true,
                playWhenReady = true,
                playbackState = Player.STATE_READY,
                mediaItemCount = 10,
                isRemote = true,
                hasRetryableNetwork = true
            )
        )
        assertTrue(
            PlaybackIdlePolicy.shouldStopOnTaskRemoved(
                isPlaying = false,
                playWhenReady = true,
                playbackState = Player.STATE_READY,
                mediaItemCount = 10,
                isRemote = true,
                hasRetryableNetwork = true
            )
        )
        assertTrue(
            PlaybackIdlePolicy.shouldStopOnTaskRemoved(
                isPlaying = false,
                playWhenReady = true,
                playbackState = Player.STATE_IDLE,
                mediaItemCount = 10,
                isRemote = true,
                hasRetryableNetwork = true
            )
        )
        assertTrue(
            PlaybackIdlePolicy.shouldStopOnTaskRemoved(
                isPlaying = true,
                playWhenReady = true,
                playbackState = Player.STATE_READY,
                mediaItemCount = 0,
                isRemote = true,
                hasRetryableNetwork = true
            )
        )
    }

    @Test
    fun `watch queue policy caps sequential and shuffled queues consistently at 100`() {
        assertEquals(100, WatchQueuePolicy.MAX_WATCH_QUEUE_SIZE)

        val small = (0 until 25).toList()
        val (smallWindow, smallStart) = WatchQueuePolicy.capSequentialWindow(small, startIndex = 7)
        assertEquals(25, smallWindow.size)
        assertEquals(7, smallStart)
        assertEquals(25, WatchQueuePolicy.capShuffledSample(small, random = kotlin.random.Random(42)).size)

        val medium = (0 until 1_261).toList()
        val (medWindow, medStart) = WatchQueuePolicy.capSequentialWindow(medium, startIndex = 10)
        assertEquals(100, medWindow.size)
        assertEquals(0, medStart)
        assertEquals(10, medWindow.first())
        assertEquals(109, medWindow.last())
        assertEquals(100, WatchQueuePolicy.capShuffledSample(medium, random = kotlin.random.Random(42)).size)

        val tailWindow = WatchQueuePolicy.capSequentialWindow(medium, startIndex = 1_250)
        assertEquals(11, tailWindow.first.size)
        assertEquals(0, tailWindow.second)
        assertEquals(1_250, tailWindow.first.first())

        assertEquals(40, WatchQueuePolicy.remainingAppendCapacity(60))
        assertEquals(0, WatchQueuePolicy.remainingAppendCapacity(100))
        assertEquals(0, WatchQueuePolicy.remainingAppendCapacity(250))
    }

    @Test
    fun `resolveNearEofAction handles sleep timer repeat one next item and queue end`() {
        assertEquals(
            NearEofAction.SLEEP_STOP,
            PlaybackServiceHelpers.resolveNearEofAction(
                sleepTimerExpiredAtBoundary = true,
                repeatMode = Player.REPEAT_MODE_ONE,
                hasNextItem = true,
                nextItemIndex = 1,
                currentItemIndex = 0
            )
        )
        assertEquals(
            NearEofAction.REPEAT_CURRENT,
            PlaybackServiceHelpers.resolveNearEofAction(
                sleepTimerExpiredAtBoundary = false,
                repeatMode = Player.REPEAT_MODE_ONE,
                hasNextItem = true,
                nextItemIndex = 1,
                currentItemIndex = 0
            )
        )
        assertEquals(
            NearEofAction.ADVANCE_NEXT,
            PlaybackServiceHelpers.resolveNearEofAction(
                sleepTimerExpiredAtBoundary = false,
                repeatMode = Player.REPEAT_MODE_ALL,
                hasNextItem = true,
                nextItemIndex = 2,
                currentItemIndex = 1
            )
        )
        assertEquals(
            NearEofAction.STOP_END,
            PlaybackServiceHelpers.resolveNearEofAction(
                sleepTimerExpiredAtBoundary = false,
                repeatMode = Player.REPEAT_MODE_OFF,
                hasNextItem = false,
                nextItemIndex = 0,
                currentItemIndex = 0
            )
        )
    }

    @Test
    fun `stream quality queue rebuilder transitions direct to 192k to 128k to direct and preserves offline tracks`() {
        val baseUrl = "https://host.example.test:32400"
        val remoteTrack = MediaTrack(
            ratingKey = "42",
            title = "Night Walk",
            artist = "Fictional Artist",
            album = "Fictional Album",
            durationMs = 240_000L,
            partKey = "/library/parts/42/file.mp3",
            container = "mp3",
            audioCodec = "mp3",
            bitrateKbps = 320
        )

        // Offline local tracks must never be rebuilt.
        assertNull(
            StreamQualityQueueRebuilder.planItemRebuild(
                track = remoteTrack,
                isOffline = true,
                uriScheme = "file",
                baseUrl = baseUrl,
                newQuality = StreamQuality.EFFICIENT,
                clientIdentifier = "watch-1",
                isActiveItem = true,
                effectivePositionMs = 45_400L,
                sessionId = "s-off"
            )
        )
        assertNull(
            StreamQualityQueueRebuilder.planItemRebuild(
                track = remoteTrack,
                isOffline = false,
                uriScheme = "file",
                baseUrl = baseUrl,
                newQuality = StreamQuality.HIGH,
                clientIdentifier = "watch-1",
                isActiveItem = false,
                effectivePositionMs = 0L,
                sessionId = "s-off2"
            )
        )

        // Direct (Original) -> 192 kbps Opus (active at 45.4s sets offset=45, seek=0).
        val to192 = StreamQualityQueueRebuilder.planItemRebuild(
            track = remoteTrack,
            isOffline = false,
            uriScheme = "https",
            baseUrl = baseUrl,
            newQuality = StreamQuality.HIGH,
            clientIdentifier = "watch-1",
            isActiveItem = true,
            effectivePositionMs = 45_400L,
            sessionId = "s-192"
        )!!
        assertFalse(to192.isDirectPlay)
        assertEquals("OPUS 192", to192.formatBadge)
        assertEquals(45_000L, to192.streamOffsetMs)
        assertEquals(0L, to192.playerSeekMs)
        assertTrue(to192.url.contains("/music/:/transcode/universal/start.ogg"))
        assertTrue(to192.url.contains("maxAudioBitrate=192"))
        assertTrue(to192.url.contains("offset=45"))
        assertTrue(to192.cacheKey.endsWith("_HIGH"))
        assertFalse(to192.url.contains("X-Plex-Token"))

        // 192 kbps Opus -> 128 kbps Opus (active keeps offset=45, seek=0, updates badge & cacheKey).
        val to128 = StreamQualityQueueRebuilder.planItemRebuild(
            track = remoteTrack,
            isOffline = false,
            uriScheme = "https",
            baseUrl = baseUrl,
            newQuality = StreamQuality.EFFICIENT,
            clientIdentifier = "watch-1",
            isActiveItem = true,
            effectivePositionMs = 45_400L,
            sessionId = "s-128"
        )!!
        assertFalse(to128.isDirectPlay)
        assertEquals("OPUS 128", to128.formatBadge)
        assertEquals(45_000L, to128.streamOffsetMs)
        assertEquals(0L, to128.playerSeekMs)
        assertTrue(to128.url.contains("maxAudioBitrate=128"))
        assertTrue(to128.url.contains("offset=45"))
        assertTrue(to128.cacheKey.endsWith("_EFFICIENT"))

        // 128 kbps Opus -> Direct (Original): clears stale offset and seeks directly to 45.4s.
        val backToDirect = StreamQualityQueueRebuilder.planItemRebuild(
            track = remoteTrack,
            isOffline = false,
            uriScheme = "https",
            baseUrl = baseUrl,
            newQuality = StreamQuality.ORIGINAL,
            clientIdentifier = "watch-1",
            isActiveItem = true,
            effectivePositionMs = 45_400L,
            sessionId = "s-dir"
        )!!
        assertTrue(backToDirect.isDirectPlay)
        assertEquals("DIRECT MP3", backToDirect.formatBadge)
        assertEquals(0L, backToDirect.streamOffsetMs)
        assertEquals(45_400L, backToDirect.playerSeekMs)
        assertEquals("$baseUrl/library/parts/42/file.mp3", backToDirect.url)
        assertFalse(backToDirect.url.contains("offset="))
        assertTrue(backToDirect.cacheKey.endsWith("_ORIGINAL"))

        // Non-active queued items always start at offset=0 / seek=0.
        val nextItem128 = StreamQualityQueueRebuilder.planItemRebuild(
            track = remoteTrack,
            isOffline = false,
            uriScheme = "https",
            baseUrl = baseUrl,
            newQuality = StreamQuality.EFFICIENT,
            clientIdentifier = "watch-1",
            isActiveItem = false,
            effectivePositionMs = 0L,
            sessionId = "s-next"
        )!!
        assertEquals(0L, nextItem128.streamOffsetMs)
        assertEquals(0L, nextItem128.playerSeekMs)
        assertFalse(nextItem128.url.contains("offset="))
    }

    @Test
    fun `playback error stale guard suppresses superseded track errors during rapid skipping`() {
        val trackATranscode = "https://host.example.test:32400/music/:/transcode/universal/start.ogg?path=%2Flibrary%2Fmetadata%2F101&session=s1"
        val trackBTranscode = "https://host.example.test:32400/music/:/transcode/universal/start.ogg?path=%2Flibrary%2Fmetadata%2F202&session=s2"
        val trackADirect = "https://host.example.test:32400/library/parts/101/file.flac"
        val trackBDirect = "https://host.example.test:32400/library/parts/202/file.flac"
        val trackBDirectOtherHost = "https://other.example.test:32400/library/parts/202/file.flac"

        assertTrue(
            PlaybackErrorStaleGuard.isStaleError(
                currentMediaId = "202",
                currentMediaUri = trackBTranscode,
                failedDataSpecUri = trackATranscode,
                causes = listOf(IOException("reset"))
            )
        )
        assertTrue(
            PlaybackErrorStaleGuard.isStaleError(
                currentMediaId = "202",
                currentMediaUri = trackBDirect,
                failedDataSpecUri = trackADirect,
                causes = listOf(IOException("reset"))
            )
        )
        assertTrue(
            PlaybackErrorStaleGuard.isStaleError(
                currentMediaId = "202",
                currentMediaUri = trackBDirect,
                failedDataSpecUri = trackBDirect,
                causes = listOf(IOException("reset")),
                samePlayerErrorReference = false
            )
        )
        assertTrue(
            PlaybackErrorStaleGuard.isStaleError(
                currentMediaId = "202",
                currentMediaUri = trackBDirect,
                failedDataSpecUri = trackBDirect,
                causes = listOf(CancellationException("aborted"))
            )
        )
        // Genuine error for current track (including redirected host with same part path) is NOT stale.
        assertFalse(
            PlaybackErrorStaleGuard.isStaleError(
                currentMediaId = "202",
                currentMediaUri = trackBDirect,
                failedDataSpecUri = trackBDirectOtherHost,
                causes = listOf(IOException("reset"))
            )
        )
        assertFalse(
            PlaybackErrorStaleGuard.isStaleError(
                currentMediaId = "202",
                currentMediaUri = trackBTranscode,
                failedDataSpecUri = trackBTranscode,
                causes = listOf(IOException("reset"))
            )
        )
    }

    @Test
    fun `offline error decision policy avoids false offline wait when any usable network signal is online`() {
        assertEquals(
            NetworkErrorAction.RETRY_ONLINE,
            OfflineErrorDecisionPolicy.decide(
                hasActiveNetwork = true,
                hasValidatedInternet = true,
                hasRetryableNetwork = false,
                hasLivePlatformRetryableNetwork = false
            )
        )
        assertEquals(
            NetworkErrorAction.RETRY_ONLINE,
            OfflineErrorDecisionPolicy.decide(
                hasActiveNetwork = true,
                hasValidatedInternet = false,
                hasRetryableNetwork = true,
                hasLivePlatformRetryableNetwork = false
            )
        )
        assertEquals(
            NetworkErrorAction.RETRY_ONLINE,
            OfflineErrorDecisionPolicy.decide(
                hasActiveNetwork = false,
                hasValidatedInternet = false,
                hasRetryableNetwork = false,
                hasLivePlatformRetryableNetwork = true
            )
        )
        assertEquals(
            NetworkErrorAction.ENTER_OFFLINE_WAIT,
            OfflineErrorDecisionPolicy.decide(
                hasActiveNetwork = false,
                hasValidatedInternet = false,
                hasRetryableNetwork = false,
                hasLivePlatformRetryableNetwork = false
            )
        )
        assertEquals(
            NetworkErrorAction.ENTER_OFFLINE_WAIT,
            OfflineErrorDecisionPolicy.decide(
                hasActiveNetwork = true,
                hasValidatedInternet = false,
                hasRetryableNetwork = false,
                hasLivePlatformRetryableNetwork = false
            )
        )
    }

    @Test
    fun `apply on next track leaves active track untouched and rebuilds only upcoming online items`() {
        val baseUrl = "https://host.example.test:32400"
        data class QueueEntry(
            val track: MediaTrack,
            val isOffline: Boolean,
            val scheme: String,
            val url: String
        )

        fun makeTrack(id: String) = MediaTrack(
            ratingKey = id,
            title = "Track $id",
            artist = "Harbor Artist",
            album = "Echo Album",
            durationMs = 200_000L,
            partKey = "/library/parts/$id/file.flac",
            container = "flac",
            audioCodec = "flac",
            bitrateKbps = 980
        )

        val queue = mutableListOf(
            QueueEntry(makeTrack("0"), isOffline = false, scheme = "https", url = "$baseUrl/library/parts/0/file.flac"), // past
            QueueEntry(makeTrack("1"), isOffline = false, scheme = "https", url = "$baseUrl/library/parts/1/file.flac"), // active
            QueueEntry(makeTrack("2"), isOffline = false, scheme = "https", url = "$baseUrl/library/parts/2/file.flac"), // upcoming online
            QueueEntry(makeTrack("3"), isOffline = true, scheme = "file", url = "file:///offline/3.ogg"),                // upcoming offline
            QueueEntry(makeTrack("4"), isOffline = false, scheme = "https", url = "$baseUrl/library/parts/4/file.flac")  // upcoming online
        )
        val currentIndex = 1
        val originalPastUrl = queue[0].url
        val originalActiveUrl = queue[1].url

        val batches = QueueRebasePlanner.planUpcomingReplacements(
            itemCount = queue.size,
            currentIndex = currentIndex
        ) { idx ->
            val entry = queue[idx]
            val plan = StreamQualityQueueRebuilder.planUpcomingItemRebuild(
                track = entry.track,
                isOffline = entry.isOffline,
                uriScheme = entry.scheme,
                baseUrl = baseUrl,
                newQuality = StreamQuality.HIGH,
                clientIdentifier = "watch-1",
                sessionId = "s-next-$idx"
            )
            plan?.let { entry.copy(url = it.url) }
        }

        // Only indices 2 and 4 should be rebuilt (two separate batches skipping offline index 3).
        assertEquals(2, batches.size)
        assertEquals(2, batches[0].fromIndex)
        assertEquals(3, batches[0].toIndexExclusive)
        assertEquals(4, batches[1].fromIndex)
        assertEquals(5, batches[1].toIndexExclusive)

        for (batch in batches) {
            for (offset in batch.items.indices) {
                queue[batch.fromIndex + offset] = batch.items[offset]
            }
        }

        // Past & active tracks stayed 100% untouched (zero reload, zero interrupt, zero offline error).
        assertEquals(originalPastUrl, queue[0].url)
        assertEquals(originalActiveUrl, queue[1].url)
        // Upcoming offline track stayed local file://.
        assertEquals("file:///offline/3.ogg", queue[3].url)
        // Upcoming online tracks upgraded to Opus 192k with offset=0.
        assertTrue(queue[2].url.contains("/start.ogg?"))
        assertTrue(queue[2].url.contains("musicBitrate=192"))
        assertFalse(queue[2].url.contains("offset="))
        assertTrue(queue[4].url.contains("/start.ogg?"))
        assertTrue(queue[4].url.contains("musicBitrate=192"))
        assertFalse(queue[4].url.contains("offset="))

        // On the very last track in the queue, zero replacements are planned.
        assertTrue(
            QueueRebasePlanner.planUpcomingReplacements(
                itemCount = queue.size,
                currentIndex = queue.lastIndex
            ) { idx -> queue[idx] }.isEmpty()
        )
    }

    @Test
    fun `rapid repeated quality toggles preserve queue order shuffle order and hasNext`() {
        val baseUrl = "https://host.example.test:32400"
        val size = 100
        val currentIndex = 4
        val tracks = (0 until size).map { i ->
            MediaTrack(
                ratingKey = i.toString(),
                title = "Lagoon $i",
                artist = "Kira Vance",
                album = "Harbor Glow",
                durationMs = 180_000L,
                partKey = "/library/parts/$i/file.flac",
                container = "flac",
                audioCodec = "flac",
                bitrateKbps = 980
            )
        }
        val initialShuffle = PlaybackServiceHelpers.createShuffleOrderWithFirst(
            size = size,
            firstIndex = currentIndex,
            seed = 7L
        )
        val expectedOrder = ShuffleOrderPreserver.captureOrder(
            size = size,
            firstIndex = initialShuffle.firstIndex,
            nextIndexOf = { idx -> initialShuffle.getNextIndex(idx) }
        )
        assertEquals(size, expectedOrder.size)
        assertEquals(size, expectedOrder.toSet().size)
        assertEquals(currentIndex, expectedOrder.first())

        val queueUrls = tracks.map { "$baseUrl${it.partKey}" }.toMutableList()
        val activeUrlBefore = queueUrls[currentIndex]

        for (quality in listOf(StreamQuality.ORIGINAL, StreamQuality.HIGH, StreamQuality.EFFICIENT, StreamQuality.HIGH)) {
            val savedOrder = ShuffleOrderPreserver.captureOrder(
                size = queueUrls.size,
                firstIndex = initialShuffle.firstIndex,
                nextIndexOf = { idx -> initialShuffle.getNextIndex(idx) }
            )
            val batches = QueueRebasePlanner.planUpcomingReplacements(
                itemCount = queueUrls.size,
                currentIndex = currentIndex
            ) { idx ->
                StreamQualityQueueRebuilder.planUpcomingItemRebuild(
                    track = tracks[idx],
                    isOffline = false,
                    uriScheme = "https",
                    baseUrl = baseUrl,
                    newQuality = quality,
                    clientIdentifier = "watch-1",
                    sessionId = "s-${quality.name}-$idx"
                )?.url
            }
            for (batch in batches) {
                for (offset in batch.items.indices) {
                    queueUrls[batch.fromIndex + offset] = batch.items[offset]
                }
            }
            // Active track untouched, queue size exact, shuffle order preserved, Next enabled.
            assertEquals(activeUrlBefore, queueUrls[currentIndex])
            assertEquals(size, queueUrls.size)
            assertTrue(expectedOrder.contentEquals(savedOrder))
            val nextIdxInShuffle = savedOrder[savedOrder.indexOf(currentIndex) + 1]
            assertTrue(
                QueueNavigationPolicy.computeHasNext(
                    mediaItemCount = queueUrls.size,
                    currentIndex = currentIndex,
                    repeatMode = Player.REPEAT_MODE_OFF,
                    shuffleEnabled = true,
                    playerHasNext = false,
                    nextMediaItemIndex = nextIdxInShuffle
                )
            )
        }
        // Final toggle was HIGH (192k Opus) -> upcoming items use start.ogg with 192k.
        assertTrue(queueUrls[currentIndex + 1].contains("/start.ogg?"))
        assertTrue(queueUrls[currentIndex + 1].contains("musicBitrate=192"))
        assertTrue(queueUrls.last().contains("/start.ogg?"))
    }

    @Test
    fun `queue navigation policy keeps next enabled when upcoming tracks exist and handles boundaries`() {
        assertFalse(
            QueueNavigationPolicy.computeHasNext(
                mediaItemCount = 0,
                currentIndex = 0,
                repeatMode = Player.REPEAT_MODE_OFF,
                shuffleEnabled = false,
                playerHasNext = false
            )
        )
        assertFalse(
            QueueNavigationPolicy.computeHasNext(
                mediaItemCount = 1,
                currentIndex = 0,
                repeatMode = Player.REPEAT_MODE_ALL,
                shuffleEnabled = false,
                playerHasNext = false
            )
        )
        // Sequential queue before last item stays enabled even if MediaController briefly reports false.
        assertTrue(
            QueueNavigationPolicy.computeHasNext(
                mediaItemCount = 100,
                currentIndex = 5,
                repeatMode = Player.REPEAT_MODE_OFF,
                shuffleEnabled = false,
                playerHasNext = false
            )
        )
        // Sequential queue at true last item with repeat off is disabled.
        assertFalse(
            QueueNavigationPolicy.computeHasNext(
                mediaItemCount = 100,
                currentIndex = 99,
                repeatMode = Player.REPEAT_MODE_OFF,
                shuffleEnabled = false,
                playerHasNext = false
            )
        )
        // Repeat all enables Next even at last index.
        assertTrue(
            QueueNavigationPolicy.computeHasNext(
                mediaItemCount = 100,
                currentIndex = 99,
                repeatMode = Player.REPEAT_MODE_ALL,
                shuffleEnabled = false,
                playerHasNext = false
            )
        )
        // Shuffle mode at true end (nextMediaItemIndex == INDEX_UNSET, playerHasNext == false) disables Next.
        assertFalse(
            QueueNavigationPolicy.computeHasNext(
                mediaItemCount = 100,
                currentIndex = 12,
                repeatMode = Player.REPEAT_MODE_OFF,
                shuffleEnabled = true,
                playerHasNext = false,
                nextMediaItemIndex = C.INDEX_UNSET
            )
        )
        // ShuffleOrderPreserver completes partial/corrupted walks to full permutation of 0 until size.
        val repaired = ShuffleOrderPreserver.captureOrder(
            size = 5,
            firstIndex = 2,
            nextIndexOf = { idx -> if (idx == 2) 4 else if (idx == 4) 2 else C.INDEX_UNSET }
        )
        assertEquals(listOf(2, 4, 0, 1, 3), repaired.toList())
    }
}
