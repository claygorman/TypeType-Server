package dev.typetype.server.services.offline

data class OfflineVideoFormat(
    val container: String,
    val videoCodec: String?,
    val height: Int,
    val expectedBytes: Long? = null,
)
