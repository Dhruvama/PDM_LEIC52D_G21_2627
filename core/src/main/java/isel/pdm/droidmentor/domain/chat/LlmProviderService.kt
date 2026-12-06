package isel.pdm.droidmentor.domain.chat

import kotlinx.coroutines.flow.Flow

/**
 * Contract for the service that asks the Gemini model for the mentor's next reply.
 *
 * Requests are stateless: every call carries the whole conversation history.
 * Service failures surface only as [RemoteServiceException].
 */
interface LlmProviderService {
    /**
     * Generates the mentor's reply to the given conversation, a piece at a time, as the model
     * writes it.
     *
     * The flow is cold: nothing is asked to the service until it is collected, and each
     * collection asks again. It emits the pieces of the reply in order, each with only the text
     * that is new (joined, they make the whole reply), and completes when the reply is whole.
     * It emits at least one non-blank piece before completing normally.
     *
     * The flow fails with [RemoteServiceException] if the service cannot give a reply, including
     * a failure in the middle of the reply (the pieces already emitted are then only part of it).
     *
     * @param history The whole conversation, oldest first. Must not be empty; the last message is the user's.
     * @return The pieces of the mentor's reply, in order.
     * @throws IllegalArgumentException If [history] is empty.
     */
    suspend fun streamReply(history: List<ChatMessage>): Flow<String>
}
