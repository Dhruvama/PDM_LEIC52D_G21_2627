package isel.pdm.droidmentor.adapters.gemini

import isel.pdm.droidmentor.domain.chat.ChatMessage
import isel.pdm.droidmentor.domain.chat.LlmProviderService
import isel.pdm.droidmentor.domain.chat.RemoteServiceException
import isel.pdm.droidmentor.domain.chat.UnexpectedServiceException
import isel.pdm.droidmentor.domain.settings.MentorSettings
import kotlinx.serialization.SerializationException

/**
 * An [LlmProviderService] that asks Gemini (generateContent endpoint) for the mentor's replies.
 *
 * Every request is stateless: it carries the whole chat, plus the system instruction
 * with the mentor's persona. The API key and the model are read from [settings] on every
 * request, so changes made in the settings are used at once.
 *
 * Sending the request and translating its failures is done by [api]; this service only builds
 * the request and reads the reply.
 *
 * @param api The API used to send the requests.
 * @param settings Gives the current settings (API key, model, ...).
 * @param systemInstruction Builds the text of the system instruction from the settings.
 */
class GeminiLlmProviderService(
    private val api: GeminiApi,
    private val settings: suspend () -> MentorSettings,
    private val systemInstruction: (MentorSettings) -> String,
) : LlmProviderService {

    /**
     * @throws RemoteServiceException If Gemini cannot give a reply, including when it blocks it.
     * @throws IllegalArgumentException If [history] is empty.
     */
    override suspend fun generateReply(history: List<ChatMessage>): String {
        // An empty history is a bug in the caller, not a service failure
        require(history.isNotEmpty()) { "History must not be empty" }

        val current = settings()
        val request = geminiRequestOf(history, systemInstruction(current))
        val response = generateContent(request, current)
        return response.replyText() ?: throw UnexpectedServiceException(response.noReplyReason())
    }

    /**
     * Calls Gemini's generateContent endpoint for the model chosen in [current], with its API key.
     * @throws RemoteServiceException If the request fails or the response is not the expected one.
     */
    private suspend fun generateContent(request: GeminiRequest, current: MentorSettings): GeminiResponse {
        val json = api.post(
            path = "models/${current.model.id}:generateContent",
            apiKey = current.apiKey,
            body = geminiJson.encodeToString(request),
        )
        return decode(json)
    }

    /**
     * Decodes the given response body.
     * @throws UnexpectedServiceException If the body is not the expected one.
     */
    private fun decode(json: String): GeminiResponse =
        try {
            geminiJson.decodeFromString<GeminiResponse>(json)
        } catch (e: SerializationException) {
            throw UnexpectedServiceException("Unexpected response from Gemini", e)
        }
}
