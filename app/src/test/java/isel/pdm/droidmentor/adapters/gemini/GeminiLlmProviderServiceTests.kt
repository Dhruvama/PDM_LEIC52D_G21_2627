package isel.pdm.droidmentor.adapters.gemini

import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.util.encodeBase64
import isel.pdm.droidmentor.domain.chat.Author
import isel.pdm.droidmentor.domain.chat.ChatMessage
import isel.pdm.droidmentor.domain.chat.DailyQuotaExhaustedException
import isel.pdm.droidmentor.domain.chat.InvalidApiKeyException
import isel.pdm.droidmentor.domain.chat.ServiceUnavailableException
import isel.pdm.droidmentor.domain.chat.UnexpectedServiceException
import isel.pdm.droidmentor.domain.chat.images.ImageSource
import isel.pdm.droidmentor.domain.chat.images.ImageUnavailableException
import isel.pdm.droidmentor.domain.settings.GeminiModel
import isel.pdm.droidmentor.domain.settings.MentorLevel
import isel.pdm.droidmentor.domain.settings.MentorSettings
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Test
import java.net.URI
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Tests for [GeminiLlmProviderService] with a MockEngine: the request it builds from the chat and
 * the settings, and how it reads the streamed reply. The translation of the failures and the
 * resilience measures are performed by [GeminiApi], covered by [GeminiApiTests].
 */
class GeminiLlmProviderServiceTests {

    private companion object {
        /** The bytes of a PNG image: only its signature, which is what tells its format. */
        val PNG = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)

        val SCREENSHOT = URI("chat-image://screenshot")
        val LOST = URI("chat-image://lost")

        val HISTORY = listOf(
            ChatMessage(1L, Author.USER, "Hello"),
            ChatMessage(2L, Author.MENTOR, "Hi! How can I help?"),
            ChatMessage(3L, Author.USER, "What is a ViewModel?"),
        )
    }

    /** Serves [PNG] for [SCREENSHOT]; every other image is unavailable. */
    private val images = ImageSource { uri ->
        if (uri == SCREENSHOT) PNG else throw ImageUnavailableException("Not served: $uri")
    }

    /** The settings the service reads on each request. Changed by the tests that need it. */
    private var settings = MentorSettings(apiKey = TEST_API_KEY)

    /** A system instruction that tells which settings it was built from. */
    private fun systemInstructionOf(settings: MentorSettings) = "Mentor at level ${settings.level}"

    /** A service whose requests are replied to by [gemini]. */
    private fun newSut(gemini: ScriptedGemini) = GeminiLlmProviderService(
        api = gemini.api,
        settings = { settings },
        systemInstruction = ::systemInstructionOf,
        images = images,
    )

    /** The body of the given request, as JSON. */
    private suspend fun ScriptedGemini.bodyOf(index: Int = 0): JsonObject =
        geminiJson.parseToJsonElement(requests[index].bodyText()).jsonObject

    /** The text of each part of the given turn (`null` for parts without text). */
    private fun JsonObject.texts(): List<String?> =
        getValue("parts").jsonArray.map { it.jsonObject["text"]?.jsonPrimitive?.content }

    /** The text of the system instruction of the given request. */
    private suspend fun ScriptedGemini.systemInstructionSent(index: Int = 0): List<String?> =
        bodyOf(index).getValue("system_instruction").jsonObject.texts()

    // The request

    @Test
    fun `streamReply sends a POST to the streaming endpoint of the chosen model`() = runTest {
        // Arrange
        settings = settings.copy(model = GeminiModel.PRO)
        val gemini = ScriptedGemini(sse(chunk("Ok")))

        // Act
        newSut(gemini).streamReply(HISTORY).toList()

        // Assert
        val request = gemini.requests.single()
        assertEquals(HttpMethod.Post, request.method)
        assertEquals("$GEMINI_BASE_URL/models/${GeminiModel.PRO.id}:streamGenerateContent?alt=sse", request.url.toString())
        assertEquals(TEST_API_KEY, request.headers[GEMINI_API_KEY_HEADER])
    }

    @Test
    fun `streamReply sends the whole history, with Gemini's roles, in order`() = runTest {
        // Arrange
        val gemini = ScriptedGemini(sse(chunk("Ok")))

        // Act
        newSut(gemini).streamReply(HISTORY).toList()

        // Assert
        val contents = gemini.bodyOf().getValue("contents").jsonArray.map { it.jsonObject }
        assertEquals(listOf("user", "model", "user"), contents.map { it.getValue("role").jsonPrimitive.content })
        assertEquals(HISTORY.map { listOf(it.text) }, contents.map { it.texts() })
    }

    @Test
    fun `streamReply sends the system instruction built from the current settings`() = runTest {
        // Arrange
        settings = settings.copy(level = MentorLevel.SENIOR)
        val gemini = ScriptedGemini(sse(chunk("Ok")))

        // Act
        newSut(gemini).streamReply(HISTORY).toList()

        // Assert - The system instruction is not a turn
        val instruction = gemini.bodyOf().getValue("system_instruction").jsonObject
        assertFalse("role" in instruction)
        assertEquals(listOf(systemInstructionOf(settings)), instruction.texts())
    }

    @Test
    fun `streamReply reads the settings when the reply is collected, not when it is asked for`() = runTest {
        // Arrange
        val gemini = ScriptedGemini(sse(chunk("Ok")))
        val reply = newSut(gemini).streamReply(HISTORY)
        settings = MentorSettings(apiKey = "AIza-new-key", model = GeminiModel.PRO, level = MentorLevel.BEGINNER)

        // Act
        reply.toList()

        // Assert
        val request = gemini.requests.single()
        assertEquals("AIza-new-key", request.headers[GEMINI_API_KEY_HEADER])
        assertTrue(GeminiModel.PRO.id in request.url.encodedPath)
        assertEquals(listOf(systemInstructionOf(settings)), gemini.systemInstructionSent())
    }

    @Test
    fun `streamReply reads the settings again on every request`() = runTest {
        // Arrange
        val gemini = ScriptedGemini(sse(chunk("One")), sse(chunk("Two")))
        val sut = newSut(gemini)
        val firstSettings = MentorSettings(apiKey = "AIza-first-key", model = GeminiModel.PRO, level = MentorLevel.BEGINNER)
        val secondSettings = MentorSettings(apiKey = "AIza-second-key", model = GeminiModel.FLASH, level = MentorLevel.SENIOR)

        // Act
        settings = firstSettings
        sut.streamReply(HISTORY).toList()
        settings = secondSettings
        sut.streamReply(HISTORY).toList()

        // Assert
        val (first, second) = gemini.requests
        assertEquals("AIza-first-key", first.headers[GEMINI_API_KEY_HEADER])
        assertTrue(GeminiModel.PRO.id in first.url.encodedPath)
        assertEquals(listOf(systemInstructionOf(firstSettings)), gemini.systemInstructionSent(0))
        assertEquals("AIza-second-key", second.headers[GEMINI_API_KEY_HEADER])
        assertTrue(GeminiModel.FLASH.id in second.url.encodedPath)
        assertEquals(listOf(systemInstructionOf(secondSettings)), gemini.systemInstructionSent(1))
    }

    @Test
    fun `streamReply with an empty history fails without sending anything`() = runTest {
        // Arrange
        val gemini = ScriptedGemini()

        // Act & Assert
        assertFailsWith<IllegalArgumentException> { newSut(gemini).streamReply(emptyList()) }
        assertTrue(gemini.requests.isEmpty())
    }

    @Test
    fun `streamReply with an empty key fails without sending anything`() = runTest {
        // Arrange
        settings = MentorSettings(apiKey = "")
        val gemini = ScriptedGemini()

        // Act & Assert
        assertFailsWith<InvalidApiKeyException> { newSut(gemini).streamReply(HISTORY).toList() }
        assertTrue(gemini.requests.isEmpty())
    }

    // Images (inline_data)

    @Test
    fun `streamReply sends the images of the history within the request, before the text`() = runTest {
        // Arrange
        val gemini = ScriptedGemini(sse(chunk("Ok")))
        val withImage = listOf(ChatMessage(1L, Author.USER, "What is wrong here?", SCREENSHOT))

        // Act
        newSut(gemini).streamReply(withImage).toList()

        // Assert
        val parts = gemini.bodyOf().getValue("contents").jsonArray.single()
            .jsonObject.getValue("parts").jsonArray.map { it.jsonObject }
        val inlineData = parts.first().getValue("inline_data").jsonObject
        assertEquals("image/png", inlineData.getValue("mime_type").jsonPrimitive.content)
        assertEquals(PNG.encodeBase64(), inlineData.getValue("data").jsonPrimitive.content)
        assertEquals("What is wrong here?", parts.last().getValue("text").jsonPrimitive.content)
    }

    @Test
    fun `streamReply still replies when an image is unavailable, and tells the model`() = runTest {
        // Arrange
        val gemini = ScriptedGemini(sse(chunk("Ok")))
        val withLostImage = listOf(ChatMessage(1L, Author.USER, "And here?", LOST))

        // Act
        val pieces = newSut(gemini).streamReply(withLostImage).toList()

        // Assert
        assertEquals(listOf("Ok"), pieces)
        val body = gemini.requests.single().bodyText()
        assertFalse("\"inline_data\"" in body)
        assertTrue(geminiJson.encodeToString(IMAGE_NOT_SENT_NOTE) in body)
    }

    // The reply

    @Test
    fun `streamReply gives the text of each chunk, in order, skipping chunks without text`() = runTest {
        // Arrange - Blank text (e.g. between paragraphs) is text too
        val gemini = ScriptedGemini(sse(chunk("A View"), chunk("\n\n"), chunk("Model holds state."), FINISH_CHUNK))

        // Act
        val pieces = newSut(gemini).streamReply(HISTORY).toList()

        // Assert
        assertEquals(listOf("A View", "\n\n", "Model holds state."), pieces)
    }

    @Test
    fun `streamReply fails when the request is blocked before any text`() = runTest {
        // Arrange
        val gemini = ScriptedGemini(sse("""{"promptFeedback": {"blockReason": "SAFETY"}}"""))

        // Act & Assert
        assertFailsWith<UnexpectedServiceException> { newSut(gemini).streamReply(HISTORY).toList() }
    }

    @Test
    fun `streamReply fails when the reply has only blank text`() = runTest {
        // Arrange
        val gemini = ScriptedGemini(sse(chunk("  "), FINISH_CHUNK))

        // Act & Assert
        assertFailsWith<UnexpectedServiceException> { newSut(gemini).streamReply(HISTORY).toList() }
    }

    @Test
    fun `malformed chunk is reported as unexpected`() = runTest {
        // Arrange
        val gemini = ScriptedGemini(sse(chunk("Fine"), """{"candidates": "not a list"}"""))

        // Act & Assert
        assertFailsWith<UnexpectedServiceException> { newSut(gemini).streamReply(HISTORY).toList() }
    }

    // Failures (their translation is covered by GeminiApiTests)

    @Test
    fun `failures of the request are reported as service exceptions`() = runTest {
        // Arrange
        val gemini = ScriptedGemini(*Array(GEMINI_MAX_RETRIES + 1) { status(HttpStatusCode.ServiceUnavailable) })

        // Act & Assert
        assertFailsWith<ServiceUnavailableException> { newSut(gemini).streamReply(HISTORY).toList() }
    }

    @Test
    fun `a 429 tells which limit it is about, from its body`() = runTest {
        // Arrange
        val body = rateLimitBody(quotaFailure("GenerateRequestsPerDayPerProjectPerModel-FreeTier", "250"))
        val gemini = ScriptedGemini(status(HttpStatusCode.TooManyRequests, body))

        // Act & Assert
        assertFailsWith<DailyQuotaExhaustedException> { newSut(gemini).streamReply(HISTORY).toList() }
    }
}
