package dev.typetype.server.routes

import dev.typetype.server.models.ErrorResponse
import dev.typetype.server.services.AuthService
import dev.typetype.server.services.offline.OfflinePlaylistService
import io.ktor.http.HttpStatusCode
import io.ktor.server.plugins.partialcontent.PartialContent
import io.ktor.server.response.respond
import io.ktor.server.response.respondFile
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.put
import io.ktor.server.routing.route

fun Route.offlinePlaylistRoutes(offlineService: OfflinePlaylistService, authService: AuthService) {
    get("/playlists/{id}/offline") {
        call.withJwtAuth(authService) { userId ->
            if (!offlineService.available) return@withJwtAuth call.respond(OfflinePlaylistService.UNAVAILABLE)
            val id = call.parameters["id"] ?: return@withJwtAuth call.respond(HttpStatusCode.BadRequest, ErrorResponse("Missing id"))
            val status = offlineService.status(userId, id) ?: return@withJwtAuth call.respond(HttpStatusCode.NotFound, ErrorResponse("Not found"))
            call.respond(status)
        }
    }
    put("/playlists/{id}/offline") {
        call.withJwtAuth(authService) { userId ->
            if (!offlineService.available) return@withJwtAuth call.respond(HttpStatusCode.NotFound, ErrorResponse("Offline playlists are not enabled"))
            val id = call.parameters["id"] ?: return@withJwtAuth call.respond(HttpStatusCode.BadRequest, ErrorResponse("Missing id"))
            val status = offlineService.enable(userId, id) ?: return@withJwtAuth call.respond(HttpStatusCode.NotFound, ErrorResponse("Not found"))
            call.respond(status)
        }
    }
    delete("/playlists/{id}/offline") {
        call.withJwtAuth(authService) { userId ->
            if (!offlineService.available) return@withJwtAuth call.respond(HttpStatusCode.NotFound, ErrorResponse("Offline playlists are not enabled"))
            val id = call.parameters["id"] ?: return@withJwtAuth call.respond(HttpStatusCode.BadRequest, ErrorResponse("Missing id"))
            val deleteFiles = call.request.queryParameters["deleteFiles"]?.toBooleanStrictOrNull() ?: false
            val status = offlineService.disable(userId, id, deleteFiles) ?: return@withJwtAuth call.respond(HttpStatusCode.NotFound, ErrorResponse("Not found"))
            call.respond(status)
        }
    }
}

fun Route.offlineMediaRoutes(offlineService: OfflinePlaylistService) {
    route("/offline-media/{videoKey}") {
        install(PartialContent)
        get {
            val videoKey = call.parameters["videoKey"].orEmpty()
            val token = call.request.queryParameters["token"].orEmpty()
            val file = offlineService.readyFile(videoKey, token)
                ?: return@get call.respond(HttpStatusCode.NotFound, ErrorResponse("Not found"))
            call.respondFile(file)
        }
    }
}
