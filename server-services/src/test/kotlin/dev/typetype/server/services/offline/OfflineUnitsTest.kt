package dev.typetype.server.services.offline

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.ByteArrayInputStream
import java.io.File

class OfflineUnitsTest {
    @TempDir
    lateinit var dir: File

    @Test
    fun `youtube urls share the video id as key`() {
        assertEquals("dQw4w9WgXcQ", OfflineVideoKey.of("https://www.youtube.com/watch?v=dQw4w9WgXcQ&t=3"))
        assertEquals("dQw4w9WgXcQ", OfflineVideoKey.of("https://youtu.be/dQw4w9WgXcQ"))
        assertEquals("dQw4w9WgXcQ", OfflineVideoKey.of("https://m.youtube.com/shorts/dQw4w9WgXcQ"))
    }

    @Test
    fun `other urls hash to a stable file-safe key`() {
        val key = OfflineVideoKey.of("https://www.nicovideo.jp/watch/sm9")
        assertEquals(key, OfflineVideoKey.of(" https://www.nicovideo.jp/watch/sm9#x "))
        assertNotEquals(key, OfflineVideoKey.of("https://www.nicovideo.jp/watch/sm10"))
        assertTrue(OfflineVideoKey.isValid(key))
        assertFalse(OfflineVideoKey.isValid("../etc/passwd"))
    }

    @Test
    fun `disk guard blocks at the limit and when the estimate would cross it`() {
        val guard = OfflineDiskGuard(90) { OfflineDiskSpace(totalBytes = 1_000, usableBytes = 150) }
        assertNull(guard.blockReason(0))
        assertEquals("Paused: not enough disk space below the 90% limit", guard.blockReason(100))
        val full = OfflineDiskGuard(90) { OfflineDiskSpace(totalBytes = 1_000, usableBytes = 100) }
        assertEquals("Paused: server disk is 90% full", full.blockReason(0))
    }

    @Test
    fun `media token is bound to the video key and expires`() {
        var now = 1_000L
        val tokens = OfflineMediaTokenService("secret") { now }
        val token = tokens.createToken("dQw4w9WgXcQ")
        assertTrue(tokens.verify("dQw4w9WgXcQ", token))
        assertFalse(tokens.verify("aaaaaaaaaaa", token))
        assertFalse(tokens.verify("dQw4w9WgXcQ", "1.bogus"))
        now += 13L * 60L * 60L * 1000L
        assertFalse(tokens.verify("dQw4w9WgXcQ", token))
    }

    @Test
    fun `file store renames the part file when complete`() {
        val store = OfflineFileStore(dir, OfflineDiskGuard(90) { OfflineDiskSpace(1_000, 1_000) })
        val outcome = store.write("dQw4w9WgXcQ.mp4", ByteArrayInputStream(ByteArray(10)))
        assertEquals(OfflineDownloadOutcome.Ready("dQw4w9WgXcQ.mp4", 10), outcome)
        assertTrue(File(dir, "dQw4w9WgXcQ.mp4").isFile)
        assertFalse(File(dir, "dQw4w9WgXcQ.mp4.part").exists())
    }

    @Test
    fun `file store aborts and deletes the part file when the disk limit is crossed`() {
        val store = OfflineFileStore(dir, OfflineDiskGuard(90) { OfflineDiskSpace(1_000, 50) })
        val outcome = store.write("dQw4w9WgXcQ.mp4", ByteArrayInputStream(ByteArray(70 * 1024 * 1024)))
        assertEquals(OfflineDownloadOutcome.Paused("Paused: server disk is 90% full"), outcome)
        assertTrue(dir.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun `job request carries the chosen container codec and height`() {
        val format = OfflineVideoFormat(container = "webm", videoCodec = "vp09", height = 2160)
        val options = OfflineDownloaderClient.jobRequest("https://youtu.be/dQw4w9WgXcQ", format).getJSONObject("options")
        assertEquals("video", options.getString("mode"))
        assertEquals("webm", options.getString("container"))
        assertEquals("vp09", options.getString("videoCodec"))
        assertEquals(2160, options.getInt("height"))
    }

    @Test
    fun `job poll parses live progress and the resolved height`() {
        val json = org.json.JSONObject(
            """{"status":"running","stage":"downloading","progressPercent":72.4,"downloadedBytes":600,"totalBytes":800,""" +
                """"etaSeconds":24,"speedBytesPerSecond":25,"error":null,"resolved":{"container":"webm","height":2160,"fps":59.94,"videoCodec":"vp09"}}""",
        )
        val job = OfflineDownloaderClient.parseJob(json)
        assertEquals("webm", job.container)
        assertEquals(60, job.fps)
        assertEquals("vp09", job.videoCodec)
        assertNull(job.error)
        val progress = job.progress("key")
        assertEquals(OfflineProgressSnapshot("key", "downloading", 72, 600, 800, 24, 25, 2160), progress)
        val empty = OfflineDownloaderClient.parseJob(org.json.JSONObject("""{"status":"queued","etaSeconds":null}"""))
        assertNull(empty.progressPercent)
        assertNull(empty.etaSeconds)
        assertNull(empty.height)
    }

    @Test
    fun `progress holder only answers for the video it tracks and clears by key`() {
        val holder = OfflineDownloadProgress()
        holder.update(OfflineProgressSnapshot("a", progressPercent = 10))
        assertEquals(10, holder.forVideo("a")?.progressPercent)
        assertNull(holder.forVideo("b"))
        holder.clear("b")
        assertEquals(10, holder.forVideo("a")?.progressPercent)
        holder.clear("a")
        assertNull(holder.forVideo("a"))
    }
}
