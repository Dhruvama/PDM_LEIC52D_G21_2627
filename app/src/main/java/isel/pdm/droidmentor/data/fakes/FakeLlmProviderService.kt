package isel.pdm.droidmentor.data.fakes

import isel.pdm.droidmentor.domain.chat.ChatMessage
import isel.pdm.droidmentor.domain.chat.LlmProviderService
import isel.pdm.droidmentor.domain.chat.RemoteServiceException
import kotlinx.coroutines.delay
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
 */
class FakeLlmProviderService(
    private val latency: Duration = 1500.milliseconds,
) : LlmProviderService {

    /**
     * When not `null`, the next call to [generateReply] throws it, after the delay, and it is
     * reset to `null`. Used by tests to simulate service errors.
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
     * Waits [latency], to simulate the network, then answers with the next canned reply. The
     * content of the history is ignored.
     *
     * @param history The whole conversation, oldest first. The last message is the user's.
     * @return The next canned reply.
     * @throws RemoteServiceException When [nextFailure] is set.
     * @throws IllegalArgumentException If [history] is empty.
     */
    override suspend fun generateReply(history: List<ChatMessage>): String {
        delay(latency) // Simulate the network

        val failure = nextFailure
        if (failure != null) {
            nextFailure = null
            throw failure
        }

        // An empty history is a bug in the caller, not a service failure
        require(history.isNotEmpty()) { "History must not be empty" }

        val reply = cannedReplies[replyCount % cannedReplies.size]
        replyCount++
        return reply
    }
}
