package io.github.wristtunes.data.api.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * Brand-neutral DTOs for the personal media server REST API (`Accept: application/json`).
 */

@Serializable
data class PinResponseDto(
    val id: Long,
    val code: String,
    val authToken: String? = null,
    val expiresIn: Int? = null,
    val expiresAt: String? = null,
    val trusted: Boolean = false
)

@Serializable
data class ServerResourceDto(
    val name: String = "",
    val product: String = "",
    val provides: String = "",
    val clientIdentifier: String = "",
    val accessToken: String? = null,
    val owned: Boolean = false,
    val presence: Boolean = false,
    val connections: List<ServerConnectionDto> = emptyList()
)

@Serializable
data class ServerConnectionDto(
    val protocol: String = "http",
    val address: String = "",
    val port: Int = 32400,
    val uri: String = "",
    val local: Boolean = false,
    val relay: Boolean = false,
    @SerialName("IPv6")
    val ipv6: Boolean = false
)

@Serializable
data class MediaContainerEnvelopeDto(
    @SerialName("MediaContainer")
    val mediaContainer: MediaContainerDto = MediaContainerDto()
)

@Serializable
data class MediaContainerDto(
    val size: Int = 0,
    val totalSize: Int? = null,
    val title1: String? = null,
    val title2: String? = null,
    @SerialName("Directory")
    val directories: List<DirectoryDto> = emptyList(),
    @SerialName("Metadata")
    val metadata: List<MetadataDto> = emptyList(),
    @SerialName("Hub")
    val hubs: List<HubDto> = emptyList()
)

@Serializable
data class HubDto(
    val hubIdentifier: String? = null,
    val title: String? = null,
    val type: String? = null,
    val context: String? = null,
    @SerialName("Metadata")
    val metadata: List<MetadataDto> = emptyList()
)

@Serializable
data class DirectoryDto(
    val key: String = "",
    val type: String = "",
    val title: String = "",
    val art: String? = null,
    val thumb: String? = null,
    val uuid: String? = null
)

@Serializable
data class MetadataDto(
    val ratingKey: String = "",
    val key: String = "",
    val parentRatingKey: String? = null,
    val grandparentRatingKey: String? = null,
    val type: String = "",
    val title: String = "",
    val parentTitle: String? = null,
    val grandparentTitle: String? = null,
    val originalTitle: String? = null,
    val summary: String? = null,
    val thumb: String? = null,
    val parentThumb: String? = null,
    val grandparentThumb: String? = null,
    val art: String? = null,
    val year: Int? = null,
    val index: Int? = null,
    val parentIndex: Int? = null,
    val duration: Long? = null,
    val leafCount: Int? = null,
    val playlistType: String? = null,
    val subtype: String? = null,
    val uri: String? = null,
    val userRating: Float? = null,
    val addedAt: Long? = null,
    @SerialName("Media")
    val media: List<MediaItemDto> = emptyList()
)

@Serializable
data class MediaItemDto(
    val id: Long? = null,
    val duration: Long? = null,
    val bitrate: Int? = null,
    val audioChannels: Int? = null,
    val audioCodec: String? = null,
    val container: String? = null,
    @SerialName("Part")
    val parts: List<MediaPartDto> = emptyList()
)

@Serializable
data class MediaPartDto(
    val id: Long? = null,
    val key: String = "",
    val duration: Long? = null,
    val size: Long? = null,
    val container: String? = null,
    val file: String? = null,
    @SerialName("Stream")
    val streams: List<StreamDto> = emptyList()
)

@Serializable
data class StreamDto(
    val id: Long? = null,
    val streamType: Int? = null,
    val codec: String? = null,
    val bitrate: Int? = null,
    val channels: Int? = null,
    val gain: JsonPrimitive? = null,
    val loudness: JsonPrimitive? = null,
    val peak: JsonPrimitive? = null
) {
    fun parseGainDb(): Float? =
        gain?.contentOrNull?.toFloatOrNull()?.takeIf { it.isFinite() }
}
