package isel.pdm.droidmentor.adapters.gemini

import io.ktor.utils.io.ByteReadChannel
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Test
import kotlin.test.assertEquals

/**
 * Reading of Gemini's streamed replies (SSE), with no HTTP involved. The streamed requests
 * themselves are covered by [GeminiApiTests] and [GeminiLlmProviderServiceTests].
 */
class GeminiStreamTests {

    /** The data of every event of [sse]. */
    private suspend fun dataOf(sse: String): List<String> = ByteReadChannel(sse).sseData().toList()

    @Test
    fun `each event gives its data, without the prefix`() = runTest {
        // Act
        val data = dataOf("data: {\"a\":1}\n\ndata: {\"b\":2}\n\n")

        // Assert
        assertEquals(listOf("{\"a\":1}", "{\"b\":2}"), data)
    }

    @Test
    fun `comments, other fields and empty lines are skipped`() = runTest {
        // Arrange
        val sse = ": keep-alive\n\nevent: message\ndata: first\n\n\n"

        // Act
        val data = dataOf(sse)

        // Assert
        assertEquals(listOf("first"), data)
    }

    @Test
    fun `an event not ended by an empty line is still given`() = runTest {
        // Act
        val data = dataOf("data: last")

        // Assert
        assertEquals(listOf("last"), data)
    }

    @Test
    fun `CRLF line endings are accepted`() = runTest {
        // Act
        val data = dataOf("data: x\r\n\r\ndata: y\r\n\r\n")

        // Assert
        assertEquals(listOf("x", "y"), data)
    }
}
