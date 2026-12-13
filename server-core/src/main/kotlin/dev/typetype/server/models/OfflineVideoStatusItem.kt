package dev.typetype.server.models

import kotlinx.serialization.Serializable

@Serializable
data class OfflineVideoStatusItem(
    val url: String,
    val status: String,
    val sizeBytes: Long? = null,
    val error: String? = null,
)
