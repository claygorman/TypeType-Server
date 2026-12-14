package dev.typetype.server.services.offline

import dev.typetype.server.TEST_USER_ID
import dev.typetype.server.TestDatabase
import dev.typetype.server.models.PlaylistItem
import dev.typetype.server.models.PlaylistVideoItem
import dev.typetype.server.services.PlaylistService
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class OfflinePlaylistServiceTest {
    @TempDir
    lateinit var dir: File

    private val playlists = PlaylistService()
    private val tokens = OfflineMediaTokenService("secret")
    private val first = "https://www.youtube.com/watch?v=aaaaaaaaaaa"
    private val shared = "https://www.youtube.com/watch?v=bbbbbbbbbbb"

    companion object {
        @BeforeAll
        @JvmStatic
        fun initDb() { TestDatabase.setup() }
    }

    @BeforeEach
    fun clean() { TestDatabase.truncateAll() }

    private fun service() = OfflinePlaylistService(OfflineCacheConfig(dir), tokens)

    private suspend fun playlist(vararg urls: String, name: String = "P", userId: String = TEST_USER_ID): String {
        val id = playlists.create(userId, PlaylistItem(name = name)).id
        urls.forEach { playlists.addVideo(userId, id, PlaylistVideoItem(url = it, title = "T", thumbnail = "", duration = 60)) }
        return id
    }

    private suspend fun markReady(service: OfflinePlaylistService, url: String, height: Int? = null, fps: Int? = null, codec: String? = null) {
        val queue = OfflineDownloadQueue()
        val key = OfflineVideoKey.of(url)
        queue.markDownloading(OfflineDownloadCandidate(key, url, TEST_USER_ID, 60))
        File(dir, "$key.mp4").writeBytes(ByteArray(4))
        queue.markReady(key, OfflineDownloadOutcome.Ready("$key.mp4", 4, height, fps, codec))
    }

    @Test
    fun `status lists every video in playlist order as none until enabled`() = runBlocking {
        val id = playlist(first, shared)
        val status = checkNotNull(service().status(TEST_USER_ID, id))
        assertFalse(status.enabled)
        assertEquals(listOf(first, shared), status.videos.map { it.url })
        assertEquals(listOf("none", "none"), status.videos.map { it.status })
    }

    @Test
    fun `other users cannot see or enable the playlist`() = runBlocking {
        val id = playlist(first)
        assertNull(service().status("someone-else", id))
        assertNull(service().enable("someone-else", id))
    }

    @Test
    fun `enable queues the videos and the worker queue picks them in order`() = runBlocking {
        val id = playlist(first, shared)
        val status = checkNotNull(service().enable(TEST_USER_ID, id))
        assertTrue(status.enabled)
        assertEquals(listOf("queued", "queued"), status.videos.map { it.status })
        assertEquals(OfflineVideoKey.of(first), OfflineDownloadQueue().next()?.videoKey)
    }

    @Test
    fun `failed videos back off and stop after three attempts`() = runBlocking {
        var now = 1_000_000L
        val queue = OfflineDownloadQueue { now }
        val id = playlist(first)
        service().enable(TEST_USER_ID, id)
        val candidate = checkNotNull(queue.next())
        repeat(OfflineDownloadQueue.MAX_ATTEMPTS) { attempt ->
            queue.markDownloading(candidate)
            queue.markFailed(candidate.videoKey, "boom")
            assertNull(queue.next())
            now += OfflineDownloadQueue.retryDelayMs(attempt + 1)
        }
        assertNull(queue.next())
        assertEquals("failed", service().status(TEST_USER_ID, id)?.videos?.single()?.status)
    }

    @Test
    fun `ready copies get a signed media url and are served only with the token`() = runBlocking {
        val service = service()
        val id = playlist(first)
        service.enable(TEST_USER_ID, id)
        markReady(service, first)
        val url = checkNotNull(service.mediaFor(first)?.url)
        val key = OfflineVideoKey.of(first)
        assertTrue(url.startsWith("/api/offline-media/$key?token="))
        assertNotNull(service.readyFile(key, url.substringAfter("token=")))
        assertNull(service.readyFile(key, "bad"))
        assertNull(service.mediaFor(shared))
    }

    @Test
    fun `disable with deleteFiles keeps copies another enabled playlist still needs`() = runBlocking {
        val service = service()
        val one = playlist(first, shared)
        val two = playlist(shared)
        service.enable(TEST_USER_ID, one)
        service.enable(TEST_USER_ID, two)
        markReady(service, first)
        markReady(service, shared)
        val status = checkNotNull(service.disable(TEST_USER_ID, one, deleteFiles = true))
        assertFalse(status.enabled)
        assertEquals(listOf("none", "ready"), status.videos.map { it.status })
        assertFalse(File(dir, "${OfflineVideoKey.of(first)}.mp4").exists())
        assertTrue(File(dir, "${OfflineVideoKey.of(shared)}.mp4").exists())
    }

    @Test
    fun `disable without deleteFiles keeps the copies`() = runBlocking {
        val service = service()
        val id = playlist(first)
        service.enable(TEST_USER_ID, id)
        markReady(service, first)
        service.disable(TEST_USER_ID, id, deleteFiles = false)
        assertEquals("ready", service.status(TEST_USER_ID, id)?.videos?.single()?.status)
    }

    @Test
    fun `status carries live progress while downloading and height plus ready bytes once ready`() = runBlocking {
        val service = service()
        val id = playlist(first, shared)
        service.enable(TEST_USER_ID, id)
        markReady(service, first, height = 1080, fps = 60, codec = "avc1")
        val key = OfflineVideoKey.of(shared)
        OfflineDownloadQueue().markDownloading(OfflineDownloadCandidate(key, shared, TEST_USER_ID, 60))
        service.progress.update(OfflineProgressSnapshot(key, progressPercent = 72, etaSeconds = 24, height = 2160))
        val status = checkNotNull(service.status(TEST_USER_ID, id))
        val (ready, downloading) = status.videos
        assertEquals(4L, status.readyBytes)
        assertEquals(1080, ready.height)
        assertEquals(60, ready.fps)
        val media = checkNotNull(service.mediaFor(first))
        assertEquals(1080, media.height)
        assertEquals(60, media.fps)
        assertEquals("avc1", media.videoCodec)
        assertEquals(4L, media.sizeBytes)
        assertNull(ready.progressPercent)
        assertEquals("downloading", downloading.status)
        assertEquals(72, downloading.progressPercent)
        assertEquals(24L, downloading.etaSeconds)
        assertNull(downloading.height)
        service.progress.clear(key)
        assertNull(service.status(TEST_USER_ID, id)?.videos?.get(1)?.progressPercent)
    }

    @Test
    fun `media lists the user's offline playlists holding the video and when it was saved`() = runBlocking {
        val service = service()
        val music = playlist(first, shared, name = "Music")
        playlist(first, name = "Not offline")
        val mixes = playlist("https://youtu.be/aaaaaaaaaaa", name = "Mixes")
        val other = playlist(first, name = "Theirs", userId = "someone-else")
        playlist(shared, name = "Shared only").also { service.enable(TEST_USER_ID, it) }
        service.enable(TEST_USER_ID, music)
        service.enable(TEST_USER_ID, mixes)
        service.enable("someone-else", other)
        markReady(service, first)
        val media = checkNotNull(service.mediaFor(first, TEST_USER_ID))
        assertEquals(listOf(mixes to "Mixes", music to "Music"), media.playlists.map { it.id to it.name })
        assertNotNull(media.savedAt)
        assertEquals(listOf("Theirs"), service.mediaFor(first, "someone-else")?.playlists?.map { it.name })
        assertEquals(emptyList<Any>(), service.mediaFor(first)?.playlists)
    }
}
