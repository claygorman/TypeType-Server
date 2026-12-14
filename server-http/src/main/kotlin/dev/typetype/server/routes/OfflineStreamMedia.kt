package dev.typetype.server.routes

import dev.typetype.server.models.StreamResponse
import dev.typetype.server.services.offline.OfflineMediaLink
import kotlinx.coroutines.CancellationException
import org.slf4j.LoggerFactory

private val logger = LoggerFactory.getLogger("dev.typetype.server.routes.OfflineStreamMedia")

internal suspend fun StreamResponse.withOfflineMedia(
    url: String,
    userId: String?,
    offlineMedia: (suspend (String, String) -> OfflineMediaLink?)?,
): StreamResponse {
    if (offlineMedia == null || userId == null || userId.startsWith("guest:")) return this
    val media = try {
        offlineMedia(url, userId)
    } catch (error: CancellationException) {
        throw error
    } catch (error: Exception) {
        logger.warn("offline_cache event=lookup_failed error={}", error.javaClass.simpleName)
        null
    }
    return if (media == null) this else copy(
        offlineMediaUrl = media.url,
        offlineMediaType = media.mimeType,
        offlineMediaHeight = media.height,
        offlineMediaFps = media.fps,
        offlineMediaCodec = media.videoCodec,
        offlineMediaSizeBytes = media.sizeBytes,
        offlineMediaSavedAt = media.savedAt,
        offlineMediaPlaylists = media.playlists,
    )
}
