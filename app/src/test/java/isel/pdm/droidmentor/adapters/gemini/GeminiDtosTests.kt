package isel.pdm.droidmentor.adapters.gemini

import isel.pdm.droidmentor.domain.chat.Author
import isel.pdm.droidmentor.domain.chat.ChatMessage
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Conversions between the domain and Gemini's JSON (no HTTP involved). */
class GeminiDtosTests {

    private val history = listOf(
        ChatMessage(1L, Author.USER, "Hello"),
        ChatMessage(2L, Author.MENTOR, "Hi! How can I help?"),
        ChatMessage(3L, Author.USER, "What is a ViewModel?"),
    )

    @Test
    fun `the request carries the whole history with Gemini's roles and the system instruction`() {
        val json = geminiJson.encodeToString(geminiRequestOf(history, "Be a mentor"))
        val root = geminiJson.parseToJsonElement(json).jsonObject

        val contents = root.getValue("contents").jsonArray
        assertEquals(listOf("user", "model", "user"), contents.map { it.jsonObject.getValue("role").jsonPrimitive.content })
        assertEquals(
            "What is a ViewModel?",
            contents.last().jsonObject.getValue("parts").jsonArray[0].jsonObject.getValue("text").jsonPrimitive.content,
        )

        val instruction = root.getValue("system_instruction").jsonObject
        assertFalse("role" in instruction) // The system instruction is not a turn
        assertEquals(
            "Be a mentor",
            instruction.getValue("parts").jsonArray[0].jsonObject.getValue("text").jsonPrimitive.content,
        )
    }

    @Test
    fun `the text of a chunk is the text of the first candidate, ignoring unknown fields`() {
        val json = """
            { "candidates": [ { "content": { "role": "model",
                                             "parts": [ { "text": "A ViewModel " }, { "text": "holds state." } ] },
                                "finishReason": "STOP", "index": 0 } ],
              "usageMetadata": { "totalTokenCount": 42 } }
        """.trimIndent()

        val response = geminiJson.decodeFromString<GeminiResponse>(json)

        assertEquals("A ViewModel holds state.", response.chunkText())
    }

    @Test
    fun `the text of a chunk keeps blank text, and a chunk without text gives an empty string`() {
        val blank = """{ "candidates": [ { "content": { "parts": [ { "text": "\n\n" } ] } } ] }"""
        val last = """{ "candidates": [ { "finishReason": "STOP" } ] }"""

        assertEquals("\n\n", geminiJson.decodeFromString<GeminiResponse>(blank).chunkText())
        assertEquals("", geminiJson.decodeFromString<GeminiResponse>(last).chunkText())
    }

    @Test
    fun `a blocked request has no text and tells why`() {
        val json = """{ "promptFeedback": { "blockReason": "SAFETY" } }"""

        val response = geminiJson.decodeFromString<GeminiResponse>(json)

        assertEquals("", response.chunkText())
        assertEquals("SAFETY", response.promptFeedback?.blockReason)
        assertTrue("blockReason=SAFETY" in response.noReplyReason())
    }
}
