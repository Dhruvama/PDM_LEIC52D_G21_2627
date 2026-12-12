package isel.pdm.droidmentor.screens.activechat

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import isel.pdm.droidmentor.adapters.fakes.FakeChatRepository
import isel.pdm.droidmentor.adapters.fakes.FakeImageStore
import isel.pdm.droidmentor.adapters.fakes.FakeLlmProviderService
import isel.pdm.droidmentor.adapters.fakes.FakeMessageRepository
import isel.pdm.droidmentor.domain.RecoverablePersistenceException
import isel.pdm.droidmentor.domain.chat.Author
import isel.pdm.droidmentor.domain.chat.ChatMessage
import isel.pdm.droidmentor.domain.chat.InvalidApiKeyException
import isel.pdm.droidmentor.domain.chat.LlmProviderService
import isel.pdm.droidmentor.domain.chat.NoConnectivityException
import isel.pdm.droidmentor.domain.chat.RateLimitedException
import isel.pdm.droidmentor.domain.chat.UnknownRateLimitException
import isel.pdm.droidmentor.domain.connectivity.ConnectivityObserver
import isel.pdm.droidmentor.domain.history.ChatSummary
import isel.pdm.droidmentor.domain.history.ChatRepository
import isel.pdm.droidmentor.replies.ReplyStreamer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/**
 * Behaviour of [ActiveChatScreenViewModel] with the fakes: sending, failures and retry, editing
 * (rewrite) and regenerating. Runs in virtual time, so the fakes' latency costs nothing.
 *
 * The state is only computed while collected (as the screen does), so every test collects it.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ActiveChatScreenViewModelTests {

    /** Unconfined, so the state reflects each action before the next line of the test. */
    private val dispatcher = UnconfinedTestDispatcher()

    /**
     * Stands for the application's scope, where the replies run: it outlives the ViewModels.
     * Not the test's background scope, whose work advanceUntilIdle doesn't wait for.
     */
    private val applicationScope = CoroutineScope(SupervisorJob() + dispatcher)

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() {
        applicationScope.cancel()
        Dispatchers.resetMain()
    }

    /** Wraps [FakeLlmProviderService] and keeps the history of every call. */
    private class RecordingLlmService(
        val delegate: FakeLlmProviderService = FakeLlmProviderService(),
    ) : LlmProviderService {
        val histories = mutableListOf<List<ChatMessage>>()

        override suspend fun streamReply(history: List<ChatMessage>): Flow<String> {
            histories += history
            return delegate.streamReply(history)
        }
    }

    /** A connectivity that the test switches on and off with [online]. Starts online. */
    private class SwitchableConnectivity(online: Boolean = true) : ConnectivityObserver {
        val online = MutableStateFlow(online)
        override val isOnline: Flow<Boolean> = this.online
    }

    /** A streamer of [llm]'s replies into [messages], running in the [applicationScope]. */
    private fun streamerOf(llm: LlmProviderService, messages: FakeMessageRepository) =
        ReplyStreamer(llm, messages, applicationScope)

    /** Creates the ViewModel and collects its state until the test ends, like the screen does. */
    private fun TestScope.viewModel(
        llm: LlmProviderService = FakeLlmProviderService(),
        chatRepository: ChatRepository = FakeChatRepository(emptyList()),
        connectivity: ConnectivityObserver = SwitchableConnectivity(),
    ): ActiveChatScreenViewModel {
        val messages = FakeMessageRepository()
        val vm = ActiveChatScreenViewModel(
            chatRepository, messages, streamerOf(llm, messages), connectivity, FakeImageStore(), SavedStateHandle(),
        )
        backgroundScope.launch { vm.state.collect {} }
        return vm
    }

    /** Types [text] and sends it. */
    private fun ActiveChatScreenViewModel.type(text: String) {
        updateInput(text)
        send()
    }

    private val ActiveChatScreenViewModel.current: ActiveChatScreenState
        get() = state.value

    @Test
    fun `sending clears the composer and waits for the reply`() = runTest(dispatcher) {
        val vm = viewModel()

        vm.type("Hello")
        advanceTimeBy(1000) // Saved, but the reply (1500 ms) has not arrived

        assertEquals("", vm.current.inputText)
        assertEquals(ChatStatus.Waiting, vm.current.status)
        assertFalse(vm.current.canSend)
    }

    @Test
    fun `sending the first message saves it, titles the chat and shows the reply`() = runTest(dispatcher) {
        val vm = viewModel()

        vm.type("Hello mentor")
        advanceUntilIdle()

        assertEquals(ChatStatus.Idle, vm.current.status)
        assertEquals("Hello mentor", vm.current.chatTitle)
        assertEquals(listOf(Author.USER, Author.MENTOR), vm.current.messages.map { it.author })
        assertEquals("Hello mentor", vm.current.messages[0].text)
    }

    @Test
    fun `each request carries the whole chat, ending with the user message`() = runTest(dispatcher) {
        val llm = RecordingLlmService()
        val vm = viewModel(llm)

        vm.type("First")
        advanceUntilIdle()
        vm.type("Second")
        advanceUntilIdle()

        assertEquals(listOf("First"), llm.histories[0].map { it.text })
        assertEquals(3, llm.histories[1].size)
        assertEquals("Second", llm.histories[1].last().text)
        assertEquals(Author.USER, llm.histories[1].last().author)
        assertEquals(4, vm.current.messages.size)
    }

    @Test
    fun `a second quick send while waiting is ignored`() = runTest(dispatcher) {
        val llm = RecordingLlmService()
        val vm = viewModel(llm)

        vm.type("First")
        vm.type("Second")
        advanceUntilIdle()

        assertEquals(1, llm.histories.size)
        assertEquals("Second", vm.current.inputText) // Kept in the composer for later
    }

    @Test
    fun `send is ignored when the composer is blank`() = runTest(dispatcher) {
        val llm = RecordingLlmService()
        val vm = viewModel(llm)

        vm.type("   ")
        advanceUntilIdle()

        assertTrue(vm.current.messages.isEmpty())
        assertTrue(llm.histories.isEmpty())
        assertEquals(ChatStatus.Idle, vm.current.status)
    }

    @Test
    fun `a service failure shows its reason and keeps the user message`() = runTest(dispatcher) {
        val llm = FakeLlmProviderService().apply { nextFailure = UnknownRateLimitException() }
        val vm = viewModel(llm)

        vm.type("Hello")
        advanceUntilIdle()

        assertFailedWith<RateLimitedException>(ChatStatus.RetryAction.RequestReply, vm.current.status)
        assertEquals(listOf(Author.USER), vm.current.messages.map { it.author })
    }

    @Test
    fun `an invalid key is reported as INVALID_KEY`() = runTest(dispatcher) {
        val llm = FakeLlmProviderService().apply { nextFailure = InvalidApiKeyException() }
        val vm = viewModel(llm)

        vm.type("Hello")
        advanceUntilIdle()

        assertFailedWith<InvalidApiKeyException>(ChatStatus.RetryAction.RequestReply, vm.current.status)
    }

    @Test
    fun `retry after a failed reply asks again without saving the message twice`() = runTest(dispatcher) {
        val llm = FakeLlmProviderService().apply { nextFailure = UnknownRateLimitException() }
        val vm = viewModel(llm)
        vm.type("Hello")
        advanceUntilIdle()

        vm.retry()
        advanceUntilIdle()

        assertEquals(ChatStatus.Idle, vm.current.status)
        assertEquals(listOf(Author.USER, Author.MENTOR), vm.current.messages.map { it.author })
    }

    @Test
    fun `dismissing the error returns to Idle`() = runTest(dispatcher) {
        val llm = FakeLlmProviderService().apply { nextFailure = UnknownRateLimitException() }
        val vm = viewModel(llm)
        vm.type("Hello")
        advanceUntilIdle()

        vm.dismissError()

        assertEquals(ChatStatus.Idle, vm.current.status)
    }

    @Test
    fun `a storage failure puts the message back in the composer`() = runTest(dispatcher) {
        val failingChatRepository = object : ChatRepository {
            override val chats = emptyFlow<List<ChatSummary>>()
            override fun search(query: String) = emptyFlow<List<ChatSummary>>()
            override suspend fun create(firstMessage: String): Long = throw RecoverablePersistenceException()
            override suspend fun delete(id: Long) {}
        }
        val vm = viewModel(chatRepository = failingChatRepository)

        vm.type("Hello")
        advanceUntilIdle()

        assertFailedWith<RecoverablePersistenceException>(ChatStatus.RetryAction.ResendComposer, vm.current.status)
        assertEquals("Hello", vm.current.inputText)
        assertTrue(vm.current.messages.isEmpty())
    }

    @Test
    fun `startEditing puts the message in the composer and cancelEditing gives the draft back`() =
        runTest(dispatcher) {
            val vm = viewModel()
            vm.type("Original")
            advanceUntilIdle()
            vm.updateInput("draft")
            val userMessage = vm.current.messages.first()

            vm.startEditing(userMessage.id)

            assertEquals(userMessage.id, vm.current.editingMessageId)
            assertEquals("Original", vm.current.inputText)

            vm.cancelEditing()

            assertNull(vm.current.editingMessageId)
            assertEquals("draft", vm.current.inputText)
        }

    @Test
    fun `startEditing is ignored for a mentor message`() = runTest(dispatcher) {
        val vm = viewModel()
        vm.type("Hello")
        advanceUntilIdle()

        vm.startEditing(vm.current.messages.last().id)

        assertFalse(vm.current.isEditing)
    }

    @Test
    fun `sending an edit rewrites the message, drops the ones after it and asks again`() =
        runTest(dispatcher) {
            val llm = RecordingLlmService()
            val vm = viewModel(llm)
            vm.type("First")
            advanceUntilIdle()
            vm.type("Second")
            advanceUntilIdle()
            val first = vm.current.messages.first()

            vm.startEditing(first.id)
            vm.updateInput("First, edited")
            vm.send()
            advanceUntilIdle()

            assertFalse(vm.current.isEditing)
            assertEquals("", vm.current.inputText)
            assertEquals(ChatStatus.Idle, vm.current.status)
            assertEquals(listOf("First, edited"), llm.histories.last().map { it.text })
            assertEquals(2, vm.current.messages.size)
            assertEquals(first.id, vm.current.messages[0].id)
            assertEquals("First, edited", vm.current.messages[0].text)
        }

    /** A saved chat with one exchange, to open with an id instead of starting a new chat. */
    private val savedChat = ChatSummary(
        id = 7L, title = "Saved chat", lastMessage = "Saved reply",
        lastUpdatedMillis = 0L, messageCount = 2,
    )

    /** Creates the ViewModel opening [savedChat], and collects its state like the screen does. */
    private fun TestScope.viewModelOfSavedChat(llm: LlmProviderService = FakeLlmProviderService()): ActiveChatScreenViewModel {
        val messages = FakeMessageRepository()
        backgroundScope.launch {
            messages.add(savedChat.id, Author.USER, "Saved question")
            messages.add(savedChat.id, Author.MENTOR, "Saved reply")
        }
        val vm = ActiveChatScreenViewModel(
            chatRepository = FakeChatRepository(listOf(savedChat)),
            messageRepository = messages,
            replyStreamer = streamerOf(llm, messages),
            connectivityObserver = SwitchableConnectivity(),
            imageStore = FakeImageStore(),
            savedState = SavedStateHandle(),
            initialChatId = savedChat.id,
        )
        backgroundScope.launch { vm.state.collect {} }
        return vm
    }

    @Test
    fun `opening a saved chat shows its title and messages`() = runTest(dispatcher) {
        val vm = viewModelOfSavedChat()
        advanceUntilIdle()

        assertEquals("Saved chat", vm.current.chatTitle)
        assertEquals(listOf("Saved question", "Saved reply"), vm.current.messages.map { it.text })
        assertEquals(ChatStatus.Idle, vm.current.status)
    }

    @Test
    fun `opening a saved chat is loading until its messages are read`() = runTest(dispatcher) {
        val vm = viewModelOfSavedChat()

        assertTrue(vm.current.isLoadingMessages) // The fake takes 300 ms to read

        advanceUntilIdle()

        assertFalse(vm.current.isLoadingMessages)
        assertEquals(2, vm.current.messages.size)
    }

    @Test
    fun `a new chat is never loading, not even when the first message is sent`() = runTest(dispatcher) {
        val vm = viewModel()
        val loading = mutableListOf<Boolean>()
        backgroundScope.launch { vm.state.collect { loading += it.isLoadingMessages } }

        assertFalse(vm.current.isLoadingMessages)
        vm.type("Hello")
        advanceUntilIdle()

        assertFalse(loading.any { it })
    }

    @Test
    fun `sending in a saved chat adds to it with the whole history and keeps its title`() =
        runTest(dispatcher) {
            val llm = RecordingLlmService()
            val vm = viewModelOfSavedChat(llm)
            advanceUntilIdle()

            vm.type("Follow-up")
            advanceUntilIdle()

            assertEquals("Saved chat", vm.current.chatTitle)
            assertEquals(listOf("Saved question", "Saved reply", "Follow-up"), llm.histories.single().map { it.text })
            assertEquals(4, vm.current.messages.size)
        }

    @Test
    fun `regenerating a reply replaces it with a new one`() = runTest(dispatcher) {
        val vm = viewModel()
        vm.type("Hello")
        advanceUntilIdle()
        val oldReply = vm.current.messages.last()

        vm.regenerateMessage(oldReply.id)
        advanceUntilIdle()

        assertEquals(2, vm.current.messages.size)
        val newReply = vm.current.messages.last()
        assertEquals(Author.MENTOR, newReply.author)
        assertNotEquals(oldReply.id, newReply.id)
        assertNotEquals(oldReply.text, newReply.text) // The fake cycles to its next reply
    }

    //------------------------------------------ Connectivity ------------------------------------------//

    @Test
    fun `losing the connection shows the screen offline and blocks sending`() = runTest(dispatcher) {
        val connectivity = SwitchableConnectivity()
        val vm = viewModel(connectivity = connectivity)
        vm.updateInput("Hello")
        assertFalse(vm.current.isOffline)
        assertTrue(vm.current.canSend)

        connectivity.online.value = false

        assertTrue(vm.current.isOffline)
        assertFalse(vm.current.canSend)
    }

    @Test
    fun `offline, the reply is not asked and retrying once online asks for it`() = runTest(dispatcher) {
        val connectivity = SwitchableConnectivity()
        val llm = RecordingLlmService()
        val vm = viewModel(llm = llm, connectivity = connectivity)
        vm.type("Hello")
        connectivity.online.value = false // After sending, before the reply is asked
        advanceUntilIdle()

        assertFailedWith<NoConnectivityException>(ChatStatus.RetryAction.RequestReply, vm.current.status)
        assertTrue(llm.histories.isEmpty())
        assertEquals(listOf(Author.USER), vm.current.messages.map { it.author }) // Kept offline

        connectivity.online.value = true
        vm.retry()
        advanceUntilIdle()

        assertEquals(ChatStatus.Idle, vm.current.status)
        assertEquals(listOf(Author.USER, Author.MENTOR), vm.current.messages.map { it.author })
    }

    @Test
    fun `regenerating offline keeps the old reply`() = runTest(dispatcher) {
        val connectivity = SwitchableConnectivity()
        val vm = viewModel(connectivity = connectivity)
        vm.type("Hello")
        advanceUntilIdle()
        val reply = vm.current.messages.last()

        connectivity.online.value = false
        vm.regenerateMessage(reply.id)
        advanceUntilIdle()

        assertFailedWith<NoConnectivityException>(ChatStatus.RetryAction.Regenerate(reply.id), vm.current.status)
        assertEquals(reply, vm.current.messages.last())
    }

    //------------------------------------------ Gradual reveal ------------------------------------------//

    @Test
    fun `a new reply is shown a few characters at a time until it is whole`() = runTest(dispatcher) {
        val vm = viewModel()
        val shownReplies = mutableListOf<String>()
        backgroundScope.launch {
            vm.state.collect { state ->
                state.messages.lastOrNull()?.takeIf { it.author == Author.MENTOR }?.let { shownReplies += it.text }
            }
        }

        vm.type("Hello")
        advanceUntilIdle()

        val whole = vm.current.messages.last().text
        assertEquals(whole, shownReplies.last())
        assertTrue(shownReplies.first().length < whole.length)
        assertTrue(shownReplies.all { whole.startsWith(it) })
        assertEquals(shownReplies.map { it.length }.sorted(), shownReplies.map { it.length })
    }

    @Test
    fun `opening a saved chat shows its replies whole, without revealing them`() = runTest(dispatcher) {
        val vm = viewModelOfSavedChat()
        val shownReplies = mutableListOf<String>()
        backgroundScope.launch {
            vm.state.collect { state ->
                state.messages.lastOrNull()?.takeIf { it.author == Author.MENTOR }?.let { shownReplies += it.text }
            }
        }
        advanceUntilIdle()

        assertTrue(shownReplies.isNotEmpty())
        assertTrue(shownReplies.all { it == "Saved reply" })
    }

    @Test
    fun `revealedLengths grows step by step up to the whole length`() = runTest(dispatcher) {
        assertEquals(listOf(2, 4, 5), revealedLengths(flowOf(5)).toList())
        assertEquals(emptyList(), revealedLengths(flowOf(0)).toList())
    }

    @Test
    fun `revealedLengths of a long reply takes at most the maximum duration`() = runTest(dispatcher) {
        val start = testScheduler.currentTime

        val lengths = revealedLengths(flowOf(10_000)).toList()

        assertEquals(10_000, lengths.last())
        val elapsed = testScheduler.currentTime - start
        assertTrue(elapsed <= REVEAL_MAX_DURATION.inWholeMilliseconds)
    }

    @Test
    fun `revealedLengths follows a reply that grows, never past what arrived`() = runTest(dispatcher) {
        val arrived = flow {
            emit(10)
            delay(1000)
            emit(30)
        }

        val lengths = revealedLengths(arrived).toList()

        assertEquals(30, lengths.last())
        assertEquals(lengths.sorted(), lengths)
        assertTrue(10 in lengths) // Caught up with the first piece before the second arrived
    }

    @Test
    fun `revealedLengths whose steps run late still takes at most the maximum duration`() = runTest(dispatcher) {
        // Every step runs 100 ms after the previous one, as when the main thread is busy drawing
        val lateStep = 100.milliseconds
        val lateClock = object : TimeSource {
            override fun markNow() = object : TimeMark {
                override fun elapsedNow() = lateStep
            }
        }

        val lengths = revealedLengths(flowOf(10_000), timeSource = lateClock).toList()

        assertEquals(10_000, lengths.last())
        assertTrue(lateStep * (lengths.size - 1) <= REVEAL_MAX_DURATION)
    }

    @Test
    fun `revealedLengths does not count the wait for more as reveal time`() = runTest(dispatcher) {
        val arrived = flow {
            emit(10)
            delay(1000)
            emit(30)
        }

        val lengths = revealedLengths(arrived, timeSource = testScheduler.timeSource).toList()

        // The second piece is revealed gradually, not shown at once for the second waited
        val afterFirst = lengths.dropWhile { it <= 10 }
        assertTrue(afterFirst.size > 1)
        assertEquals(30, afterFirst.last())
    }

    @Test
    fun `revealedLengths starts after the part already visible`() = runTest(dispatcher) {
        val lengths = revealedLengths(flowOf(8), initiallyVisible = 5).toList()

        assertEquals(listOf(7, 8), lengths)
    }

    //------------------------------------------ Streaming ------------------------------------------//

    @Test
    fun `while the reply arrives, the screen shows only the part revealed so far`() = runTest(dispatcher) {
        val vm = viewModel()
        val streamed = mutableListOf<ActiveChatScreenState>()
        backgroundScope.launch {
            vm.state.collect { state -> if (state.streamingMessageId != null) streamed += state }
        }

        vm.type("Hello")
        advanceUntilIdle()

        val whole = vm.current.messages.last().text
        assertTrue(streamed.isNotEmpty())
        // The message on screen (the one copied) is only what is shown, never the whole saved reply
        val shown = streamed.map { state -> state.messages.single { it.id == state.streamingMessageId }.text }
        assertTrue(shown.first().length < whole.length)
        assertTrue(shown.all { whole.startsWith(it) })
        assertNull(vm.current.streamingMessageId)
    }

    @Test
    fun `a reply that breaks in the middle is deleted and can be asked again`() = runTest(dispatcher) {
        val llm = FakeLlmProviderService().apply { nextFailureMidStream = UnknownRateLimitException() }
        val vm = viewModel(llm)

        vm.type("Hello")
        advanceUntilIdle()

        assertFailedWith<RateLimitedException>(ChatStatus.RetryAction.RequestReply, vm.current.status)
        assertEquals(listOf(Author.USER), vm.current.messages.map { it.author })
        assertNull(vm.current.streamingMessageId)

        vm.retry()
        advanceUntilIdle()

        assertEquals(ChatStatus.Idle, vm.current.status)
        assertEquals(listOf(Author.USER, Author.MENTOR), vm.current.messages.map { it.author })
    }

    @Test
    fun `leaving the chat while the reply arrives still saves the whole reply`() = runTest(dispatcher) {
        val llm = FakeLlmProviderService()
        val messages = FakeMessageRepository()
        val streamer = streamerOf(llm, messages)
        val chatId = savedChat.id
        val store = ViewModelStore()
        val vm = ViewModelProvider.create(
            store,
            viewModelFactory {
                initializer {
                    ActiveChatScreenViewModel(
                        chatRepository = FakeChatRepository(listOf(savedChat)),
                        messageRepository = messages,
                        replyStreamer = streamer,
                        connectivityObserver = SwitchableConnectivity(),
                        imageStore = FakeImageStore(),
                        savedState = SavedStateHandle(),
                        initialChatId = chatId,
                    )
                }
            },
        )[ActiveChatScreenViewModel::class]
        backgroundScope.launch { vm.state.collect {} }
        advanceUntilIdle()
        vm.type("Hello")
        advanceTimeBy(2500) // The first pieces arrived (after 1500 ms), not the whole reply
        assertTrue(vm.current.streamingMessageId != null)
        assertTrue(streamer.runningReply(chatId) != null)

        store.clear() // The user leaves the chat: the ViewModel is cleared
        advanceUntilIdle()

        val whole = FakeLlmProviderService().streamReply(vm.current.messages) // The fake's first reply
            .toList().joinToString(separator = "")
        assertEquals(listOf("Hello", whole), messages.messages(chatId).first().map { it.text })
        assertNull(streamer.runningReply(chatId))
    }

    @Test
    fun `opening the chat again while the reply arrives follows it to the end`() = runTest(dispatcher) {
        val llm = FakeLlmProviderService()
        val messages = FakeMessageRepository()
        val streamer = streamerOf(llm, messages)
        val chatId = savedChat.id
        backgroundScope.launch { messages.add(chatId, Author.USER, "Saved question") }
        advanceUntilIdle()
        streamer.start(chatId) // Asked by a screen that is gone
        advanceTimeBy(2500) // The first pieces arrived, not the whole reply

        val vm = ActiveChatScreenViewModel(
            chatRepository = FakeChatRepository(listOf(savedChat)),
            messageRepository = messages,
            replyStreamer = streamer,
            connectivityObserver = SwitchableConnectivity(),
            imageStore = FakeImageStore(),
            savedState = SavedStateHandle(),
            initialChatId = chatId,
        )
        backgroundScope.launch { vm.state.collect {} }

        assertEquals(ChatStatus.Waiting, vm.current.status)
        assertFalse(vm.current.canSend)

        advanceUntilIdle()

        assertEquals(ChatStatus.Idle, vm.current.status)
        assertEquals(listOf(Author.USER, Author.MENTOR), vm.current.messages.map { it.author })
        assertEquals(messages.messages(chatId).first().last().text, vm.current.messages.last().text)
    }
}

/**
 * Asserts that [status] is a failure caused by an [E], whose retry does [retry]. The exceptions
 * are compared by type, since two instances are never equal.
 */
private inline fun <reified E : Exception> assertFailedWith(retry: ChatStatus.RetryAction, status: ChatStatus) {
    val failed = assertIs<ChatStatus.Failed>(status)
    assertIs<E>(failed.error)
    assertEquals(retry, failed.retry)
}
