package dev.typetype.server.services.offline

data class OfflineVideoFormat(
    val container: String,
    val videoCodec: String?,
    val height: Int,
    val expectedBytes: Long? = null,
    val targetHeight: Int? = null,
    val source: String = SOURCE_STREAM_INFO,
) {
    companion object {
        const val SOURCE_STREAM_INFO = "stream_info"
        const val SOURCE_FALLBACK = "fallback"
    }
}
