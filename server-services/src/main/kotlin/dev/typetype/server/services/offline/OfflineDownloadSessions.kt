package dev.typetype.server.services.offline

import dev.typetype.server.services.AuthService

class OfflineDownloadSessions(private val authService: AuthService) {
    suspend fun open(userId: String): Session? =
        authService.issueSession(userId)?.let { Session("Bearer ${it.accessToken}", it.refreshToken) }

    suspend fun close(session: Session) {
        authService.logout(session.refreshToken)
    }

    class Session(val authorization: String, val refreshToken: String)
}
