package io.github.wristtunes.data.api

import io.github.wristtunes.data.api.dto.HubDto
import io.github.wristtunes.data.api.dto.MetadataDto
import io.github.wristtunes.data.model.MediaStation
import java.util.Locale

/**
 * Pure helpers for Plex Pass Sonic Analysis, library radio hubs, and safe station URI mapping.
 */
object SonicRadioHelper {

    fun extractStationsFromMetadata(items: List<MetadataDto>): List<MediaStation> =
        items.mapNotNull { dto ->
            val key = dto.key.trim().takeIf { it.isNotEmpty() }
                ?: dto.ratingKey.trim().takeIf { it.isNotEmpty() }
                    ?.let { "/library/metadata/$it" }
                ?: return@mapNotNull null
            MediaStation(
                key = key,
                title = dto.title.ifBlank { "Radio Station" },
                subtitle = dto.summary?.takeIf { it.isNotBlank() }
                    ?: dto.subtype?.takeIf { it.isNotBlank() }
                    ?: "Server Radio",
                thumbPath = dto.thumb ?: dto.art ?: dto.parentThumb,
                uri = dto.uri?.takeIf { it.isNotBlank() },
                stationType = dto.subtype?.takeIf { it.isNotBlank() } ?: dto.type.ifBlank { "station" }
            )
        }.distinctBy { it.key }

    fun extractStationsFromHubs(hubs: List<HubDto>): List<MediaStation> {
        val stationHubs = hubs.filter { hub ->
            val id = hub.hubIdentifier.orEmpty().lowercase(Locale.US)
            val title = hub.title.orEmpty().lowercase(Locale.US)
            val context = hub.context.orEmpty().lowercase(Locale.US)
            id.contains("station") ||
                id.contains("radio") ||
                title.contains("station") ||
                title.contains("radio") ||
                context.contains("station")
        }
        return stationHubs.flatMap { hub -> extractStationsFromMetadata(hub.metadata) }
            .distinctBy { it.key }
    }

    fun buildLibraryItemUri(serverId: String, itemPath: String): String {
        val normalizedPath = if (itemPath.startsWith('/')) itemPath else "/$itemPath"
        val safeServerId = serverId.trim().ifBlank { "local" }
        return "server://$safeServerId/com.plexapp.plugins.library$normalizedPath"
    }

    fun buildTrackRadioUri(serverId: String, ratingKey: String): String =
        buildLibraryItemUri(serverId, "/library/metadata/$ratingKey")

    fun buildStationPlayQueueUri(serverId: String, station: MediaStation): String {
        val explicit = station.uri?.trim()
        if (!explicit.isNullOrBlank()) return explicit
        return buildLibraryItemUri(serverId, station.key)
    }

    fun isSafeRelativePlexPath(rawPath: String): Boolean {
        val trimmed = rawPath.trim()
        return trimmed.startsWith('/') &&
            !trimmed.startsWith("//") &&
            !trimmed.contains("://") &&
            !trimmed.contains('\\') &&
            trimmed.none { it.code < 0x20 || it.code == 0x7F }
    }
}
