package dev.typetype.server.services.offline

data class OfflineMediaLink(val url: String, val mimeType: String, val height: Int? = null,
    val fps: Int? = null,
    val videoCodec: String? = null,
    val sizeBytes: Long? = null,
)
