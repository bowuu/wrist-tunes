package io.github.wristtunes.data.repository

import io.github.wristtunes.data.api.MediaServerApi
import io.github.wristtunes.data.api.MediaUrlBuilder
import io.github.wristtunes.data.model.LibrarySection
import io.github.wristtunes.data.model.PinChallenge
import io.github.wristtunes.data.model.SavedServer
import io.github.wristtunes.data.model.SavedServerConnection
import io.github.wristtunes.data.settings.SettingsRepository
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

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
    private val settingsRepository: SettingsRepository
) {
    suspend fun requestPin(): Result<PinChallenge> = runCatching {
        api.createPin()
    }

    /**
     * Polls the PIN status endpoint every 2.5 seconds until an auth token is returned
     * or the maximum polling window is exceeded.
     */
    fun pollForToken(
        challenge: PinChallenge,
        pollIntervalMs: Long = DEFAULT_POLL_INTERVAL_MS,
        maxAttempts: Int = DEFAULT_MAX_ATTEMPTS
    ): Flow<PinPollState> = flow {
        emit(PinPollState.Waiting(challenge))
        repeat(maxAttempts) {
            delay(pollIntervalMs)
            val response = runCatching { api.pollPin(challenge.id) }
            val dto = response.getOrNull()
            if (dto != null) {
                val token = dto.authToken
                if (!token.isNullOrBlank()) {
                    emit(PinPollState.Linked(token))
                    return@flow
                }
            }
        }
        emit(PinPollState.Error("PIN expired before linking. Please request a new code."))
    }

    suspend fun discoverAndConnectBestServer(accountToken: String): ServerSelectionResult {
        val servers = runCatching { api.discoverReachableServers(accountToken) }
            .getOrElse { error ->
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
        val section = runCatching {
            api.getMusicSections(connection.uri, server.accessToken).firstOrNull()
        }.getOrNull()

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
    ): Result<LibrarySection?> = runCatching {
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
    ): Result<LibrarySection?> = runCatching {
        val normalized = MediaUrlBuilder.normalizeBaseUrl(rawBaseUrl)
        val token = rawToken.trim()
        require(normalized.startsWith("http://") || normalized.startsWith("https://")) {
            "Server URL must start with http:// or https://"
        }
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

    suspend fun refreshMusicSections(baseUrl: String, token: String): Result<List<LibrarySection>> =
        runCatching {
            val sections = api.getMusicSections(baseUrl, token)
            sections.firstOrNull()?.let {
                settingsRepository.setActiveSection(it.id, it.title)
            }
            sections
        }

    suspend fun logout() {
        settingsRepository.clearCredentials()
    }

    companion object {
        const val DEFAULT_POLL_INTERVAL_MS = 2_500L
        const val DEFAULT_MAX_ATTEMPTS = 240 // 10 minutes
    }
}
