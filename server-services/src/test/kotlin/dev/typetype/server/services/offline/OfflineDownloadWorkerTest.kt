package dev.typetype.server.services.offline

import dev.typetype.server.TEST_USER_ID
import dev.typetype.server.TestDatabase
import dev.typetype.server.models.PlaylistItem
import dev.typetype.server.models.PlaylistVideoItem
import dev.typetype.server.services.PlaylistService
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class OfflineDownloadWorkerTest {
    @TempDir
    lateinit var dir: File

    private val url = "https://www.youtube.com/watch?v=aaaaaaaaaaa"
    private val download = mockk<OfflineVideoDownload>()

    companion object {
        @BeforeAll
        @JvmStatic
        fun initDb() { TestDatabase.setup() }
    }

    @BeforeEach
    fun clean() { TestDatabase.truncateAll() }

    private suspend fun setup(space: OfflineDiskSpace): Pair<OfflinePlaylistService, OfflineDownloadWorker> {
        val service = OfflinePlaylistService(OfflineCacheConfig(dir), OfflineMediaTokenService("secret"))
        val playlists = PlaylistService()
        val id = playlists.create(TEST_USER_ID, PlaylistItem(name = "P")).id
        playlists.addVideo(TEST_USER_ID, id, PlaylistVideoItem(url = url, title = "T", thumbnail = "", duration = 60))
        service.enable(TEST_USER_ID, id)
        val guard = OfflineDiskGuard(90) { space }
        val worker = OfflineDownloadWorker(service, OfflineDownloadQueue(), download, OfflineFileStore(dir, guard), guard)
        return service to worker
    }

    private suspend fun OfflinePlaylistService.only() =
        checkNotNull(status(TEST_USER_ID, PlaylistService().getAll(TEST_USER_ID).single().id)).videos.single()

    @Test
    fun `a ready download is recorded with its size`() = runBlocking {
        val (service, worker) = setup(OfflineDiskSpace(1_000_000_000_000, 900_000_000_000))
        coEvery { download.run(any(), any(), any()) } returns OfflineDownloadOutcome.Ready("aaaaaaaaaaa.mp4", 42)
        assertTrue(worker.runOnce())
        assertEquals("ready", service.only().status)
        assertEquals(42L, service.only().sizeBytes)
        assertFalse(worker.runOnce())
    }

    @Test
    fun `live progress is dropped when the download ends`() = runBlocking {
        val (service, worker) = setup(OfflineDiskSpace(1_000_000_000_000, 900_000_000_000))
        val key = OfflineVideoKey.of(url)
        coEvery { download.run(any(), any(), any()) } answers {
            service.progress.update(OfflineProgressSnapshot(key, progressPercent = 50))
            OfflineDownloadOutcome.Failed("boom")
        }
        assertTrue(worker.runOnce())
        assertEquals(null, service.progress.forVideo(key))
    }

    @Test
    fun `a full disk leaves the video queued with a pause message and starts nothing`() = runBlocking {
        val (service, worker) = setup(OfflineDiskSpace(1_000, 50))
        assertFalse(worker.runOnce())
        val video = service.only()
        assertEquals("queued", video.status)
        assertEquals("Paused: server disk is 90% full", video.error)
        coVerify(exactly = 0) { download.run(any(), any(), any()) }
    }

    @Test
    fun `a failed download records a short error and an attempt`() = runBlocking {
        val (service, worker) = setup(OfflineDiskSpace(1_000_000_000_000, 900_000_000_000))
        coEvery { download.run(any(), any(), any()) } throws IllegalStateException("Downloader returned 502")
        assertTrue(worker.runOnce())
        val video = service.only()
        assertEquals("failed", video.status)
        assertEquals("Downloader returned 502", video.error)
    }
}
