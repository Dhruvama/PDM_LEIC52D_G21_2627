package isel.pdm.droidmentor.adapters.gemini

import isel.pdm.droidmentor.domain.chat.Author
import isel.pdm.droidmentor.domain.chat.ChatMessage
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/*
 * DTOs of Gemini's streamGenerateContent endpoint. It mirrors the JSON of
 * the request and of the response; only the fields used by the app are declared;
 * Answers with a sequence of responses (chunks), each with only the text that is new.
 *
 * Request:
 * { "system_instruction": { "parts": [{ "text": "..." }] },
 *   "contents": [ { "role": "user", "parts": [{ "text": "..." }] },
 *                 { "role": "model", "parts": [{ "text": "..." }] } ] }
 *
 * Response:
 * { "candidates": [ { "content": { "role": "model", "parts": [{ "text": "..." }] },
 *                     "finishReason": "STOP" } ] }
 */

/**
 * The body of a streamGenerateContent request
 *
 * @property contents The chat: alternating user and model turns, ending with the user's.
 * @property systemInstruction How the model must behave (the mentor's persona); not a turn.
 */
@Serializable
internal data class GeminiRequest(
    val contents: List<GeminiContent>,
    @SerialName("system_instruction") val systemInstruction: GeminiContent? = null,
)

/**
 * One turn of the chat, or the system instruction.
 *
 * @property role [ROLE_USER] or [ROLE_MODEL]. Absent in the system instruction.
 * @property parts The pieces of the turn. The app only sends and reads text parts.
 */
@Serializable
internal data class GeminiContent(
    val role: String? = null,
    val parts: List<GeminiPart> = emptyList(),
)

/** A text piece of a turn. `null` in the parts of other kinds (e.g. images), which are skipped. */
@Serializable
internal data class GeminiPart(val text: String? = null)

/** One chunk of a streamed response */
@Serializable
internal data class GeminiResponse(
    val candidates: List<GeminiCandidate> = emptyList(),
    val promptFeedback: GeminiPromptFeedback? = null,
)

/**
 * One reply of the model. Only one is asked for (the default).
 *
 * @property finishReason Why the model stopped Only in the last chunk(e.g. "STOP", "MAX_TOKENS", "SAFETY").
 */
@Serializable
internal data class GeminiCandidate(
    val content: GeminiContent? = null,
    val finishReason: String? = null,
)

/** Present when the request itself was blocked; then there are no candidates. */
@Serializable
internal data class GeminiPromptFeedback(val blockReason: String? = null)

/** Gemini's role for the user's turns. */
internal const val ROLE_USER = "user"

/** Gemini's role for the model's turns (the mentor's). */
internal const val ROLE_MODEL = "model"

/**
 * Converts this message into a turn of the chat. Only the text is sent: images are
 * added to the request in a later phase (inline_data).
 */
internal fun ChatMessage.toGeminiContent(): GeminiContent =
    GeminiContent(
        role = when (author) {
            Author.USER -> ROLE_USER
            Author.MENTOR -> ROLE_MODEL
        },
        parts = listOf(GeminiPart(text)),
    )

/** Builds the request for this [history] (oldest first) with the given [systemInstruction]. */
internal fun geminiRequestOf(history: List<ChatMessage>, systemInstruction: String): GeminiRequest =
    GeminiRequest(
        contents = history.map { it.toGeminiContent() },
        systemInstruction = GeminiContent(parts = listOf(GeminiPart(systemInstruction))),
    )

/** Why there is no reply: the block and finish reasons Gemini gave, for the logs. */
internal fun GeminiResponse.noReplyReason(): String =
    "Gemini gave no reply (blockReason=${promptFeedback?.blockReason}, " +
            "finishReason=${candidates.firstOrNull()?.finishReason})"

/**
 * The text of this chunk of a streamed reply: the text parts of the first candidate, joined.
 * Blank text is kept (e.g. the line breaks between two paragraphs), and a
 * chunk without text (e.g. only with the finish reason) gives an empty string.
 */
internal fun GeminiResponse.chunkText(): String =
    candidates.firstOrNull()
        ?.content
        ?.parts
        ?.mapNotNull { it.text }
        ?.joinToString(separator = "")
        .orEmpty()
