package isel.pdm.droidmentor.domain.chat

/**
 * Contract for the service that asks the Gemini model for the mentor's next reply.
 *
 * Requests are stateless: every call carries the whole conversation history.
 * Service failures surface only as [RemoteServiceException].
 */
interface LlmProviderService {
    /**
     * Generates the mentor's reply to the given conversation.
     *
     * @param history The whole conversation, oldest first. Must not be empty; the last message is the user's.
     * @return The text of the mentor's reply.
     * @throws RemoteServiceException If the service cannot give a reply.
     */
    suspend fun generateReply(history: List<ChatMessage>): String
}
