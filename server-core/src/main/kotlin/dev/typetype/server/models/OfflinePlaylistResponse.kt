package dev.typetype.server.models

import kotlinx.serialization.Serializable

@Serializable
data class OfflinePlaylistResponse(
    val available: Boolean,
    val enabled: Boolean,
    val videos: List<OfflineVideoStatusItem>,
    val readyBytes: Long = 0,
)
