package isel.pdm.droidmentor.adapters.gemini

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.utils.io.ByteReadChannel
import isel.pdm.droidmentor.domain.chat.Author
import isel.pdm.droidmentor.domain.chat.ChatMessage
import isel.pdm.droidmentor.domain.chat.InvalidApiKeyException
import isel.pdm.droidmentor.domain.chat.RateLimitedException
import isel.pdm.droidmentor.domain.chat.UnexpectedServiceException
import isel.pdm.droidmentor.domain.settings.MentorSettings
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** Reading of Gemini's streamed replies (SSE), with a mock HTTP engine. */
class GeminiStreamTests {

    /** The data of every event of [sse]. */
    private suspend fun dataOf(sse: String): List<String> = ByteReadChannel(sse).sseData().toList()

    @Test
    fun `each event gives its data, without the prefix`() = runTest {
        assertEquals(listOf("{\"a\":1}", "{\"b\":2}"), dataOf("data: {\"a\":1}\n\ndata: {\"b\":2}\n\n"))
    }

    @Test
    fun `comments, other fields and empty lines are skipped`() = runTest {
        val sse = ": keep-alive\n\nevent: message\ndata: first\n\n\n"

        assertEquals(listOf("first"), dataOf(sse))
    }

    @Test
    fun `an event not ended by an empty line is still given`() = runTest {
        assertEquals(listOf("last"), dataOf("data: last"))
    }

    @Test
    fun `CRLF line endings are accepted`() = runTest {
        assertEquals(listOf("x", "y"), dataOf("data: x\r\n\r\ndata: y\r\n\r\n"))
    }

    /** A chunk of a streamed reply with the given [text]. */
    private fun chunk(text: String) =
        """{"candidates": [{"content": {"role": "model", "parts": [{"text": ${geminiJson.encodeToString(text)}}]}}]}"""

    private val history = listOf(ChatMessage(1L, Author.USER, "Hello"))

    /** A service whose requests are answered by [engine]. */
    private fun serviceWith(engine: MockEngine) = GeminiLlmProviderService(
        api = GeminiApi(createGeminiHttpClient(engine, retryDelay = {})),
        settings = { MentorSettings(apiKey = "AIza-test-key") },
        systemInstruction = { "Be a mentor" },
    )

    @Test
    fun `streamReply asks the SSE endpoint and gives the text of each chunk`() = runTest {
        var url = ""
        val engine = MockEngine { request ->
            url = request.url.toString()
            respond(
                content = "data: ${chunk("A View")}\n\ndata: ${chunk("Model holds state.")}\n\n" +
                    "data: {\"candidates\": [{\"finishReason\": \"STOP\"}]}\n\n",
                headers = headersOf(HttpHeaders.ContentType, "text/event-stream"),
            )
        }

        val pieces = serviceWith(engine).streamReply(history).toList()

        assertEquals(listOf("A View", "Model holds state."), pieces)
        assertTrue(":streamGenerateContent?alt=sse" in url)
        assertTrue("AIza" !in url) // The key goes in the header
    }

    @Test
    fun `streamReply fails when Gemini gives no text`() = runTest {
        val engine = MockEngine {
            respond(
                content = "data: {\"promptFeedback\": {\"blockReason\": \"SAFETY\"}}\n\n",
                headers = headersOf(HttpHeaders.ContentType, "text/event-stream"),
            )
        }

        assertFailsWith<UnexpectedServiceException> { serviceWith(engine).streamReply(history).toList() }
    }

    @Test
    fun `streamReply translates an error status before any piece`() = runTest {
        val engine = MockEngine { respond(content = "", status = HttpStatusCode.TooManyRequests) }

        assertFailsWith<RateLimitedException> { serviceWith(engine).streamReply(history).toList() }
    }

    @Test
    fun `streamReply with an empty key fails without sending anything`() = runTest {
        var requests = 0
        val engine = MockEngine { requests++; respond("") }
        val service = GeminiLlmProviderService(
            api = GeminiApi(createGeminiHttpClient(engine, retryDelay = {})),
            settings = { MentorSettings(apiKey = "") },
            systemInstruction = { "Be a mentor" },
        )

        assertFailsWith<InvalidApiKeyException> { service.streamReply(history).toList() }
        assertEquals(0, requests)
    }
}
