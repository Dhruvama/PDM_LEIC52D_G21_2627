package isel.pdm.droidmentor.adapters.gemini

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import io.ktor.util.encodeBase64
import io.ktor.utils.io.ByteReadChannel
import isel.pdm.droidmentor.domain.chat.Author
import isel.pdm.droidmentor.domain.chat.ChatMessage
import isel.pdm.droidmentor.domain.chat.DailyQuotaExhaustedException
import isel.pdm.droidmentor.domain.chat.InvalidApiKeyException
import isel.pdm.droidmentor.domain.chat.RateLimitedException
import isel.pdm.droidmentor.domain.chat.UnexpectedServiceException
import isel.pdm.droidmentor.domain.chat.images.ImageSource
import isel.pdm.droidmentor.domain.chat.images.ImageUnavailableException
import isel.pdm.droidmentor.domain.settings.MentorSettings
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.net.URI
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

    /** The bytes of a PNG image: only its signature, which is what tells its format. */
    private val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)

    private val screenshot = URI("chat-image://screenshot")

    /** Serves [png] for [screenshot]; every other image is unavailable. */
    private val images = ImageSource { uri ->
        if (uri == screenshot) png else throw ImageUnavailableException("Not served: $uri")
    }

    /** A service whose requests are answered by [engine]. */
    private fun serviceWith(engine: MockEngine) = GeminiLlmProviderService(
        api = GeminiApi(createGeminiHttpClient(engine, retryDelay = {})),
        settings = { MentorSettings(apiKey = "AIza-test-key") },
        systemInstruction = { "Be a mentor" },
        images = images,
    )

    /** An engine that answers every request with one chunk, and keeps the last request's body. */
    private class RecordingEngine {
        var body = ""
        val engine = MockEngine { request ->
            body = (request.body as TextContent).text
            respond(
                content = "data: {\"candidates\": [{\"content\": {\"parts\": [{\"text\": \"Ok\"}]}}]}\n\n",
                headers = headersOf(HttpHeaders.ContentType, "text/event-stream"),
            )
        }
    }

    @Test
    fun `streamReply sends the images of the history within the request`() = runTest {
        val recording = RecordingEngine()
        val withImage = listOf(ChatMessage(1L, Author.USER, "What is wrong here?", screenshot))

        serviceWith(recording.engine).streamReply(withImage).toList()

        assertTrue("\"inline_data\"" in recording.body)
        assertTrue("\"mime_type\":\"image/png\"" in recording.body)
        assertTrue(png.encodeBase64() in recording.body)
    }

    @Test
    fun `streamReply still replies when an image is unavailable, and tells the model`() = runTest {
        val recording = RecordingEngine()
        val withLostImage = listOf(ChatMessage(1L, Author.USER, "And here?", URI("chat-image://lost")))

        val pieces = serviceWith(recording.engine).streamReply(withLostImage).toList()

        assertEquals(listOf("Ok"), pieces)
        assertTrue("\"inline_data\"" !in recording.body)
        assertTrue(geminiJson.encodeToString(IMAGE_NOT_SENT_NOTE) in recording.body)
    }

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
    fun `streamReply tells which limit a 429 is about, from its body`() = runTest {
        val body = """{"error": {"code": 429, "status": "RESOURCE_EXHAUSTED", "details": [
            {"@type": "type.googleapis.com/google.rpc.QuotaFailure",
             "violations": [{"quotaId": "GenerateRequestsPerDayPerProjectPerModel-FreeTier", "quotaValue": "250"}]}]}}"""
        val engine = MockEngine {
            respond(
                content = body,
                status = HttpStatusCode.TooManyRequests,
                headers = headersOf(HttpHeaders.ContentType, "application/json"),
            )
        }

        assertFailsWith<DailyQuotaExhaustedException> { serviceWith(engine).streamReply(history).toList() }
    }

    @Test
    fun `streamReply with an empty key fails without sending anything`() = runTest {
        var requests = 0
        val engine = MockEngine { requests++; respond("") }
        val service = GeminiLlmProviderService(
            api = GeminiApi(createGeminiHttpClient(engine, retryDelay = {})),
            settings = { MentorSettings(apiKey = "") },
            systemInstruction = { "Be a mentor" },
            images = images,
        )

        assertFailsWith<InvalidApiKeyException> { service.streamReply(history).toList() }
        assertEquals(0, requests)
    }
}
