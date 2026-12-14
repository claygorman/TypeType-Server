package dev.typetype.server.models

import kotlinx.serialization.Serializable

@Serializable
data class OfflineMediaPlaylistItem(
    val id: String,
    val name: String,
)
