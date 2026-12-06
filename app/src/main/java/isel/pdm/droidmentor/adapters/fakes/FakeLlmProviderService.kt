package isel.pdm.droidmentor.adapters.fakes

import isel.pdm.droidmentor.domain.chat.ChatMessage
import isel.pdm.droidmentor.domain.chat.LlmProviderService
import isel.pdm.droidmentor.domain.chat.RemoteServiceException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

/**
 * A fake implementation of the [LlmProviderService] interface, answering with canned replies instead
 * of calling the Gemini model. We use it to have fine control over the service behavior while
 * developing the app and in ViewModel tests.
 *
 * It is meant to be used only during development and in tests, confined to the main thread. It is
 * therefore not thread safe.
 *
 * @param latency How long each call waits before answering, to simulate the network.
 * @param pieceInterval Time between two pieces of a streamed reply (see [streamReply]).
 */
class FakeLlmProviderService(
    private val latency: Duration = 1500.milliseconds,
    private val pieceInterval: Duration = 60.milliseconds,
) : LlmProviderService {

    /**
     * When not `null`, the next stream of [streamReply] fails with it after the delay, before
     * any piece, and it is reset to `null`. Used by tests to
     * simulate service errors.
     */
    var nextFailure: RemoteServiceException? = null

    /** The replies given in turn, cycling back to the first after the last. */
    private val cannedReplies = listOf(
        "Good question! Start small: get it working first, then make it clean. " +
            "What have you tried so far?",
        """
        Here is how you would hold that state in a ViewModel:

        ```kotlin
        class CounterViewModel : ViewModel() {
            private val _count = MutableStateFlow(0)
            val count: StateFlow<Int> = _count.asStateFlow()

            fun increment() {
                _count.value += 1
            }
        }
        ```

        The screen collects `count` and calls `increment()` on click.
        """.trimIndent(),
        """
        Before you write more code, check these points:

        - Keep composables free of business logic.
        - Hoist state to the caller or the ViewModel.
        - Expose immutable types from the ViewModel.
        - Test the ViewModel with a fake repository.
        """.trimIndent(),
        "Nice work! That approach is solid. Next step: write a unit test for it, " +
            "so you can refactor without fear.",
    )

    /** How many replies have been given so far; picks the next one from [cannedReplies]. */
    private var replyCount = 0

    /**
     * The reply comes in pieces of [PIECE_LENGTH] characters, one every
     * [pieceInterval], as Gemini's streaming endpoint does. Waits [latency] before the first piece.
     * Every collection gives the next canned reply.
     *
     * @param history The whole chat, oldest first. The last message is the user's.
     * @return The pieces of the next canned reply.
     * @throws IllegalArgumentException If [history] is empty.
     */
    override suspend fun streamReply(history: List<ChatMessage>): Flow<String> {
        // An empty history is a bug in the caller, not a service failure
        require(history.isNotEmpty()) { "History must not be empty" }

        return flow {
            delay(latency) // Simulate the network

            val failure = nextFailure
            if (failure != null) {
                nextFailure = null
                throw failure
            }

            val reply = nextCannedReply()
            reply.chunked(PIECE_LENGTH).forEachIndexed { i, piece ->
                if (i > 0) {
                    delay(pieceInterval)
                    val midStream = nextFailureMidStream
                    if (midStream != null) {
                        nextFailureMidStream = null
                        throw midStream
                    }
                }
                emit(piece)
            }
        }
    }

    /**
     * When not `null`, the next stream of [streamReply] fails with it after its first piece,
     * and it is reset to `null`. Used by tests to simulate a reply that breaks in the middle.
     */
    var nextFailureMidStream: RemoteServiceException? = null

    /** The next canned reply, cycling back to the first after the last. */
    private fun nextCannedReply(): String {
        val reply = cannedReplies[replyCount % cannedReplies.size]
        replyCount++
        return reply
    }

    private companion object {
        /** How many characters each piece of a streamed reply has. */
        const val PIECE_LENGTH = 12
    }
}
