package dev.typetype.server.services

import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import org.schabi.newpipe.extractor.exceptions.ExtractionException

class ExtractionRetryBlockedWebPlayerTest {
    @Test
    fun `blocked WEB player response is not retried`() {
        var calls = 0
        assertThrows(ExtractionException::class.java) {
            runBlocking {
                withExtractionRetry {
                    calls++
                    throw ExtractionException(ExtractionException("Initial WEB player response is not valid"))
                }
            }
        }
        assertEquals(1, calls)
    }

    @Test
    fun `other extraction errors are still retried`() {
        var calls = 0
        val result = runBlocking {
            withExtractionRetry(initialDelayMs = 1) {
                calls++
                if (calls < 3) throw ExtractionException("temporary") else "ok"
            }
        }
        assertEquals("ok", result)
        assertEquals(3, calls)
    }
}
