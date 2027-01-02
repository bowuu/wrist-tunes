package io.github.wristtunes.data.repository

import io.github.wristtunes.data.api.ConnectionHealth
import io.github.wristtunes.data.api.EndpointHealth
import io.github.wristtunes.data.api.MediaServerApi
import io.github.wristtunes.data.api.MediaServerApiException
import io.github.wristtunes.data.api.MediaUrlBuilder
import io.github.wristtunes.data.model.AppSettings
import io.github.wristtunes.data.model.LibrarySection
import io.github.wristtunes.data.model.PinChallenge
import io.github.wristtunes.data.model.SavedServer
import io.github.wristtunes.data.model.SavedServerConnection
import io.github.wristtunes.data.settings.SettingsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.IOException
import java.util.concurrent.TimeUnit

sealed interface PinPollState {
    data class Waiting(val challenge: PinChallenge) : PinPollState
    data class Linked(val accountToken: String) : PinPollState
    data class Error(val message: String) : PinPollState
}

sealed interface ServerSelectionResult {
    data class Connected(
        val server: SavedServer,
        val connection: SavedServerConnection,
        val section: LibrarySection?
    ) : ServerSelectionResult

    data class NeedsManualPick(val servers: List<SavedServer>) : ServerSelectionResult
    data class NoServersFound(val message: String) : ServerSelectionResult
}

class ServerAuthRepository(
    private val api: MediaServerApi,
    private val settingsRepository: SettingsRepository,
    private val ensureInitialized: suspend () -> Unit = { settingsRepository.ensureInitialized() },
    private val isCellularOnly: () -> Boolean = { false },
    private val downloadedPlaylistKeysProvider: suspend () -> Set<String> = { emptySet() }
) {
    suspend fun requestPin(): Result<PinChallenge> = runCatchingCancellable {
        ensureInitialized()
        api.createPin()
    }

    /**
     * Polls the PIN status endpoint every 2.5 seconds until an auth token is returned,
     * a terminal HTTP error occurs, or the maximum polling window is exceeded.
     */
    fun pollForToken(
        challenge: PinChallenge,
        pollIntervalMs: Long = DEFAULT_POLL_INTERVAL_MS,
        maxAttempts: Int = DEFAULT_MAX_ATTEMPTS
    ): Flow<PinPollState> = flow {
        emit(PinPollState.Waiting(challenge))
        repeat(maxAttempts) {
            delay(pollIntervalMs)
            val dto = try {
                api.pollPin(challenge.id)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (httpErr: MediaServerApiException) {
                if (httpErr.statusCode in TERMINAL_PIN_STATUS_CODES) {
                    emit(PinPollState.Error("Link code expired or rejected (HTTP ${httpErr.statusCode}). Request a new code."))
                    return@flow
                }
                null
            } catch (_: Exception) {
                null
            }
            if (dto != null) {
                val token = dto.authToken
                if (!token.isNullOrBlank()) {
                    emit(PinPollState.Linked(token))
                    return@flow
                }
            }
        }
        emit(PinPollState.Error("Link code expired. Request a new code."))
    }

    suspend fun discoverAndConnectBestServer(accountToken: String): ServerSelectionResult {
        val servers = try {
            api.discoverReachableServers(accountToken)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            return ServerSelectionResult.NoServersFound(
                error.message ?: "Unable to discover servers."
            )
        }

        if (servers.isEmpty()) {
            return ServerSelectionResult.NoServersFound("No media servers found on this account.")
        }

        settingsRepository.saveDiscoveredServers(accountToken, servers)

        // Pick owned reachable server first, otherwise any reachable server.
        val preferred = servers
            .sortedByDescending { it.owned }
            .firstNotNullOfOrNull { server ->
                server.connections.firstOrNull { it.reachable }?.let { server to it }
            }

        if (preferred == null) {
            return ServerSelectionResult.NeedsManualPick(servers)
        }

        val (server, connection) = preferred
        val section = try {
            api.getMusicSections(connection.uri, server.accessToken).firstOrNull()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }

        settingsRepository.saveServerCredentials(
            baseUrl = connection.uri,
            token = server.accessToken,
            serverId = server.clientIdentifier,
            serverName = server.name,
            accountToken = accountToken,
            sectionId = section?.id.orEmpty(),
            sectionTitle = section?.title.orEmpty()
        )

        return ServerSelectionResult.Connected(
            server = server,
            connection = connection,
            section = section
        )
    }

    suspend fun selectServerConnection(
        server: SavedServer,
        connection: SavedServerConnection
    ): Result<LibrarySection?> = runCatchingCancellable {
        val sections = api.getMusicSections(connection.uri, server.accessToken)
        val firstMusic = sections.firstOrNull()
        settingsRepository.saveServerCredentials(
            baseUrl = connection.uri,
            token = server.accessToken,
            serverId = server.clientIdentifier,
            serverName = server.name,
            sectionId = firstMusic?.id.orEmpty(),
            sectionTitle = firstMusic?.title.orEmpty()
        )
        firstMusic
    }

    suspend fun configureManualServer(
        rawBaseUrl: String,
        rawToken: String
    ): Result<LibrarySection?> = runCatchingCancellable {
        ensureInitialized()
        val normalized = validateManualServerUrl(rawBaseUrl)
        val token = rawToken.trim()
        require(token.isNotBlank()) { "Access token is required." }

        val sections = api.getMusicSections(normalized, token)
        val firstMusic = sections.firstOrNull()
        settingsRepository.saveServerCredentials(
            baseUrl = normalized,
            token = token,
            serverId = "manual",
            serverName = "Manual Server",
            sectionId = firstMusic?.id.orEmpty(),
            sectionTitle = firstMusic?.title.orEmpty()
        )
        firstMusic
    }

    suspend fun fetchMusicSections(): Result<List<LibrarySection>> =
        runCatchingCancellable {
            executeWithFailover { url, token ->
                api.getMusicSections(url, token)
            }
        }

    suspend fun selectMusicSection(section: LibrarySection) {
        settingsRepository.setActiveSection(section.id, section.title)
    }

    suspend fun refreshMusicSections(): Result<List<LibrarySection>> =
        runCatchingCancellable {
            val currentSectionId = settingsRepository.settingsFlow.first().activeSectionId
            val sections = executeWithFailover { url, token ->
                api.getMusicSections(url, token)
            }
            val selected = resolveActiveSection(sections, currentSectionId)
            settingsRepository.setActiveSection(selected?.id.orEmpty(), selected?.title.orEmpty())
            sections
        }

    /**
     * Executes an API operation against `activeBaseUrl`, automatically failing over across
     * saved connections for the active server (preferring remote Plex access, with local LAN
     * as backup) when a connectivity error or transient gateway error occurs.
     */
    suspend fun <T> executeWithFailover(
        action: suspend (baseUrl: String, token: String) -> T
    ): T {
        ensureInitialized()
        val settings = settingsRepository.settingsFlow.first()
        require(settings.hasServerCredentials) { "Connect a media server first." }

        val primaryUrl = MediaUrlBuilder.normalizeBaseUrl(settings.activeBaseUrl)
        val skipLan = isCellularOnly()
        val alternates = orderedFailoverCandidates(
            settings = settings,
            excludeBaseUrls = setOf(primaryUrl),
            skipLanOnCellular = skipLan
        )
        val candidates = buildList {
            if (!(skipLan && ConnectionHealth.isPrivateOrLinkLocalLanUrl(primaryUrl) && alternates.isNotEmpty())) {
                add(primaryUrl)
            }
            alternates.forEach { add(it.uri) }
        }

        val (result, winningUrl) = executeAcrossCandidates(
            candidates = candidates,
            token = settings.activeToken,
            action = action
        )
        if (!MediaUrlBuilder.sameOrigin(winningUrl, primaryUrl)) {
            settingsRepository.updateActiveBaseUrlIfMatches(
                expectedServerId = settings.activeServerId,
                expectedOldBaseUrl = primaryUrl,
                newBaseUrl = winningUrl
            )
        }
        return result
    }

    /**
     * Probes alternate saved connections for the active server concurrently (3s local, 5s remote/relay)
     * and persists the best reachable connection (remote/relay preferred, local LAN backup).
     */
    suspend fun failoverFrom(
        failedBaseUrl: String,
        excludeBaseUrls: Set<String> = emptySet()
    ): String? {
        ensureInitialized()
        val settings = settingsRepository.settingsFlow.first()
        if (!settings.hasServerCredentials || settings.activeServerId.isBlank()) return null

        val normalizedFailed = MediaUrlBuilder.normalizeBaseUrl(failedBaseUrl)
        val candidates = orderedFailoverCandidates(
            settings = settings,
            excludeBaseUrls = excludeBaseUrls + normalizedFailed,
            skipLanOnCellular = isCellularOnly()
        )
        if (candidates.isEmpty()) return null

        val winner = findBestReachableCandidate(candidates, settings.activeToken, api) ?: return null
        val applied = settingsRepository.updateActiveBaseUrlIfMatches(
            expectedServerId = settings.activeServerId,
            expectedOldBaseUrl = settings.activeBaseUrl,
            newBaseUrl = winner.uri
        )
        if (applied) return winner.uri

        val latest = settingsRepository.settingsFlow.first()
        return if (
            latest.activeServerId == settings.activeServerId &&
            latest.hasServerCredentials &&
            !MediaUrlBuilder.sameOrigin(latest.activeBaseUrl, normalizedFailed)
        ) {
            MediaUrlBuilder.normalizeBaseUrl(latest.activeBaseUrl)
        } else {
            null
        }
    }

    suspend fun retestDirectConnections(): EndpointHealth {
        ensureInitialized()
        val settings = settingsRepository.settingsFlow.first()
        if (!settings.hasServerCredentials) {
            return EndpointHealth(io.github.wristtunes.data.api.EndpointType.OFFLINE, "")
        }
        val directCandidates = orderedFailoverCandidates(
            settings = settings,
            skipLanOnCellular = isCellularOnly()
        ).filterNot { ConnectionHealth.isRelayConnection(it) }

        if (directCandidates.isNotEmpty()) {
            val winner = findBestReachableCandidate(directCandidates, settings.activeToken, api)
            if (winner != null) {
                if (!MediaUrlBuilder.sameOrigin(winner.uri, settings.activeBaseUrl)) {
                    settingsRepository.updateActiveBaseUrlIfMatches(
                        expectedServerId = settings.activeServerId,
                        expectedOldBaseUrl = settings.activeBaseUrl,
                        newBaseUrl = winner.uri
                    )
                }
                return ConnectionHealth.classify(
                    activeBaseUrl = winner.uri,
                    hasCredentials = true,
                    savedServers = settings.savedServers,
                    activeServerId = settings.activeServerId
                )
            }
        }
        return ConnectionHealth.classify(
            activeBaseUrl = settings.activeBaseUrl,
            hasCredentials = settings.hasServerCredentials,
            savedServers = settings.savedServers,
            activeServerId = settings.activeServerId
        )
    }

    suspend fun logout() {
        val downloadedPlaylistKeys = try {
            downloadedPlaylistKeysProvider()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            emptySet()
        }
        settingsRepository.clearCredentials(downloadedPlaylistKeys)
    }

    private inline fun <T> runCatchingCancellable(block: () -> T): Result<T> = try {
        Result.success(block())
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (t: Throwable) {
        Result.failure(t)
    }

    companion object {
        const val DEFAULT_POLL_INTERVAL_MS = 2_500L
        const val DEFAULT_MAX_ATTEMPTS = 240 // 10 minutes
        private val TERMINAL_PIN_STATUS_CODES = setOf(401, 403, 404, 410)
        private val FAILOVER_HTTP_STATUS_CODES = setOf(502, 503, 504)

        fun validateManualServerUrl(rawBaseUrl: String): String {
            val normalized = MediaUrlBuilder.normalizeBaseUrl(rawBaseUrl)
            val parsed = normalized.toHttpUrlOrNull()
            require(
                parsed != null &&
                    (normalized.startsWith("http://", ignoreCase = true) ||
                        normalized.startsWith("https://", ignoreCase = true)) &&
                    parsed.host.isNotBlank()
            ) {
                "Enter a valid http:// or https:// server URL."
            }
            require(parsed.query == null && parsed.fragment == null) {
                "Enter a base server URL without query or fragment."
            }
            require(parsed.username.isEmpty() && parsed.password.isEmpty()) {
                "Enter a server URL without embedded credentials."
            }
            return normalized
        }

        fun resolveActiveSection(
            sections: List<LibrarySection>,
            currentSectionId: String
        ): LibrarySection? {
            if (sections.isEmpty()) return null
            if (currentSectionId.isNotBlank()) {
                sections.firstOrNull { it.id == currentSectionId }?.let { return it }
            }
            return sections.first()
        }

        fun isFailoverEligible(error: Throwable): Boolean = when (error) {
            is CancellationException -> false
            is MediaServerApiException -> error.statusCode in FAILOVER_HTTP_STATUS_CODES
            is IOException -> true
            else -> false
        }

        fun orderedFailoverCandidates(
            settings: AppSettings,
            excludeBaseUrls: Set<String> = emptySet(),
            skipLanOnCellular: Boolean = false
        ): List<SavedServerConnection> {
            if (settings.activeServerId.isBlank()) return emptyList()
            val server = settings.savedServers.firstOrNull {
                it.clientIdentifier == settings.activeServerId
            } ?: return emptyList()
            return server.connections
                .filter { conn ->
                    conn.uri.isNotBlank() &&
                        excludeBaseUrls.none { excluded -> MediaUrlBuilder.sameOrigin(excluded, conn.uri) } &&
                        !(skipLanOnCellular && ConnectionHealth.isPrivateOrLinkLocalLanUrl(conn.uri))
                }
                .distinctBy { conn ->
                    conn.uri.toHttpUrlOrNull()?.let { "${it.scheme}://${it.host}:${it.port}" }
                        ?: conn.uri.lowercase()
                }
                .sortedWith(MediaServerApi.FailoverConnectionComparator)
        }

        suspend fun <T> executeAcrossCandidates(
            candidates: List<String>,
            token: String,
            action: suspend (baseUrl: String, token: String) -> T
        ): Pair<T, String> {
            require(candidates.isNotEmpty()) { "No server connections available." }
            var lastError: Throwable? = null
            for ((index, candidateUrl) in candidates.withIndex()) {
                try {
                    return action(candidateUrl, token) to candidateUrl
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (err: Throwable) {
                    lastError = err
                    if (!isFailoverEligible(err) || index == candidates.lastIndex) {
                        throw err
                    }
                }
            }
            throw lastError ?: IllegalStateException("No server connections available.")
        }

        suspend fun findBestReachableCandidate(
            candidates: List<SavedServerConnection>,
            token: String,
            api: MediaServerApi
        ): SavedServerConnection? = coroutineScope {
            candidates.map { conn ->
                async(Dispatchers.IO) {
                    val isRemote = !conn.local || conn.relay
                    val startNanos = System.nanoTime()
                    val reachable = api.probeConnection(conn.uri, token, isRemote = isRemote)
                    val elapsedMs = if (reachable) {
                        TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos)
                    } else {
                        Long.MAX_VALUE
                    }
                    conn.copy(reachable = reachable, latencyMs = elapsedMs)
                }
            }.awaitAll()
                .sortedWith(MediaServerApi.ConnectionComparator)
                .firstOrNull { it.reachable }
        }
    }
}
