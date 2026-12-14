package dev.typetype.server

import dev.typetype.server.models.OfflineMediaPlaylistItem
import dev.typetype.server.routes.withOfflineMedia
import dev.typetype.server.services.offline.OfflineMediaLink
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class OfflineStreamMediaTest {
    private val keptBy = listOf(OfflineMediaPlaylistItem("p1", "Watch later"))
    private var lookedUpFor: String? = null
    private val link: suspend (String, String) -> OfflineMediaLink? = { _, userId ->
        lookedUpFor = userId
        OfflineMediaLink("/api/offline-media/aaaaaaaaaaa?token=t", "video/webm", 1080, 60, "vp09", 812L, 1_700_000_000_000L, keptBy)
    }

    @Test
    fun `signed-in users get the offline copy url and type`() = runBlocking {
        val response = testStreamResponse().withOfflineMedia("https://youtu.be/aaaaaaaaaaa", TEST_USER_ID, link)
        assertEquals("/api/offline-media/aaaaaaaaaaa?token=t", response.offlineMediaUrl)
        assertEquals("video/webm", response.offlineMediaType)
        assertEquals(1080, response.offlineMediaHeight)
        assertEquals(60, response.offlineMediaFps)
        assertEquals("vp09", response.offlineMediaCodec)
        assertEquals(812L, response.offlineMediaSizeBytes)
        assertEquals(1_700_000_000_000L, response.offlineMediaSavedAt)
        assertEquals(keptBy, response.offlineMediaPlaylists)
        assertEquals(TEST_USER_ID, lookedUpFor)
    }

    @Test
    fun `guests and anonymous requests never get an offline copy`() = runBlocking {
        assertNull(testStreamResponse().withOfflineMedia("https://youtu.be/aaaaaaaaaaa", null, link).offlineMediaUrl)
        val guest = testStreamResponse().withOfflineMedia("https://youtu.be/aaaaaaaaaaa", "guest:1", link)
        assertNull(guest.offlineMediaUrl)
        assertNull(guest.offlineMediaPlaylists)
        assertNull(lookedUpFor)
    }

    @Test
    fun `a failing lookup leaves the stream response unchanged`() = runBlocking {
        val response = testStreamResponse().withOfflineMedia("https://youtu.be/aaaaaaaaaaa", TEST_USER_ID) { _, _ -> error("db down") }
        assertNull(response.offlineMediaUrl)
        assertNull(response.offlineMediaSavedAt)
        assertNull(response.offlineMediaPlaylists)
    }
}
