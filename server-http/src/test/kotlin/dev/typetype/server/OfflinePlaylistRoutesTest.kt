package dev.typetype.server

import dev.typetype.server.models.PlaylistItem
import dev.typetype.server.models.PlaylistVideoItem
import dev.typetype.server.routes.offlineMediaRoutes
import dev.typetype.server.routes.offlinePlaylistRoutes
import dev.typetype.server.services.AuthService
import dev.typetype.server.services.PlaylistService
import dev.typetype.server.services.offline.OfflineCacheConfig
import dev.typetype.server.services.offline.OfflineDownloadCandidate
import dev.typetype.server.services.offline.OfflineDownloadOutcome
import dev.typetype.server.services.offline.OfflineDownloadQueue
import dev.typetype.server.services.offline.OfflineMediaTokenService
import dev.typetype.server.services.offline.OfflinePlaylistService
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.put
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.install
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.routing.routing
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class OfflinePlaylistRoutesTest {
    @TempDir
    lateinit var dir: File

    private val auth = AuthService.fixed(TEST_USER_ID)
    private val playlists = PlaylistService()
    private val videoUrl = "https://www.youtube.com/watch?v=aaaaaaaaaaa"

    companion object {
        @BeforeAll
        @JvmStatic
        fun initDb() { TestDatabase.setup() }
    }

    @BeforeEach
    fun clean() { TestDatabase.truncateAll() }

    private fun withApp(service: OfflinePlaylistService, block: suspend ApplicationTestBuilder.() -> Unit) = testApplication {
        application {
            install(ContentNegotiation) { json() }
            routing {
                offlinePlaylistRoutes(service, auth)
                offlineMediaRoutes(service)
            }
        }
        block()
    }

    private fun enabledService() = OfflinePlaylistService(OfflineCacheConfig(dir), OfflineMediaTokenService("secret"))

    private fun playlistId(): String = runBlocking {
        val id = playlists.create(TEST_USER_ID, PlaylistItem(name = "P")).id
        playlists.addVideo(TEST_USER_ID, id, PlaylistVideoItem(url = videoUrl, title = "T", thumbnail = "", duration = 60))
        id
    }

    @Test
    fun `feature is inert without a cache directory`() {
        val service = OfflinePlaylistService(null, OfflineMediaTokenService("secret"))
        val id = playlistId()
        withApp(service) {
            val get = client.get("/playlists/$id/offline") { header(HttpHeaders.Authorization, "Bearer test-jwt") }
            assertEquals("""{"available":false,"enabled":false,"videos":[],"readyBytes":0}""", get.bodyAsText())
            assertEquals(HttpStatusCode.NotFound, client.put("/playlists/$id/offline") { header(HttpHeaders.Authorization, "Bearer test-jwt") }.status)
            assertEquals(HttpStatusCode.NotFound, client.get("/offline-media/aaaaaaaaaaa?token=x").status)
        }
    }

    @Test
    fun `enable and disable require the owner token and return the status body`() {
        val id = playlistId()
        withApp(enabledService()) {
            assertEquals(HttpStatusCode.Unauthorized, client.put("/playlists/$id/offline").status)
            val put = client.put("/playlists/$id/offline") { header(HttpHeaders.Authorization, "Bearer test-jwt") }
            assertEquals(
                """{"available":true,"enabled":true,"videos":[{"url":"$videoUrl","status":"queued","sizeBytes":null,"error":null,"progressPercent":null,"etaSeconds":null,"height":null,"fps":null}],"readyBytes":0}""",
                put.bodyAsText(),
            )
            val delete = client.delete("/playlists/$id/offline?deleteFiles=true") { header(HttpHeaders.Authorization, "Bearer test-jwt") }
            assertTrue(delete.bodyAsText().contains(""""enabled":false"""))
            assertEquals(HttpStatusCode.NotFound, client.get("/playlists/missing/offline") { header(HttpHeaders.Authorization, "Bearer test-jwt") }.status)
        }
    }

    @Test
    fun `offline media is served with ranges when the signed url is used`() {
        val service = enabledService()
        val id = playlistId()
        val mediaUrl = runBlocking {
            service.enable(TEST_USER_ID, id)
            val queue = OfflineDownloadQueue()
            queue.markDownloading(OfflineDownloadCandidate("aaaaaaaaaaa", videoUrl, TEST_USER_ID, 60))
            File(dir, "aaaaaaaaaaa.mp4").writeBytes(ByteArray(100) { it.toByte() })
            queue.markReady("aaaaaaaaaaa", OfflineDownloadOutcome.Ready("aaaaaaaaaaa.mp4", 100))
            checkNotNull(service.mediaFor(videoUrl)?.url).removePrefix("/api")
        }
        withApp(service) {
            val partial = client.get(mediaUrl) { header(HttpHeaders.Range, "bytes=10-19") }
            assertEquals(HttpStatusCode.PartialContent, partial.status)
            assertEquals("bytes 10-19/100", partial.headers[HttpHeaders.ContentRange])
            assertEquals("video/mp4", partial.headers[HttpHeaders.ContentType])
            assertEquals(HttpStatusCode.OK, client.get(mediaUrl).status)
            assertEquals(HttpStatusCode.NotFound, client.get("/offline-media/aaaaaaaaaaa").status)
            assertEquals(HttpStatusCode.NotFound, client.get("/offline-media/aaaaaaaaaaa?token=1.forged").status)
        }
    }
}
