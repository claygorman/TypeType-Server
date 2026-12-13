package dev.typetype.server

import dev.typetype.server.routes.withOfflineMedia
import dev.typetype.server.services.offline.OfflineMediaLink
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class OfflineStreamMediaTest {
    private val link: suspend (String) -> OfflineMediaLink? = { OfflineMediaLink("/api/offline-media/aaaaaaaaaaa?token=t", "video/webm", 1080, 60, "vp09", 812L) }

    @Test
    fun `signed-in users get the offline copy url and type`() = runBlocking {
        val response = testStreamResponse().withOfflineMedia("https://youtu.be/aaaaaaaaaaa", TEST_USER_ID, link)
        assertEquals("/api/offline-media/aaaaaaaaaaa?token=t", response.offlineMediaUrl)
        assertEquals("video/webm", response.offlineMediaType)
        assertEquals(1080, response.offlineMediaHeight)
        assertEquals(60, response.offlineMediaFps)
        assertEquals("vp09", response.offlineMediaCodec)
        assertEquals(812L, response.offlineMediaSizeBytes)
    }

    @Test
    fun `guests and anonymous requests never get an offline copy`() = runBlocking {
        assertNull(testStreamResponse().withOfflineMedia("https://youtu.be/aaaaaaaaaaa", null, link).offlineMediaUrl)
        assertNull(testStreamResponse().withOfflineMedia("https://youtu.be/aaaaaaaaaaa", "guest:1", link).offlineMediaUrl)
    }

    @Test
    fun `a failing lookup leaves the stream response unchanged`() = runBlocking {
        val response = testStreamResponse().withOfflineMedia("https://youtu.be/aaaaaaaaaaa", TEST_USER_ID) { error("db down") }
        assertNull(response.offlineMediaUrl)
    }
}
