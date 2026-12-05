package isel.pdm.droidmentor.screens.activechat

import androidx.lifecycle.SavedStateHandle
import isel.pdm.droidmentor.adapters.fakes.FakeChatRepository
import isel.pdm.droidmentor.adapters.fakes.FakeLlmProviderService
import isel.pdm.droidmentor.adapters.fakes.FakeMessageRepository
import isel.pdm.droidmentor.domain.RecoverablePersistenceException
import isel.pdm.droidmentor.domain.chat.Author
import isel.pdm.droidmentor.domain.chat.ChatMessage
import isel.pdm.droidmentor.domain.chat.FailureReason
import isel.pdm.droidmentor.domain.chat.InvalidApiKeyException
import isel.pdm.droidmentor.domain.chat.LlmProviderService
import isel.pdm.droidmentor.domain.chat.RateLimitedException
import isel.pdm.droidmentor.domain.connectivity.ConnectivityObserver
import isel.pdm.droidmentor.domain.history.ChatSummary
import isel.pdm.droidmentor.domain.history.ChatRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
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
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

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

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    /** Wraps [FakeLlmProviderService] and keeps the history of every call. */
    private class RecordingLlmService(
        val delegate: FakeLlmProviderService = FakeLlmProviderService(),
    ) : LlmProviderService {
        val histories = mutableListOf<List<ChatMessage>>()

        override suspend fun generateReply(history: List<ChatMessage>): String {
            histories += history
            return delegate.generateReply(history)
        }
    }

    /** A connectivity that the test switches on and off with [online]. Starts online. */
    private class SwitchableConnectivity(online: Boolean = true) : ConnectivityObserver {
        val online = MutableStateFlow(online)
        override val isOnline: Flow<Boolean> = this.online
    }

    /** Creates the ViewModel and collects its state until the test ends, like the screen does. */
    private fun TestScope.viewModel(
        llm: LlmProviderService = FakeLlmProviderService(),
        chatRepository: ChatRepository = FakeChatRepository(emptyList()),
        connectivity: ConnectivityObserver = SwitchableConnectivity(),
    ): ActiveChatScreenViewModel {
        val vm = ActiveChatScreenViewModel(chatRepository, FakeMessageRepository(), llm, connectivity, SavedStateHandle())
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
        val llm = FakeLlmProviderService().apply { nextFailure = RateLimitedException() }
        val vm = viewModel(llm)

        vm.type("Hello")
        advanceUntilIdle()

        assertEquals(ChatStatus.Failed(FailureReason.RATE_LIMITED, ChatStatus.RetryAction.RequestReply), vm.current.status)
        assertEquals(listOf(Author.USER), vm.current.messages.map { it.author })
    }

    @Test
    fun `an invalid key is reported as INVALID_KEY`() = runTest(dispatcher) {
        val llm = FakeLlmProviderService().apply { nextFailure = InvalidApiKeyException() }
        val vm = viewModel(llm)

        vm.type("Hello")
        advanceUntilIdle()

        assertEquals(ChatStatus.Failed(FailureReason.INVALID_KEY, ChatStatus.RetryAction.RequestReply), vm.current.status)
    }

    @Test
    fun `retry after a failed reply asks again without saving the message twice`() = runTest(dispatcher) {
        val llm = FakeLlmProviderService().apply { nextFailure = RateLimitedException() }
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
        val llm = FakeLlmProviderService().apply { nextFailure = RateLimitedException() }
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
            override suspend fun create(firstMessage: String): Long = throw RecoverablePersistenceException()
            override suspend fun delete(id: Long) {}
        }
        val vm = viewModel(chatRepository = failingChatRepository)

        vm.type("Hello")
        advanceUntilIdle()

        assertEquals(ChatStatus.Failed(FailureReason.UNKNOWN, ChatStatus.RetryAction.ResendComposer), vm.current.status)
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
            llmService = llm,
            connectivityObserver = SwitchableConnectivity(),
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

        assertEquals(ChatStatus.Failed(FailureReason.NO_CONNECTION, ChatStatus.RetryAction.RequestReply), vm.current.status)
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

        assertEquals(ChatStatus.Failed(FailureReason.NO_CONNECTION, ChatStatus.RetryAction.Regenerate(reply.id)), vm.current.status)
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
        assertEquals(listOf(2, 4, 5), revealedLengths(5).toList())
        assertEquals(emptyList(), revealedLengths(0).toList())
    }

    @Test
    fun `revealedLengths of a long reply takes at most the maximum duration`() = runTest(dispatcher) {
        val start = testScheduler.currentTime

        val lengths = revealedLengths(10_000).toList()

        assertEquals(10_000, lengths.last())
        val elapsed = testScheduler.currentTime - start
        assertTrue(elapsed <= ActiveChatScreenViewModel.REVEAL_MAX_DURATION.inWholeMilliseconds)
    }
}
