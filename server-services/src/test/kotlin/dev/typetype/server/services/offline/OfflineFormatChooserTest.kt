package dev.typetype.server.services.offline

import dev.typetype.server.models.VideoStreamItem
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class OfflineFormatChooserTest {
    private fun video(height: Int, codec: String, mime: String, width: Int = height * 16 / 9, bytes: Long = 0) = VideoStreamItem(
        url = "u", mimeType = "$mime; codecs=\"$codec\"", format = "", resolution = "${height}p", bitrate = height * 1000,
        codec = codec, isVideoOnly = true, itag = height, width = width, height = height, fps = 30, contentLength = bytes,
        initStart = 0, initEnd = 0, indexStart = 0, indexEnd = 0,
    )

    private val streams = listOf(
        video(1080, "avc1.640028", "video/mp4"),
        video(1080, "vp09.00.40.08", "video/webm"),
        video(2160, "vp09.00.51.08", "video/webm", bytes = 900),
        video(2160, "av01.0.12M.08", "video/mp4"),
    )

    @Test
    fun `quality setting maps to a height cap`() {
        assertEquals(2160, OfflineFormatChooser.targetHeight("2160p"))
        assertEquals(1080, OfflineFormatChooser.targetHeight(null))
        assertNull(OfflineFormatChooser.targetHeight("auto"))
    }

    @Test
    fun `4K setting takes the 4K stream preferring vp9 over av1`() {
        assertEquals(OfflineVideoFormat("webm", "vp09", 2160, 900, targetHeight = 2160), OfflineFormatChooser.choose(streams, emptyList(), 2160))
    }

    @Test
    fun `1080p setting prefers h264 at 1080p`() {
        assertEquals(OfflineVideoFormat("mp4", "avc1", 1080, targetHeight = 1080), OfflineFormatChooser.choose(streams, emptyList(), 1080))
    }

    @Test
    fun `a 4K setting on a 1080p video takes 1080p`() {
        assertEquals(1080, OfflineFormatChooser.choose(streams.take(2), emptyList(), 2160).height)
    }

    @Test
    fun `portrait videos are capped by their short side`() {
        val portrait = listOf(video(1920, "avc1.640028", "video/mp4", width = 1080), video(1280, "avc1.64001f", "video/mp4", width = 720))
        assertEquals(1920, OfflineFormatChooser.choose(portrait, emptyList(), 1080).height)
    }

    @Test
    fun `no stream info at 1080p or below leaves the codec to the downloader`() {
        val format = OfflineFormatChooser.choose(emptyList(), emptyList(), 1080)
        assertEquals(OfflineVideoFormat("mp4", null, 1080, targetHeight = 1080, source = OfflineVideoFormat.SOURCE_FALLBACK), format)
    }

    @Test
    fun `no stream info above 1080p asks for vp9 so 4K is not capped by avc1`() {
        assertEquals("vp09", OfflineFormatChooser.choose(emptyList(), emptyList(), 2160).videoCodec)
        assertEquals(1440, OfflineFormatChooser.choose(emptyList(), emptyList(), 1440).height)
        val uncapped = OfflineFormatChooser.choose(emptyList(), emptyList(), null)
        assertEquals("vp09", uncapped.videoCodec)
        assertEquals(OfflineVideoFormat.SOURCE_FALLBACK, uncapped.source)
    }
}
