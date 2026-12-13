package dev.typetype.server.services.offline

import dev.typetype.server.models.AudioStreamItem
import dev.typetype.server.models.VideoStreamItem

object OfflineFormatChooser {
    private const val UNCAPPED_HEIGHT = 4320
    private val supportedCodecs = listOf("avc1", "vp09", "vp9", "av01")

    fun choose(videos: List<VideoStreamItem>, audios: List<AudioStreamItem>, targetHeight: Int?): OfflineVideoFormat {
        val candidates = videos.filter { it.height > 0 && codecFamily(it) != null }
        val fitting = candidates.filter { targetHeight == null || effectiveHeight(it) <= targetHeight }
            .ifEmpty { candidates.filter { effectiveHeight(it) == candidates.minOf(::effectiveHeight) } }
        val chosen = fitting.maxWithOrNull(
            compareBy<VideoStreamItem> { effectiveHeight(it) }
                .thenByDescending { codecRank(it) }
                .thenBy { it.bitrate ?: 0 },
        ) ?: return OfflineVideoFormat(container = "mp4", videoCodec = null, height = targetHeight ?: UNCAPPED_HEIGHT)
        val audioBytes = audios.maxOfOrNull { it.contentLength } ?: 0L
        return OfflineVideoFormat(
            container = chosen.mimeType.substringAfter('/').substringBefore(';').trim().ifBlank { "mp4" },
            videoCodec = chosen.codec?.substringBefore('.')?.lowercase(),
            height = chosen.height,
            expectedBytes = chosen.contentLength.takeIf { it > 0L }?.plus(audioBytes),
        )
    }

    fun targetHeight(defaultQuality: String?): Int? {
        val value = defaultQuality?.trim()?.lowercase().orEmpty()
        if (value == "auto") return null
        return Regex("(\\d+)").find(value)?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it > 0 } ?: DEFAULT_HEIGHT
    }

    private fun effectiveHeight(stream: VideoStreamItem): Int =
        if (stream.width > 0) minOf(stream.width, stream.height) else stream.height

    private fun codecFamily(stream: VideoStreamItem): String? {
        val codec = stream.codec?.lowercase() ?: return null
        return supportedCodecs.firstOrNull { codec.startsWith(it) }
    }

    private fun codecRank(stream: VideoStreamItem): Int = when (codecFamily(stream)) {
        "avc1" -> 0
        "vp09", "vp9" -> 1
        else -> 2
    }

    const val DEFAULT_HEIGHT = 1080
}
