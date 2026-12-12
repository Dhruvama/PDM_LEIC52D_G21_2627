package isel.pdm.droidmentor.screens.chathistory

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import isel.pdm.droidmentor.MainDispatcherRule
import isel.pdm.droidmentor.domain.PersistenceException
import isel.pdm.droidmentor.domain.RecoverablePersistenceException
import isel.pdm.droidmentor.domain.UnrecoverablePersistenceException
import isel.pdm.droidmentor.domain.history.ChatSummary
import isel.pdm.droidmentor.domain.history.ChatRepository
import isel.pdm.droidmentor.domain.history.matches
import isel.pdm.droidmentor.screens.chathistory.ChatHistoryScreenViewModel.Companion.SEARCH_QUERY_KEY
import isel.pdm.droidmentor.screens.chathistory.ChatHistoryScreenViewModel.Companion.STOP_TIMEOUT
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import kotlin.test.assertIs
import kotlin.time.Duration.Companion.milliseconds

@OptIn(ExperimentalCoroutinesApi::class)
class ChatHistoryScreenViewModelTest {

    private companion object {
        val COROUTINES = ChatSummary(1L, "Coroutines", "Uma coroutine é uma computação suspensa", 3_000L, 4)
        val VIEW_MODELS = ChatSummary(2L, "ViewModel", "O ViewModel sobrevive a mudanças de configuração", 2_000L, 6)
        val UNTITLED = ChatSummary(3L, null, "Como uso o LazyColumn?", 1_000L, 1)
        val NOT_SAVED = ChatSummary(99L, "Room", "Como defino uma entidade?", 500L, 2)

        /** The saved chats, most recent first, as the repository lists them. */
        val SAMPLE_CHATS = listOf(COROUTINES, VIEW_MODELS, UNTITLED)
        val SAMPLE_IDS = SAMPLE_CHATS.map { it.id }
    }

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    /**
     * Stands for the application's scope, where the final deletions run: it outlives the view
     * models. Unconfined, like the Main dispatcher, so a deletion reflects each step at once.
     */
    private val applicationScope = CoroutineScope(SupervisorJob() + mainDispatcherRule.testDispatcher)

    @After
    fun tearDown() = applicationScope.cancel()

    private val repository = ControlledChatRepository(SAMPLE_CHATS)

    /**
     * Collects the states published by the view model until the test ends, as the UI does. The
     * published states are only kept up to date while they are being collected.
     * @return The job of the collector, which can be cancelled to simulate the UI going away.
     */
    private fun TestScope.collectStates(viewModel: ChatHistoryScreenViewModel): Job =
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            launch { viewModel.state.collect {} }
            launch { viewModel.deleteFailure.collect {} }
        }

    /**
     * Creates a view model whose published states are being collected.
     */
    private fun TestScope.createViewModel(
        savedStateHandle: SavedStateHandle = SavedStateHandle(),
        chatRepo: ChatRepository = repository,
    ): ChatHistoryScreenViewModel {
        val viewModel = ChatHistoryScreenViewModel(chatRepo, savedStateHandle, applicationScope)
        collectStates(viewModel)
        return viewModel
    }

    /**
     * Creates a view model whose screen is displaying the error of reading the chats. Subsequent
     * reads have the given [nextOutcome].
     */
    private fun TestScope.createViewModelWithError(
        nextOutcome: Outcome,
    ): Pair<ChatHistoryScreenViewModel, ControlledChatRepository> {
        val failingRepository = ControlledChatRepository(SAMPLE_CHATS, outcome = Outcome.FAILS)
        val viewModel = createViewModel(chatRepo = failingRepository)
        failingRepository.outcome = nextOutcome
        return viewModel to failingRepository
    }

    /** The ids of the chats the screen is showing; fails if it is not showing a list. */
    private fun ChatHistoryScreenViewModel.shownIds(): List<Long> =
        assertIs<ChatHistoryScreenState.Loaded>(state.value).chats.map { it.id }

    // Loading

    @Test
    fun `viewmodel is loading until the state is collected`() = runTest {
        // Act
        val viewModel = ChatHistoryScreenViewModel(repository, SavedStateHandle(), applicationScope)

        // Assert
        assertEquals(ChatHistoryScreenState.Loading, viewModel.state.value)
        assertNull(viewModel.undoableChat.value)
        assertNull(viewModel.deleteFailure.value)
        assertEquals(0, repository.observations)
    }

    @Test
    fun `viewmodel is loading while the chats are being read`() = runTest {
        // Act
        val viewModel = createViewModel(
            chatRepo = ControlledChatRepository(SAMPLE_CHATS, outcome = Outcome.NEVER_EMITS)
        )

        // Assert
        assertEquals(ChatHistoryScreenState.Loading, viewModel.state.value)
    }

    @Test
    fun `shows every saved chat in the order the repository lists them`() = runTest {
        // Act
        val viewModel = createViewModel()

        // Assert
        val state = assertIs<ChatHistoryScreenState.Loaded>(viewModel.state.value)
        assertEquals(SAMPLE_CHATS, state.chats)
        assertEquals("", state.searchQuery)
    }

    @Test
    fun `is empty when there are no saved chats`() = runTest {
        // Act
        val viewModel = createViewModel(chatRepo = ControlledChatRepository(emptyList()))

        // Assert
        assertEquals(ChatHistoryScreenState.Empty, viewModel.state.value)
    }

    @Test
    fun `follows the chats created elsewhere`() = runTest {
        // Arrange
        val emptyRepository = ControlledChatRepository(emptyList())
        val viewModel = createViewModel(chatRepo = emptyRepository)

        // Act - e.g. a chat started in the Active Chat screen
        emptyRepository.put(COROUTINES)

        // Assert
        assertEquals(listOf(COROUTINES.id), viewModel.shownIds())
    }

    // Observation of the sources

    @Test
    fun `chats are only observed while the state is collected`() = runTest {
        // Arrange
        val viewModel = ChatHistoryScreenViewModel(repository, SavedStateHandle(), applicationScope)
        assertEquals(0, repository.observers)

        // Act & Assert - The UI starts collecting
        val collector = collectStates(viewModel)
        assertEquals(1, repository.observers)

        // Act & Assert - The UI stops collecting (e.g. the app goes to the background)
        collector.cancel()
        advanceTimeBy(STOP_TIMEOUT + 1.milliseconds)
        runCurrent()
        assertEquals(0, repository.observers)
    }

    @Test
    fun `chats observation survives short interruptions`() = runTest {
        // Arrange
        val viewModel = ChatHistoryScreenViewModel(repository, SavedStateHandle(), applicationScope)
        val collector = collectStates(viewModel)

        // Act - The UI stops collecting and resumes shortly after (e.g. rotation)
        collector.cancel()
        advanceTimeBy(STOP_TIMEOUT - 1.milliseconds)
        runCurrent()
        assertEquals(1, repository.observers)
        collectStates(viewModel)
        advanceTimeBy(STOP_TIMEOUT * 2)
        runCurrent()

        // Assert - The chats are still observed, by a single collector, and never read again
        assertEquals(1, repository.observers)
        assertEquals(1, repository.observations)
    }

    @Test
    fun `restarting the observation is not taken for a retry`() = runTest {
        // Arrange - The UI goes away for longer than the stop timeout
        val viewModel = ChatHistoryScreenViewModel(repository, SavedStateHandle(), applicationScope)
        val collector = collectStates(viewModel)
        collector.cancel()
        advanceTimeBy(STOP_TIMEOUT + 1.milliseconds)
        runCurrent()

        // Act - The UI comes back, and the chats take a while to be read again
        repository.outcome = Outcome.NEVER_EMITS
        val published = mutableListOf<ChatHistoryScreenState>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.state.collect { published += it }
        }

        // Assert - The last chats are displayed throughout, without going through loading
        assertTrue(published.none { it is ChatHistoryScreenState.Loading })
        assertEquals(SAMPLE_IDS, viewModel.shownIds())
    }

    // Errors and retries

    @Test
    fun `read failure transitions to error state`() = runTest {
        // Act
        val failingRepository = ControlledChatRepository(SAMPLE_CHATS, outcome = Outcome.FAILS)
        val viewModel = createViewModel(chatRepo = failingRepository)

        // Assert - The error instance is not compared, as coroutines may copy it (stack trace
        // recovery, enabled in debug mode)
        val state = assertIs<ChatHistoryScreenState.Error>(viewModel.state.value)
        assertIs<RecoverablePersistenceException>(state.error)
    }

    @Test
    fun `retry from error transitions to loading`() = runTest {
        // Arrange
        val (viewModel, _) = createViewModelWithError(nextOutcome = Outcome.NEVER_EMITS)

        // Act
        viewModel.onRetry()

        // Assert
        assertEquals(ChatHistoryScreenState.Loading, viewModel.state.value)
    }

    @Test
    fun `retry from error reads the chats again`() = runTest {
        // Arrange
        val (viewModel, failingRepository) = createViewModelWithError(nextOutcome = Outcome.EMITS)

        // Act
        viewModel.onRetry()

        // Assert
        assertEquals(2, failingRepository.observations)
        assertEquals(SAMPLE_IDS, viewModel.shownIds())
    }

    @Test
    fun `retry from error that fails again transitions back to error`() = runTest {
        // Arrange
        val (viewModel, failingRepository) = createViewModelWithError(nextOutcome = Outcome.FAILS)

        // Act
        viewModel.onRetry()

        // Assert
        assertEquals(2, failingRepository.observations)
        assertIs<ChatHistoryScreenState.Error>(viewModel.state.value)
    }

    @Test
    fun `retry when not in error state has no effect`() = runTest {
        // Arrange
        val viewModel = createViewModel()
        val stateBefore = viewModel.state.value

        // Act
        viewModel.onRetry()

        // Assert
        assertEquals(stateBefore, viewModel.state.value)
        assertEquals(1, repository.observations)
    }

    // Search

    @Test
    fun `search shows only the chats that match`() = runTest {
        // Arrange
        val viewModel = createViewModel()

        // Act
        viewModel.onSearchQueryChange("viewmodel")

        // Assert
        val state = assertIs<ChatHistoryScreenState.Loaded>(viewModel.state.value)
        assertEquals("viewmodel", state.searchQuery)
        assertEquals(listOf(VIEW_MODELS.id), state.chats.map { it.id })
    }

    @Test
    fun `search is done by the repository, which finds chats by any of their messages`() = runTest {
        // Arrange - "suspensa" is only in an older message of the ViewModel chat
        val searchingRepository = ControlledChatRepository(
            SAMPLE_CHATS,
            olderMessages = mapOf(VIEW_MODELS.id to listOf("Uma função pode ficar suspensa")),
        )
        val viewModel = createViewModel(chatRepo = searchingRepository)

        // Act
        viewModel.onSearchQueryChange("suspensa")

        // Assert - The coroutines chat matches by its last message, the ViewModel one by an older one
        assertEquals(listOf("suspensa"), searchingRepository.searches.filter { it.isNotBlank() })
        assertEquals(listOf(COROUTINES.id, VIEW_MODELS.id), viewModel.shownIds())
    }

    @Test
    fun `search that matches nothing shows no results instead of the empty history`() = runTest {
        // Arrange
        val viewModel = createViewModel()

        // Act
        viewModel.onSearchQueryChange("elden ring")

        // Assert
        val state = assertIs<ChatHistoryScreenState.Loaded>(viewModel.state.value)
        assertEquals("elden ring", state.searchQuery)
        assertTrue(state.chats.isEmpty())
    }

    @Test
    fun `clearing the search shows every chat again`() = runTest {
        // Arrange
        val viewModel = createViewModel()
        viewModel.onSearchQueryChange("viewmodel")

        // Act
        viewModel.onSearchQueryChange("")

        // Assert
        assertEquals(SAMPLE_IDS, viewModel.shownIds())
    }

    @Test
    fun `the chats of the previous search are kept while the new one is read`() = runTest {
        // Arrange
        val viewModel = createViewModel()
        viewModel.onSearchQueryChange("viewmodel")

        // Act - The next search takes a while
        repository.outcome = Outcome.NEVER_EMITS
        viewModel.onSearchQueryChange("coroutine")

        // Assert - No loading in between: the previous results stay, with their query
        val state = assertIs<ChatHistoryScreenState.Loaded>(viewModel.state.value)
        assertEquals("viewmodel", state.searchQuery)
        assertEquals(listOf(VIEW_MODELS.id), state.chats.map { it.id })
    }

    @Test
    fun `search also finds chats without a title by their last message`() = runTest {
        // Arrange
        val viewModel = createViewModel()

        // Act
        viewModel.onSearchQueryChange("lazycolumn")

        // Assert
        assertEquals(listOf(UNTITLED.id), viewModel.shownIds())
    }

    @Test
    fun `search query is preserved in saved state`() = runTest {
        // Arrange
        val savedStateHandle = SavedStateHandle()
        val viewModel = createViewModel(savedStateHandle)

        // Act
        viewModel.onSearchQueryChange("viewmodel")

        // Assert
        assertEquals("viewmodel", savedStateHandle.get<String>(SEARCH_QUERY_KEY))
    }

    @Test
    fun `viewmodel resumes the search preserved in saved state`() = runTest {
        // Arrange - e.g. the process was killed while the screen was in the background
        val savedStateHandle = SavedStateHandle(mapOf(SEARCH_QUERY_KEY to "lazycolumn"))

        // Act
        val viewModel = createViewModel(savedStateHandle)

        // Assert
        val state = assertIs<ChatHistoryScreenState.Loaded>(viewModel.state.value)
        assertEquals("lazycolumn", state.searchQuery)
        assertEquals(listOf(UNTITLED.id), state.chats.map { it.id })
    }

    @Test
    fun `search when there are no chats has no effect`() = runTest {
        // Arrange
        val savedStateHandle = SavedStateHandle()
        val emptyRepository = ControlledChatRepository(emptyList())
        val viewModel = createViewModel(savedStateHandle, emptyRepository)

        // Act
        viewModel.onSearchQueryChange("coroutine")
        emptyRepository.put(VIEW_MODELS)

        // Assert - The chat that shows up afterwards is not filtered out
        val state = assertIs<ChatHistoryScreenState.Loaded>(viewModel.state.value)
        assertEquals("", state.searchQuery)
        assertEquals(listOf(VIEW_MODELS.id), state.chats.map { it.id })
        assertTrue(savedStateHandle.get<String>(SEARCH_QUERY_KEY).isNullOrEmpty())
    }

    @Test
    fun `search in error state has no effect`() = runTest {
        // Arrange
        val (viewModel, _) = createViewModelWithError(nextOutcome = Outcome.FAILS)
        val stateBefore = viewModel.state.value

        // Act
        viewModel.onSearchQueryChange("coroutine")

        // Assert
        assertEquals(stateBefore, viewModel.state.value)
    }

    // Deleting

    @Test
    fun `deleting a chat hides it without deleting it yet`() = runTest {
        // Arrange
        val viewModel = createViewModel()

        // Act
        viewModel.onDeleteChat(VIEW_MODELS)

        // Assert
        assertEquals(VIEW_MODELS, viewModel.undoableChat.value)
        assertEquals(listOf(COROUTINES.id, UNTITLED.id), viewModel.shownIds())
        assertTrue(repository.deleteRequests.isEmpty())
    }

    @Test
    fun `deleting the only chat transitions to empty`() = runTest {
        // Arrange
        val viewModel = createViewModel(chatRepo = ControlledChatRepository(listOf(COROUTINES)))

        // Act
        viewModel.onDeleteChat(COROUTINES)

        // Assert
        assertEquals(ChatHistoryScreenState.Empty, viewModel.state.value)
    }

    @Test
    fun `deleting a chat keeps the search query`() = runTest {
        // Arrange
        val viewModel = createViewModel()
        viewModel.onSearchQueryChange("o")

        // Act
        viewModel.onDeleteChat(VIEW_MODELS)

        // Assert
        val state = assertIs<ChatHistoryScreenState.Loaded>(viewModel.state.value)
        assertEquals("o", state.searchQuery)
        assertTrue(state.chats.none { it.id == VIEW_MODELS.id })
    }

    @Test
    fun `undoing a deletion shows the chat again in its place`() = runTest {
        // Arrange
        val viewModel = createViewModel()
        viewModel.onDeleteChat(VIEW_MODELS)

        // Act
        viewModel.onUndoDelete(VIEW_MODELS)

        // Assert
        assertNull(viewModel.undoableChat.value)
        assertEquals(SAMPLE_IDS, viewModel.shownIds())
        assertTrue(repository.deleteRequests.isEmpty())
    }

    @Test
    fun `undo expiring deletes the chat and keeps it hidden meanwhile`() = runTest {
        // Arrange
        val viewModel = createViewModel()
        viewModel.onDeleteChat(VIEW_MODELS)

        // Act & Assert - While the repository is deleting it
        viewModel.onUndoExpired(VIEW_MODELS)
        assertNull(viewModel.undoableChat.value)
        assertEquals(listOf(VIEW_MODELS.id), repository.deleteRequests)
        assertEquals(listOf(COROUTINES.id, UNTITLED.id), viewModel.shownIds())

        // Act & Assert - Once it is deleted
        repository.completeDelete()
        assertEquals(listOf(COROUTINES, UNTITLED), repository.savedChats)
        assertEquals(listOf(COROUTINES.id, UNTITLED.id), viewModel.shownIds())
        assertNull(viewModel.deleteFailure.value)
    }

    @Test
    fun `undoing after the deletion became final has no effect`() = runTest {
        // Arrange
        val viewModel = createViewModel()
        viewModel.onDeleteChat(VIEW_MODELS)
        viewModel.onUndoExpired(VIEW_MODELS)

        // Act
        viewModel.onUndoDelete(VIEW_MODELS)

        // Assert
        assertEquals(listOf(COROUTINES.id, UNTITLED.id), viewModel.shownIds())
    }

    @Test
    fun `undo expiring without a deletion to undo has no effect`() = runTest {
        // Arrange
        val viewModel = createViewModel()

        // Act
        viewModel.onUndoExpired(VIEW_MODELS)

        // Assert
        assertTrue(repository.deleteRequests.isEmpty())
        assertEquals(SAMPLE_IDS, viewModel.shownIds())
    }

    @Test
    fun `deleting another chat makes the previous deletion final`() = runTest {
        // Arrange
        val viewModel = createViewModel()
        viewModel.onDeleteChat(COROUTINES)

        // Act
        viewModel.onDeleteChat(VIEW_MODELS)

        // Assert - Only the last one can still be undone
        assertEquals(listOf(COROUTINES.id), repository.deleteRequests)
        assertEquals(VIEW_MODELS, viewModel.undoableChat.value)
        assertEquals(listOf(UNTITLED.id), viewModel.shownIds())
    }

    @Test
    fun `late undo expiry of a previous deletion does not make the current one final`() = runTest {
        // Arrange - The snackbar of the first deletion goes away after the second chat was deleted
        // but before the UI cancelled it
        val viewModel = createViewModel()
        viewModel.onDeleteChat(COROUTINES)
        viewModel.onDeleteChat(VIEW_MODELS)

        // Act
        viewModel.onUndoExpired(COROUTINES)

        // Assert - The second deletion can still be undone
        assertEquals(VIEW_MODELS, viewModel.undoableChat.value)
        assertEquals(listOf(COROUTINES.id), repository.deleteRequests)
        viewModel.onUndoDelete(VIEW_MODELS)
        assertEquals(listOf(VIEW_MODELS.id, UNTITLED.id), viewModel.shownIds())
    }

    @Test
    fun `late undo of a previous deletion does not undo the current one`() = runTest {
        // Arrange
        val viewModel = createViewModel()
        viewModel.onDeleteChat(COROUTINES)
        viewModel.onDeleteChat(VIEW_MODELS)

        // Act
        viewModel.onUndoDelete(COROUTINES)

        // Assert - Neither shows up again: the first is final and the second is still undoable
        assertEquals(VIEW_MODELS, viewModel.undoableChat.value)
        assertEquals(listOf(UNTITLED.id), viewModel.shownIds())
    }

    @Test
    fun `deleting a chat that is being deleted has no effect`() = runTest {
        // Arrange - From now on, the view model's coroutines only run when the scheduler runs them,
        // so the published state does not yet reflect the first request when the second one
        // arrives (e.g. a double tap). The main dispatcher is restored by mainDispatcherRule
        val viewModel = createViewModel()
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        viewModel.onDeleteChat(VIEW_MODELS)
        assertEquals(SAMPLE_IDS, viewModel.shownIds())

        // Act
        viewModel.onDeleteChat(VIEW_MODELS)
        viewModel.onUndoExpired(VIEW_MODELS)
        runCurrent()

        // Assert - Deleted once, since the second request did not make the first one final
        assertEquals(listOf(VIEW_MODELS.id), repository.deleteRequests)
    }

    @Test
    fun `deleting a chat whose deletion was confirmed has no effect`() = runTest {
        // Arrange
        val viewModel = createViewModel()
        viewModel.onDeleteChat(VIEW_MODELS)
        viewModel.onUndoExpired(VIEW_MODELS)

        // Act
        viewModel.onDeleteChat(VIEW_MODELS)

        // Assert
        assertNull(viewModel.undoableChat.value)
        assertEquals(listOf(VIEW_MODELS.id), repository.deleteRequests)
    }

    @Test
    fun `deleting a chat that is not listed has no effect`() = runTest {
        // Arrange
        val viewModel = createViewModel()

        // Act
        viewModel.onDeleteChat(NOT_SAVED)

        // Assert
        assertNull(viewModel.undoableChat.value)
        assertEquals(SAMPLE_IDS, viewModel.shownIds())
    }

    @Test
    fun `deleting a chat when not in loaded state has no effect`() = runTest {
        // Arrange
        val viewModel = createViewModel(
            chatRepo = ControlledChatRepository(SAMPLE_CHATS, outcome = Outcome.NEVER_EMITS)
        )

        // Act
        viewModel.onDeleteChat(VIEW_MODELS)

        // Assert
        assertNull(viewModel.undoableChat.value)
        assertEquals(ChatHistoryScreenState.Loading, viewModel.state.value)
    }

    @Test
    fun `failed deletion shows the chat again and reports it`() = runTest {
        // Arrange
        val viewModel = createViewModel()
        viewModel.onDeleteChat(VIEW_MODELS)
        viewModel.onUndoExpired(VIEW_MODELS)

        // Act
        repository.failDelete(UnrecoverablePersistenceException())

        // Assert - The error instance is not compared, as coroutines may copy it
        assertEquals(SAMPLE_IDS, viewModel.shownIds())
        val failure = viewModel.deleteFailure.value
        assertEquals(VIEW_MODELS, failure?.chat)
        assertIs<UnrecoverablePersistenceException>(failure?.error)
    }

    @Test
    fun `delete failures are reported one at a time in the order they occurred`() = runTest {
        // Arrange
        val viewModel = createViewModel()
        viewModel.onDeleteChat(COROUTINES)
        viewModel.onDeleteChat(VIEW_MODELS)
        viewModel.onUndoExpired(VIEW_MODELS)
        repository.failDelete(UnrecoverablePersistenceException())
        repository.failDelete(UnrecoverablePersistenceException())

        // Act & Assert
        assertEquals(COROUTINES, viewModel.deleteFailure.value?.chat)
        viewModel.onDeleteFailureShown()
        assertEquals(VIEW_MODELS, viewModel.deleteFailure.value?.chat)
        viewModel.onDeleteFailureShown()
        assertNull(viewModel.deleteFailure.value)
    }

    @Test
    fun `deletion completes while the ui is away`() = runTest {
        // Arrange
        val viewModel = ChatHistoryScreenViewModel(repository, SavedStateHandle(), applicationScope)
        val collector = collectStates(viewModel)
        viewModel.onDeleteChat(VIEW_MODELS)
        viewModel.onUndoExpired(VIEW_MODELS)

        // Act - The UI goes away for longer than the stop timeout, and the deletion completes
        collector.cancel()
        advanceTimeBy(STOP_TIMEOUT + 1.milliseconds)
        runCurrent()
        repository.completeDelete()
        collectStates(viewModel)

        // Assert
        assertEquals(listOf(COROUTINES, UNTITLED), repository.savedChats)
        assertEquals(listOf(COROUTINES.id, UNTITLED.id), viewModel.shownIds())
    }

    @Test
    fun `leaving the screen makes the deletion final`() = runTest {
        // Arrange
        val store = ViewModelStore()
        val factory = viewModelFactory {
            initializer { ChatHistoryScreenViewModel(repository, SavedStateHandle(), applicationScope) }
        }
        val viewModel = ViewModelProvider.create(store, factory)[ChatHistoryScreenViewModel::class]
        collectStates(viewModel)
        viewModel.onDeleteChat(VIEW_MODELS)

        // Act - While the snackbar is showing; viewModelScope is cancelled before onCleared
        store.clear()
        repository.completeDelete()

        // Assert
        assertEquals(listOf(VIEW_MODELS.id), repository.deleteRequests)
        assertEquals(listOf(COROUTINES, UNTITLED), repository.savedChats)
    }
}

/**
 * The possible outcomes of observing the chats, in [ControlledChatRepository].
 */
private enum class Outcome { EMITS, FAILS, NEVER_EMITS }

/**
 * A [ChatRepository] implementation whose observation of the chats can be made to fail or
 * to never emit, and whose deletions only complete when told so by tests, in the order they were
 * requested. The chats are listed in the order they are kept: tests give them most recent first.
 * @param outcome The outcome of subsequent observations of [chats] (and of [search], which
 * observes them). It can be changed afterward (e.g. to simulate a recovery).
 * @param olderMessages The text of the messages before the last one of each chat, which [search]
 * also looks in, as a repository that keeps the messages does.
 */
private class ControlledChatRepository(
    initialChats: List<ChatSummary>,
    var outcome: Outcome = Outcome.EMITS,
    private val olderMessages: Map<Long, List<String>> = emptyMap(),
) : ChatRepository {

    /** The queries searched, in the order they were. */
    val searches = mutableListOf<String>()

    override fun search(query: String): Flow<List<ChatSummary>> {
        searches += query
        val trimmed = query.trim()
        return chats.map { list ->
            list.filter { chat ->
                chat.matches(trimmed) ||
                        olderMessages[chat.id].orEmpty().any { it.contains(trimmed, ignoreCase = true) }
            }
        }
    }

    private val saved = MutableStateFlow(initialChats)

    /** Each pending deletion completes with the error to throw, or `null` if it succeeds. */
    private val pendingDeletes = ArrayDeque<CompletableDeferred<PersistenceException?>>()

    /** The chats currently saved. */
    val savedChats: List<ChatSummary>
        get() = saved.value

    /** The number of collectors currently observing the saved chats. */
    val observers: Int
        get() = saved.subscriptionCount.value

    /** How many times the chats started being observed. */
    var observations = 0
        private set

    /** The ids of the chats whose deletion was requested, in the order they were requested. */
    val deleteRequests = mutableListOf<Long>()

    override val chats: Flow<List<ChatSummary>> = flow {
        observations++
        when (outcome) {
            Outcome.EMITS -> emitAll(saved)
            Outcome.FAILS -> throw RecoverablePersistenceException("Simulated failure")
            Outcome.NEVER_EMITS -> awaitCancellation()
        }
    }

    override suspend fun create(firstMessage: String): Long =
        error("Not used by the Chat History screen")

    override suspend fun delete(id: Long) {
        deleteRequests += id
        val completion = CompletableDeferred<PersistenceException?>()
        pendingDeletes.addLast(completion)
        completion.await()?.let { throw it }
        saved.update { chats -> chats.filterNot { it.id == id } }
    }

    /** Saves [chat] as the most recent one, without going through [create]. */
    fun put(chat: ChatSummary) {
        saved.update { listOf(chat) + it }
    }

    /** Completes the oldest pending deletion successfully. */
    fun completeDelete() {
        pendingDeletes.removeFirst().complete(null)
    }

    /** Completes the oldest pending deletion by throwing [error]. */
    fun failDelete(error: PersistenceException) {
        pendingDeletes.removeFirst().complete(error)
    }
}
