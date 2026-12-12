package isel.pdm.droidmentor.adapters.gemini

import isel.pdm.droidmentor.domain.chat.Author
import isel.pdm.droidmentor.domain.chat.ChatMessage
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.net.URI

/*
 * DTOs of Gemini's streamGenerateContent endpoint. It mirrors the JSON of
 * the request and of the response; only the fields used by the app are declared;
 * Answers with a sequence of responses (chunks), each with only the text that is new.
 *
 * Request:
 * { "system_instruction": { "parts": [{ "text": "..." }] },
 *   "contents": [ { "role": "user", "parts": [{ "inline_data": { "mime_type": "image/jpeg", "data": "<base64>" } },
 *                                             { "text": "..." }] },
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

/**
 * A piece of a turn: either text or an image. The other kinds of parts (e.g. in the replies) have
 * neither, and are skipped.
 *
 * @property text The text, or `null` if the part is not text.
 * @property inlineData The image, or `null` if the part is not an image. Only sent, never read.
 */
@Serializable
internal data class GeminiPart(
    val text: String? = null,
    @SerialName("inline_data") val inlineData: GeminiInlineData? = null,
)

/**
 * An image sent within the request itself.
 *
 * @property mimeType The image's format (e.g. "image/jpeg"), one of those Gemini supports.
 * @property data The image's encoded content, in base64.
 */
@Serializable
internal data class GeminiInlineData(
    @SerialName("mime_type") val mimeType: String,
    val data: String,
)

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

/*
 * Error responses (e.g. 429):
 * { "error": { "code": 429, "status": "RESOURCE_EXHAUSTED", "message": "...",
 *     "details": [
 *       { "@type": "type.googleapis.com/google.rpc.QuotaFailure",
 *         "violations": [ { "quotaMetric": "...", "quotaId": "GenerateRequestsPerDayPerProjectPerModel-FreeTier",
 *                           "quotaValue": "250" } ] },
 *       { "@type": "type.googleapis.com/google.rpc.RetryInfo", "retryDelay": "36s" } ] } }
 */

/** The body of Gemini's error responses. */
@Serializable
internal data class GeminiErrorBody(val error: GeminiError)

/** The error of a response; only the fields used by the app are declared. */
@Serializable
internal data class GeminiError(
    val code: Int? = null,
    val status: String? = null,
    val details: List<GeminiErrorDetail> = emptyList(),
)

/**
 * One entry of [GeminiError.details]. Entries of different types share this class: only the
 * fields of QuotaFailure ([violations]) and of RetryInfo ([retryDelay]) are read.
 *
 * @property retryDelay How long to wait, as a duration in seconds (e.g. "36s" or "36.5s").
 */
@Serializable
internal data class GeminiErrorDetail(
    @SerialName("@type") val type: String? = null,
    val violations: List<GeminiQuotaViolation> = emptyList(),
    val retryDelay: String? = null,
)

/** One quota that was exceeded. */
@Serializable
internal data class GeminiQuotaViolation(
    val quotaId: String? = null,
    val quotaMetric: String? = null,
    val quotaValue: String? = null,
)

/** Gemini's role for the user's turns. */
internal const val ROLE_USER = "user"

/** Gemini's role for the model's turns (the mentor's). */
internal const val ROLE_MODEL = "model"

/**
 * Told to the model in place of an image that could not be sent (e.g. its copy was not restored
 * from a backup), so that it does not make up what the image showed.
 */
internal const val IMAGE_NOT_SENT_NOTE =
    "[An image was attached to this message, but it is no longer available.]"

/**
 * Converts this message into a turn of the chat: its image, if any, followed by its text, as
 * Gemini recommends. An empty text is left out, as Gemini rejects empty parts, unless the
 * message has nothing else.
 *
 * @param images The images that can be sent, by URI (see [readInlineImages]). If the message's
 * image is not among them, [IMAGE_NOT_SENT_NOTE] is sent in its place.
 */
internal fun ChatMessage.toGeminiContent(images: Map<URI, GeminiInlineData> = emptyMap()): GeminiContent {
    val imagePart = imageUri?.let { uri ->
        val image = images[uri]
        if (image != null) GeminiPart(inlineData = image)
        else GeminiPart(text = IMAGE_NOT_SENT_NOTE)
    }

    val textPart = if (text.isEmpty() && imagePart != null) null else GeminiPart(text = text)
    return GeminiContent(role = author.geminiRole, parts = listOfNotNull(imagePart, textPart))
}

/** Gemini's role for the turns written by this author. */
private val Author.geminiRole: String
    get() = when (this) {
        Author.USER -> ROLE_USER
        Author.MENTOR -> ROLE_MODEL
    }

/**
 * Builds the request for this [history] (oldest first) with the given [systemInstruction].
 * @param images The images of the [history] that can be sent, by URI (see [readInlineImages]).
 */
internal fun geminiRequestOf(
    history: List<ChatMessage>,
    systemInstruction: String,
    images: Map<URI, GeminiInlineData> = emptyMap(),
): GeminiRequest =
    GeminiRequest(
        contents = history.map { it.toGeminiContent(images) },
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
