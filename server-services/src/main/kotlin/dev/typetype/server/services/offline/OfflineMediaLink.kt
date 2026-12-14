package dev.typetype.server.services.offline

import dev.typetype.server.models.OfflineMediaPlaylistItem

data class OfflineMediaLink(val url: String, val mimeType: String, val height: Int? = null,
    val fps: Int? = null,
    val videoCodec: String? = null,
    val sizeBytes: Long? = null,
    val savedAt: Long? = null,
    val playlists: List<OfflineMediaPlaylistItem> = emptyList(),
)
