package dev.typetype.server.services.offline

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withTimeoutOrNull

class OfflineWakeSignal {
    private val channel = Channel<Unit>(Channel.CONFLATED)

    fun wake() {
        channel.trySend(Unit)
    }

    suspend fun await(timeoutMs: Long) {
        withTimeoutOrNull(timeoutMs) { channel.receive() }
    }
}
