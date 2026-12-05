package isel.pdm.droidmentor.screens.activechat

import android.net.Uri
import android.util.Log
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import isel.pdm.droidmentor.DependenciesContainer
import isel.pdm.droidmentor.buildLogTag
import isel.pdm.droidmentor.domain.PersistenceException
import isel.pdm.droidmentor.domain.chat.Author
import isel.pdm.droidmentor.domain.chat.ChatMessage
import isel.pdm.droidmentor.domain.chat.FailureReason
import isel.pdm.droidmentor.domain.chat.InvalidApiKeyException
import isel.pdm.droidmentor.domain.chat.LlmProviderService
import isel.pdm.droidmentor.domain.chat.MessageRepository
import isel.pdm.droidmentor.domain.chat.NoConnectivityException
import isel.pdm.droidmentor.domain.chat.RateLimitedException
import isel.pdm.droidmentor.domain.chat.RemoteServiceException
import isel.pdm.droidmentor.domain.chat.RequestTimeoutException
import isel.pdm.droidmentor.domain.chat.ServiceUnavailableException
import isel.pdm.droidmentor.domain.chat.UnexpectedServiceException
import isel.pdm.droidmentor.domain.connectivity.ConnectivityObserver
import isel.pdm.droidmentor.domain.history.ChatRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.net.URI
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import androidx.core.net.toUri

/** Maximum length of the chat title shown in the top bar, taken from the first message. */
private const val TITLE_MAX_LENGTH = 30

/**
 * ViewModel of the Active Chat screen.
 *
 * Opens the saved chat with the given [initialChatId], or starts as a new chat when it is
 * `null`: a new chat is only created in [chatRepository] when the first message is sent.
 * From then on, the messages shown are the ones saved in [messageRepository].
 *
 * The [state] is derived from three sources, like the course example's ViewModels:
 * - What belongs only to this screen (composer, status, edit mode, title), changed by the actions.
 * - The saved messages of the current chat, observed in the repository. Changing the chat
 * cancels the observation of the previous one.
 * - Whether the device is online, observed in [connectivityObserver].
 *
 * The messages and the connectivity are only observed while the [state] is being collected, and
 * for [STOP_TIMEOUT] afterward, so that observation is not restarted on configuration changes.
 *
 * Every reply is asked to [llmService] with the whole saved chat, since the service
 * is stateless. The connectivity is checked right before, and nothing is asked offline.
 * Replies and other operations run in `viewModelScope`, so they complete even if
 * the screen stops collecting the state for a while (e.g. in the background).
 *
 * A new reply arrives whole, but is shown a few characters at a time (see [revealedLengths]).
 * Only the display is gradual: the reply is saved whole as soon as it arrives.
 *
 * The photo the camera app is taking is kept in [savedState], so it is still attached if the
 * system kills the app while the camera is open (see [onCameraOpened]).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ActiveChatScreenViewModel(
    private val chatRepository: ChatRepository,
    private val messageRepository: MessageRepository,
    private val llmService: LlmProviderService,
    private val connectivityObserver: ConnectivityObserver,
    private val savedState: SavedStateHandle,
    initialChatId: Long? = null,
) : ViewModel() {

    private val logTag = buildLogTag(this::class.java.simpleName)
    init {
        Log.v(logTag, "init on ${hashCode()}")
    }
    /** ViewModel life confirmation */
    override fun onCleared() {
        Log.v(logTag, "onCleared() on ${hashCode()}")
    }

    /** The user message being edited, and what was in the composer before editing started. */
    private data class Editing(
        val messageId: Long,
        val draftText: String,
        val draftImage: Uri?,
    )

    /**
     * The reply being shown gradually: only the first [visibleLength] characters of the
     * message with the given [messageId] are shown.
     */
    private data class Revealing(val messageId: Long, val visibleLength: Int)

    /** The part of the state that belongs only to this screen, changed by the actions. */
    private data class LocalState(
        val chatTitle: String? = null,
        val inputText: String = "",
        val attachedImage: Uri? = null,
        val status: ChatStatus = ChatStatus.Idle,
        val editing: Editing? = null,
        val revealing: Revealing? = null,
    )

    /**
     * Which chat is observed. Retrying after reading failed produces a new observation of the
     * same chat, distinguished by its [attempt], so that it replaces the failed one.
     *
     * @property chatId `Id` of the current chat, or `null` while it is a new chat with
     * nothing sent yet.
     */
    private data class Observation(val chatId: Long? = null, val attempt: Int = 0)

    /** The outcome of reading the messages of the current chat. */
    private sealed interface ObservedMessages {
        /**
         * A saved chat was opened and its messages have not been read yet. Only the initial
         * value: changing chat or retrying keeps the previous value until the new one arrives.
         */
        data object Loading : ObservedMessages
        data class Loaded(val messages: List<ChatMessage>) : ObservedMessages
        data object Failed : ObservedMessages
    }

    /** A reply of the mentor, saved as the message with the given [messageId]. */
    private data class SavedReply(val messageId: Long, val text: String)

    private val _local = MutableStateFlow(LocalState())
    private val _observation = MutableStateFlow(Observation(initialChatId))
    /** `Id` of the current chat, or `null` while it is a new chat with nothing sent yet. */
    private val currentChatId: Long?
        get() = _observation.value.chatId

    init {
        if (initialChatId != null) loadTitle(initialChatId)
    }

    private val noMessages = ObservedMessages.Loaded(emptyList())

    /**
     * The messages of the current chat. Whenever the chat changes (or reading is retried), the
     * previous observation is canceled and replaced. Observed only while [state] is.
     */
    private val observedMessages: StateFlow<ObservedMessages> = _observation
        .flatMapLatest { (chatId, attempt) ->
            if (chatId == null) flowOf(noMessages)
            else messageRepository.messages(chatId)
                .map<List<ChatMessage>, ObservedMessages> { ObservedMessages.Loaded(it) }
                .catch { e ->
                    if (e !is PersistenceException) throw e
                    Log.w(logTag, "messages of chat $chatId cannot be read", e)
                    emit(ObservedMessages.Failed)
                }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(),
            // A new chat has nothing to read; a saved one is loading until its messages arrive
            initialValue = if (initialChatId == null) noMessages else ObservedMessages.Loading,
        )

    /**
     * Whether the device is online, as last observed. Observed only while [state] is. Starts as
     * online, so the screen doesn't flash the offline banner before the first observation;
     * every request checks it again anyway (see [isOnlineNow]).
     */
    private val isOnline: StateFlow<Boolean> = connectivityObserver.isOnline
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(),
            initialValue = true,
        )

    /**
     * The ongoing reveal of the newest reply, if any (see [startReveal]).
     * A new reply, or [finishReveal], cancels it.
     */
    private var revealJob: Job? = null

    /** What the screen shows, built from the local state, the observed messages and the connectivity. */
    val state: StateFlow<ActiveChatScreenState> =
        combine(_local, observedMessages, isOnline, ::toScreenState)
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT.inWholeMilliseconds),
                initialValue = ActiveChatScreenState(isLoadingMessages = initialChatId != null),
            )

    /**
     * The state as it is right now. Used by the actions instead of [state], whose value is only
     * updated once the combination runs, so that two quick taps (e.g. on send) see each other.
     */
    private val currentState: ActiveChatScreenState
        get() = toScreenState(_local.value, observedMessages.value, isOnline.value)

    /**
     * Sets the text typed in the composer to [text].
     * Allowed while waiting for the mentor's reply, so the user can write the next message;
     * only [send] waits for the reply.
     */
    fun updateInput(text: String) { _local.update { it.copy(inputText = text) } }

    /**
     * Attaches the image at [uri] to the message being written, replacing any previous one.
     * Allowed while waiting for the mentor's reply; the image stays in the composer until sent.
     *
     * In a later phase the file is copied to app storage before being kept.
     */
    fun attachImage(uri: Uri) { _local.update { it.copy(attachedImage = uri) } }

    /**
     * Remembers [target] as the file the camera app is writing the photo to, until
     * [onPhotoTaken]. Survives the system killing the app meanwhile.
     */
    fun onCameraOpened(target: Uri) { savedState[PENDING_PHOTO] = target }

    /**
     * Attaches the photo given to [onCameraOpened] if the camera app [saved] it, and forgets it
     * either way. Ignored if no photo is pending.
     */
    fun onPhotoTaken(saved: Boolean) {
        val photo = savedState.remove<Uri>(PENDING_PHOTO)
        if (photo == null) {
            Log.d(logTag, "onPhotoTaken ignored: no photo pending")
            return
        }
        if (saved) attachImage(photo)
    }

    /** Removes the attached image. Ignored if there is none. */
    fun removeAttachedImage() {
        if (_local.value.attachedImage == null) {
            Log.d(logTag, "removeAttachedImage ignored: no image attached")
            return
        }
        _local.update { it.copy(attachedImage = null) }
    }

    /**
     * Sends what is in the composer and asks for the mentor's reply.
     *
     * While editing, the edited message is rewritten instead (see [rewriteFrom]). Otherwise, the
     * text and the attached image are saved as a new user message; the first message of a new
     * chat creates the chat and gives it its title.
     *
     * The composer is cleared at once. If the message cannot be saved, it is put back so the
     * user doesn't lose it. Ignored when [ActiveChatScreenState.canSend] is false.
     */
    fun send() {
        val current = currentState
        if (!current.canSend) {
            Log.d(logTag, "send ignored: cannot send in the current state")
            return
        }
        val text = current.inputText.trim()
        val messageId = current.editingMessageId
        if (messageId != null) {
            rewriteFrom(messageId, text)
            return
        }
        val image = current.attachedImage
        configLocalStateForSend(text)
        viewModelScope.launch {
            val chatId = try {
                saveUserMessage(text, image)
            } catch (e: PersistenceException) {
                Log.w(logTag, "send failed: message not saved", e)
                recoverUserInputMessage(text, image)
                return@launch
            }
            requestReply(chatId)
        }
    }

    /**
     * Starts editing the user message with the given [messageId]: its text and image go to the
     * composer, and sending replaces it and everything after it.
     * Ignored while waiting for a reply, or if the message is not a user message of this chat.
     * Relies on [state] being collected, which is the case when invoked from the UI.
     */
    fun startEditing(messageId: Long) {
        val current = currentState
        if (current.status is ChatStatus.Waiting) {
            Log.d(logTag, "startEditing ignored: waiting for a reply")
            return
        }
        val message = current.messages.find { it.id == messageId }
        if (message == null || message.author != Author.USER) {
            Log.d(logTag, "startEditing ignored: $messageId is not a user message of this chat")
            return
        }
        // Editing another message keeps the draft from before the first edit
        val draft = _local.value.editing ?: Editing(
            messageId = messageId,
            draftText = current.inputText,
            draftImage = current.attachedImage,
        )
        _local.update {
            it.copy(
                editing = draft.copy(messageId = messageId),
                inputText = message.text,
                attachedImage = message.imageUri?.toAndroidUri(),
            )
        }
    }

    /** Leaves edit mode and gives back what was in the composer before. Ignored if not editing. */
    fun cancelEditing() {
        val editing = _local.value.editing
        if (editing == null) {
            Log.d(logTag, "cancelEditing ignored: not editing")
            return
        }
        _local.update {
            it.copy(editing = null, inputText = editing.draftText, attachedImage = editing.draftImage)
        }
    }

    /**
     * Asks again for the mentor reply with the given [messageId]: it and every message after it
     * are deleted, and the chat before it is sent again.
     * Offline, nothing is deleted and [FailureReason.NO_CONNECTION] is shown, so the reply is
     * not lost without a new one to replace it.
     * Ignored while waiting for a reply, or if the message is not a mentor message of this chat.
     * Relies on [state] being collected, which is the case when invoked from the UI.
     */
    fun regenerateMessage(messageId: Long) {
        val chatId = currentChatId
        if (chatId == null) {
            Log.d(logTag, "regenerateMessage ignored: new chat, nothing saved yet")
            return
        }
        val current = currentState
        if (current.status is ChatStatus.Waiting) {
            Log.d(logTag, "regenerateMessage ignored: waiting for a reply")
            return
        }
        val message = current.messages.find { it.id == messageId }
        if (message?.author != Author.MENTOR) {
            Log.d(logTag, "regenerateMessage ignored: $messageId is not a mentor message of this chat")
            return
        }
        _local.update { it.copy(status = ChatStatus.Waiting) }
        viewModelScope.launch {
            if (!isOnlineNow()) {
                Log.d(logTag, "regenerateMessage failed: offline, nothing deleted")
                updateStateAfterFailure(FailureReason.NO_CONNECTION, ChatStatus.RetryAction.Regenerate(messageId))
                return@launch
            }
            try {
                messageRepository.deleteFrom(chatId, messageId)
            } catch (e: PersistenceException) {
                Log.w(logTag, "regenerateMessage failed: reply not deleted", e)
                updateStateAfterFailure(FailureReason.UNKNOWN, ChatStatus.RetryAction.Regenerate(messageId))
                return@launch
            }
            requestReply(chatId)
        }
    }

    /**
     * Repeats what failed:
     * - If reading the messages failed, reads them again.
     * - If the reply failed, asks for it again (the user message is already saved).
     * - If saving the message failed, sends the composer again.
     * - If deleting the reply to regenerate failed, regenerates it again.
     * Ignored if there is no error.
     */
    fun retry() {
        val status = currentState.status
        if (status !is ChatStatus.Failed) {
            Log.d(logTag, "retry ignored: no error to retry")
            return
        }
        when(val action = status.retry) {
            ChatStatus.RetryAction.ReloadMessages -> {
                _observation.update { it.copy(attempt = it.attempt + 1) }
            }
            ChatStatus.RetryAction.ResendComposer -> {
                _local.update { it.copy(status = ChatStatus.Idle) }
                send()
            }
            ChatStatus.RetryAction.RequestReply -> {
                val chatId = currentChatId ?: return
                viewModelScope.launch { requestReply(chatId) }

            }
            is ChatStatus.RetryAction.Regenerate -> {
                _local.update { it.copy(status = ChatStatus.Idle) }
                regenerateMessage(action.messageId)
            }
        }
    }

    /** Hides the error banner and returns to [ChatStatus.Idle]. Ignored if there is no error. */
    fun dismissError() {
        if (_local.value.status !is ChatStatus.Failed) {
            Log.d(logTag, "dismissError ignored: no error to dismiss")
            return
        }
        _local.update { it.copy(status = ChatStatus.Idle) }
    }

    //-----------------------------------------------------------------------------------------------------------------------//
    //-------------------------------------------------- SUPPORT FUNCTIONS --------------------------------------------------//
    //-----------------------------------------------------------------------------------------------------------------------//


    //------------------------------------------ Send() ------------------------------------------//
    /**
     * Rewrites the chat from the user message with the given [messageId]: its text becomes
     * [newText], every message after it is deleted, and the mentor is asked to reply again.
     * The message keeps its image (see [MessageRepository.rewrite]).
     * Offline, nothing is rewritten (the messages after it would be lost without new replies):
     * it stays in edit mode and [FailureReason.NO_CONNECTION] is shown.
     */
    private fun rewriteFrom(messageId: Long, newText: String) {
        // Editing is only possible in a saved chat, so there is always an id here
        val chatId = currentChatId ?: return
        _local.update { it.copy(status = ChatStatus.Waiting) }
        viewModelScope.launch {
            if (!isOnlineNow()) {
                Log.d(logTag, "rewrite failed: offline, nothing rewritten")
                updateStateAfterFailure(FailureReason.NO_CONNECTION, ChatStatus.RetryAction.ResendComposer)
                return@launch
            }
            val rewritten = try {
                messageRepository.rewrite(chatId, messageId, newText)
            } catch (e: PersistenceException) {
                // Stays in edit mode with the text, so the user can send it again
                Log.w(logTag, "rewrite failed", e)
                updateStateAfterFailure(FailureReason.UNKNOWN, ChatStatus.RetryAction.ResendComposer)
                return@launch
            }
            finishEditing()
            if (rewritten) {
                requestReply(chatId)
            } else {
                Log.w(logTag, "rewrite ignored: $messageId is not a user message of chat $chatId")
                _local.update { it.copy(status = ChatStatus.Idle) }
            }
        }
    }

    /** Leaves edit mode once the edited message was saved: the composer is emptied and the draft from before editing is discarded. */
    private fun finishEditing() {
        _local.update { it.copy(editing = null, inputText = "", attachedImage = null) }
    }

    /**
     * Clears the composer and waits for the reply. A new chat takes its title from [text]; a
     * saved chat keeps its own, even if it has not been loaded yet.
     */
    private fun configLocalStateForSend(text: String) {
        val isNewChat = currentChatId == null
        _local.update {
            it.copy(
                inputText = "",
                attachedImage = null,
                status = ChatStatus.Waiting,
                chatTitle = if (isNewChat) it.chatTitle ?: defineTitleFrom(text) else it.chatTitle,
            )
        }
    }

    /**
     * Saves [text] and [image] as a user message, creating the chat first if it is new.
     * @return The id of the chat.
     * @throws PersistenceException If the chat or the message cannot be saved.
     */
    private suspend fun saveUserMessage(text: String, image: Uri?): Long {
        val chatId = currentChatId ?: chatRepository.create(text).also { openChat(it) }
        messageRepository.add(chatId, Author.USER, text, image?.toJavaUri())
        return chatId
    }

    /** Puts the unsaved message back in the composer, so the user doesn't lose it, and shows the error. */
    private fun recoverUserInputMessage(text: String, image: Uri?) {
        _local.update {
            it.copy(
                inputText = text,
                attachedImage = image,
                status = ChatStatus.Failed(
                    FailureReason.UNKNOWN,
                    ChatStatus.RetryAction.ResendComposer,
                ),
            )
        }
    }

    /** Makes the chat with the given [chatId] the current one, which starts observing its messages. */
    private fun openChat(chatId: Long) {
        _observation.value = Observation(chatId)
    }

    /**
     * Shows the saved title of the chat with the given [chatId], read once from
     * [ChatRepository.chats]. If it cannot be read, or the chat does not exist, the
     * screen just shows no title: the messages are still observed (and their errors shown).
     */
    private fun loadTitle(chatId: Long) {
        viewModelScope.launch {
            val title = try {
                chatRepository.chats.first().find { it.id == chatId }?.title
            } catch (e: PersistenceException) {
                Log.w(logTag, "title of chat $chatId cannot be read", e)
                return@launch
            }
            if (title == null) {
                Log.d(logTag, "chat $chatId has no saved title")
                return@launch
            }
            _local.update { it.copy(chatTitle = title) }
        }
    }

    /** The title of a new chat, from its first message, or `null` if it has no text (image only). */
    private fun defineTitleFrom(text: String): String? =
        text.takeIf { it.isNotEmpty() }?.take(TITLE_MAX_LENGTH)

    //------------------------------------------------–-------------------------------------------//

    /**
     * Asks for the mentor's reply to the saved chat with the given [chatId], saves it and starts
     * showing it gradually. Shows [ChatStatus.Waiting] meanwhile, then [ChatStatus.Idle], or
     * [ChatStatus.Failed] if it fails.
     *
     * The connectivity is checked first: offline, nothing is asked and
     * [FailureReason.NO_CONNECTION] is shown, with a retry that asks again.
     */
    private suspend fun requestReply(chatId: Long) {
        // A new reply replaces the one being revealed, which is then shown whole
        finishReveal()
        _local.update { it.copy(status = ChatStatus.Waiting) }
        if (!isOnlineNow()) {
            Log.d(logTag, "reply not asked: offline")
            updateStateAfterFailure(FailureReason.NO_CONNECTION, ChatStatus.RetryAction.RequestReply)
            return
        }
        try {
            val reply = fetchAndSaveReply(chatId)
            startReveal(reply)
            _local.update { it.copy(status = ChatStatus.Idle) }
        } catch (e: RemoteServiceException) {
            Log.w(logTag, "reply failed", e)
            updateStateAfterFailure(e.toFailureReason(), ChatStatus.RetryAction.RequestReply)
        } catch (e: PersistenceException) {
            Log.w(logTag, "reply failed: storage error", e)
            updateStateAfterFailure(FailureReason.UNKNOWN, ChatStatus.RetryAction.RequestReply)
        }
    }

    /**
     * Sends the whole saved chat with the given [chatId] to the mentor and saves its reply.
     * Reads the chat once (a snapshot, not a subscription), since the service is stateless.
     *
     * @return The saved reply.
     * @throws RemoteServiceException If the mentor cannot give a reply.
     * @throws PersistenceException If the chat cannot be read or the reply cannot be saved.
     */
    private suspend fun fetchAndSaveReply(chatId: Long): SavedReply {
        val history = messageRepository.messages(chatId).first()
        val reply = llmService.generateReply(history)
        val messageId = messageRepository.add(chatId, Author.MENTOR, reply)
        return SavedReply(messageId, reply)
    }

    /** Whether the device is online right now, asked to [connectivityObserver] before each request. */
    private suspend fun isOnlineNow(): Boolean = connectivityObserver.isOnline.first()

    //-------------------------------- Mentor Message Slow Reveal --------------------------------//

    /**
     * Starts showing the [reply] gradually, as the lengths of [revealedLengths] are emitted.
     * It starts hidden, so the whole text is never shown before the reveal.
     */
    private fun startReveal(reply: SavedReply) {
        revealJob?.cancel()
        _local.update { it.copy(revealing = Revealing(reply.messageId, visibleLength = 0)) }
        revealJob = viewModelScope.launch {
            revealedLengths(reply.text.length).collect { length ->
                _local.update { it.copy(revealing = Revealing(reply.messageId, length)) }
            }
            _local.update { it.copy(revealing = null) }
        }
    }

    /** These messages with only the visible part of the one being [revealing], if any. */
    private fun List<ChatMessage>.revealedBy(revealing: Revealing?): List<ChatMessage> =
        if (revealing == null) this
        else map {
            if (it.id == revealing.messageId) it.copy(text = it.text.take(revealing.visibleLength))
            else it
        }

    /** Stops the reveal in progress, if any, and shows the reply whole. */
    private fun finishReveal() {
        revealJob?.cancel()
        revealJob = null
        _local.update { it.copy(revealing = null) }
    }

    //------------------------------------------------–-------------------------------------------//

    /** Shows the error banner: the last operation failed for [reason], and retrying does [retry]. */
    private fun updateStateAfterFailure(reason: FailureReason, retry: ChatStatus.RetryAction) {
        _local.update { it.copy(status = ChatStatus.Failed(reason, retry)) }
    }

    /**
     * The screen state for this [local] state, these [messages] and the connectivity
     * ([online]). A failure to read the messages is shown as an error, whatever the local
     * status. The reply being revealed shows only its visible part.
     */
    private fun toScreenState(local: LocalState, messages: ObservedMessages, online: Boolean) =
        ActiveChatScreenState(
            chatTitle = local.chatTitle,
            messages = (messages as? ObservedMessages.Loaded)?.messages.orEmpty().revealedBy(local.revealing),
            inputText = local.inputText,
            attachedImage = local.attachedImage,
            status = if (messages is ObservedMessages.Failed) {
                ChatStatus.Failed(reason = FailureReason.UNKNOWN, retry = ChatStatus.RetryAction.ReloadMessages)
            } else { local.status },
            isOffline = !online,
            editingMessageId = local.editing?.messageId,
            isLoadingMessages = messages is ObservedMessages.Loading,
        )

    companion object {
        /**
         * How long the messages keep being observed after the screen stops collecting the
         * state, so that observation survives configuration changes (e.g. rotation).
         */
        val STOP_TIMEOUT: Duration = 5.seconds

        /** Time between two steps of the reveal of a new reply. */
        val REVEAL_STEP: Duration = 30.milliseconds

        /**
         * Longest a reply takes to be revealed: a longer reply shows more characters per step,
         * so the user never waits long for text that has already arrived.
         */
        val REVEAL_MAX_DURATION: Duration = 3.seconds

        /** Fewest characters shown per step, so short replies are not revealed too slowly. */
        const val REVEAL_MIN_CHARS_PER_STEP = 2

        /** Key of the pending camera photo in the [SavedStateHandle]. */
        private const val PENDING_PHOTO = "pendingPhoto"

        /**
         * Factory that gives the ViewModel the app's repositories, the mentor service, the
         * connectivity observer and its saved state.
         * @param chatId The saved chat to open, or `null` for a new chat.
         */
        fun factory(dependencies: DependenciesContainer, chatId: Long? = null) = viewModelFactory {
            initializer {
                ActiveChatScreenViewModel(
                    chatRepository = dependencies.chatRepository,
                    messageRepository = dependencies.messageRepository,
                    llmService = dependencies.llmProviderService,
                    connectivityObserver = dependencies.connectivityObserver,
                    savedState = createSavedStateHandle(),
                    initialChatId = chatId,
                )
            }
        }
    }
}

/**
 * How many characters of a reply with the given [length] are visible at each step of its
 * reveal, one step every [ActiveChatScreenViewModel.REVEAL_STEP], ending with the whole reply.
 * Takes at most [ActiveChatScreenViewModel.REVEAL_MAX_DURATION].
 */
internal fun revealedLengths(length: Int): Flow<Int> = flow {
    val maxSteps = (ActiveChatScreenViewModel.REVEAL_MAX_DURATION / ActiveChatScreenViewModel.REVEAL_STEP).toInt()
    val charsPerStep = maxOf(ActiveChatScreenViewModel.REVEAL_MIN_CHARS_PER_STEP, (length + maxSteps - 1) / maxSteps)
    var visible = 0
    while (visible < length) {
        visible = minOf(length, visible + charsPerStep)
        emit(visible)
        if (visible < length) delay(ActiveChatScreenViewModel.REVEAL_STEP)
    }
}

/** This Android Uri as the java.net.URI used by the domain. */
private fun Uri.toJavaUri(): URI = URI.create(toString())

/** This domain java.net.URI as the Android Uri used by the screen. */
private fun URI.toAndroidUri(): Uri = toString().toUri()

/** The reason shown to the user for this service failure. */
private fun RemoteServiceException.toFailureReason(): FailureReason =
    when (this) {
        is InvalidApiKeyException -> FailureReason.INVALID_KEY
        is RateLimitedException -> FailureReason.RATE_LIMITED
        is ServiceUnavailableException, is RequestTimeoutException -> FailureReason.SERVER_ERROR
        is NoConnectivityException -> FailureReason.NO_CONNECTION
        is UnexpectedServiceException -> FailureReason.UNKNOWN
    }