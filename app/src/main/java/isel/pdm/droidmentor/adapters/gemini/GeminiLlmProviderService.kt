package isel.pdm.droidmentor.adapters.gemini

import isel.pdm.droidmentor.domain.chat.ChatMessage
import isel.pdm.droidmentor.domain.chat.LlmProviderService
import isel.pdm.droidmentor.domain.chat.RemoteServiceException
import isel.pdm.droidmentor.domain.chat.UnexpectedServiceException
import isel.pdm.droidmentor.domain.chat.images.ImageSource
import isel.pdm.droidmentor.domain.settings.GeminiModel
import isel.pdm.droidmentor.domain.settings.MentorSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.serialization.SerializationException

/**
 * An [LlmProviderService] that asks Gemini for the mentor's replies, a piece at a time, with the
 * streamGenerateContent endpoint (SSE).
 *
 * Every request is stateless: it carries the whole chat, plus the system instruction
 * with the mentor's persona. The API key and the model are read from [settings] on every
 * request, so changes made in the settings are used at once.
 *
 * Sending the request and translating its failures is done by [api]; this service only builds
 * the request and reads the reply.
 *
 * The images of the messages are read from [images] and sent within the request (inline_data),
 * on every request, as Gemini keeps nothing between them. An image that cannot be sent does not
 * stop the chat: the model is told it is no longer available (see [readInlineImages]).
 *
 * @param api The API used to send the requests.
 * @param settings Gives the current settings (API key, model, ...).
 * @param systemInstruction Builds the text of the system instruction from the settings.
 * @param images The source of the messages' images (i.e. their local copies).
 */
class GeminiLlmProviderService(
    private val api: GeminiApi,
    private val settings: suspend () -> MentorSettings,
    private val systemInstruction: (MentorSettings) -> String,
    private val images: ImageSource,
) : LlmProviderService {

    /**
     * The request is sent, with the settings as they are then, when the flow is collected.
     * Each chunk Gemini sends gives one piece, unless it has no text (e.g. the last chunk, which
     * may carry only the finish reason).
     *
     * The flow fails with [RemoteServiceException] if Gemini cannot give a reply, including when
     * it blocks it before writing anything.
     *
     * @throws IllegalArgumentException If [history] is empty.
     */
    override suspend fun streamReply(history: List<ChatMessage>): Flow<String> {
        // An empty history is a bug in the caller, not a service failure
        require(history.isNotEmpty()) { "History must not be empty" }

        return flow {
            val current = settings()
            val request = geminiRequestOf(history, systemInstruction(current), images.readInlineImages(history))
            val body = geminiJson.encodeToString(request)
            val chunks = api.postStream(streamPath(current.model), current.apiKey, body)
            emitAll(chunks.decodeReplyChunks())
        }
    }

    /**
     * Turns the data of each chunk into its text, skipping chunks without text.
     * Fails with [UnexpectedServiceException] if the stream ends without any text (e.g. blocked).
     */
    private fun Flow<String>.decodeReplyChunks(): Flow<String> = flow {
        var hasText = false
        var lastChunk: GeminiResponse? = null
        collect { data ->
            val chunk = decode(data)
            lastChunk = chunk
            val text = chunk.chunkText()
            if (text.isNotEmpty()) {
                hasText = hasText || text.isNotBlank()
                emit(text)
            }
        }
        if (!hasText) {
            throw UnexpectedServiceException(lastChunk?.noReplyReason() ?: "Gemini gave no reply")
        }
    }

    /** The path of the streaming endpoint for [model], asking for Server-Sent Events. */
    private fun streamPath(model: GeminiModel): String =
        "models/${model.id}:streamGenerateContent?alt=sse"

    /**
     * Decodes the given chunk of a streamed response.
     * @throws UnexpectedServiceException If the chunk is not the expected one.
     */
    private fun decode(json: String): GeminiResponse =
        try {
            geminiJson.decodeFromString<GeminiResponse>(json)
        } catch (e: SerializationException) {
            throw UnexpectedServiceException("Unexpected response from Gemini", e)
        }
}
