package isel.pdm.droidmentor.screens.activechat

import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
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
import isel.pdm.droidmentor.domain.history.ConversationRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.net.URI
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import androidx.core.net.toUri

/** Maximum length of the chat title shown in the top bar, taken from the first message. */
private const val TITLE_MAX_LENGTH = 30

/**
 * ViewModel of the Active Chat screen.
 *
 * Opens the saved chat with the given [initialConversationId], or starts as a new chat when it is
 * `null`: a new chat is only created in [conversationRepository] when the first message is sent.
 * From then on, the messages shown are the ones saved in [messageRepository].
 *
 * The [state] is derived from two sources, like the course example's ViewModels:
 * - What belongs only to this screen (composer, status, edit mode, title), changed by the actions.
 * - The saved messages of the current chat, observed in the repository. Changing the chat
 * cancels the observation of the previous one.
 *
 * The messages are only observed while the [state] is being collected, and for [STOP_TIMEOUT]
 * afterward, so that observation is not restarted on configuration changes.
 *
 * Every reply is asked to [llmService] with the whole saved conversation, since the service
 * is stateless. Replies and other operations run in `viewModelScope`, so they complete even if
 * the screen stops collecting the state for a while (e.g. in the background).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ActiveChatScreenViewModel(
    private val conversationRepository: ConversationRepository,
    private val messageRepository: MessageRepository,
    private val llmService: LlmProviderService,
    initialConversationId: Long? = null,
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

    /** The part of the state that belongs only to this screen, changed by the actions. */
    private data class LocalState(
        val chatTitle: String? = null,
        val inputText: String = "",
        val attachedImage: Uri? = null,
        val status: ChatStatus = ChatStatus.Idle,
        val editing: Editing? = null,
    )

    /**
     * Which chat is observed. Retrying after reading failed produces a new observation of the
     * same chat, distinguished by its [attempt], so that it replaces the failed one.
     *
     * @property conversationId `Id` of the current chat, or `null` while it is a new chat with
     * nothing sent yet.
     */
    private data class Observation(val conversationId: Long? = null, val attempt: Int = 0)

    /** The outcome of reading the messages of the current chat. */
    private sealed interface ObservedMessages {
        data class Loaded(val messages: List<ChatMessage>) : ObservedMessages
        data object Failed : ObservedMessages
    }

    private val _local = MutableStateFlow(LocalState())
    private val _observation = MutableStateFlow(Observation(initialConversationId))
    /** `Id` of the current chat, or `null` while it is a new chat with nothing sent yet. */
    private val currentConversationId: Long?
        get() = _observation.value.conversationId

    init {
        if (initialConversationId != null) loadTitle(initialConversationId)
    }


    private val noMessages = ObservedMessages.Loaded(emptyList())
    /**
     * The messages of the current chat. Whenever the chat changes (or reading is retried), the
     * previous observation is canceled and replaced. Observed only while [state] is.
     */
    private val observedMessages: StateFlow<ObservedMessages> = _observation
        .flatMapLatest { (conversationId, attempt) ->
            if (conversationId == null) flowOf(noMessages)
            else messageRepository.messages(conversationId)
                .map<List<ChatMessage>, ObservedMessages> { ObservedMessages.Loaded(it) }
                .catch { e ->
                    if (e !is PersistenceException) throw e
                    Log.w(logTag, "messages of chat $conversationId cannot be read", e)
                    emit(ObservedMessages.Failed)
                }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(),
            initialValue = noMessages,
        )

    /** What the screen shows, built from the local state and the observed messages. */
    val state: StateFlow<ActiveChatScreenState> =
        combine(_local, observedMessages, ::toScreenState)
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT.inWholeMilliseconds),
                initialValue = ActiveChatScreenState(),
            )

    /**
     * The state as it is right now. Used by the actions instead of [state], whose value is only
     * updated once the combination runs, so that two quick taps (e.g. on send) see each other.
     */
    private val currentState: ActiveChatScreenState
        get() = toScreenState(_local.value, observedMessages.value)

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
            val conversationId = try {
                saveUserMessage(text, image)
            } catch (e: PersistenceException) {
                Log.w(logTag, "send failed: message not saved", e)
                recoverUserInputMessage(text, image)
                return@launch
            }
            requestReply(conversationId)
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
     * are deleted, and the conversation before it is sent again.
     * Ignored while waiting for a reply, or if the message is not a mentor message of this chat.
     * Relies on [state] being collected, which is the case when invoked from the UI.
     */
    fun regenerateMessage(messageId: Long) {
        val conversationId = currentConversationId
        if (conversationId == null) {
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
            try {
                messageRepository.deleteFrom(conversationId, messageId)
            } catch (e: PersistenceException) {
                Log.w(logTag, "regenerateMessage failed: reply not deleted", e)
                updateStateAfterFailure(FailureReason.UNKNOWN, ChatStatus.RetryAction.Regenerate(messageId))
                return@launch
            }
            requestReply(conversationId)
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
                val conversationId = currentConversationId ?: return
                viewModelScope.launch { requestReply(conversationId) }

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
     */
    private fun rewriteFrom(messageId: Long, newText: String) {
        // Editing is only possible in a saved chat, so there is always an id here
        val conversationId = currentConversationId ?: return
        _local.update { it.copy(status = ChatStatus.Waiting) }
        viewModelScope.launch {
            val rewritten = try {
                messageRepository.rewrite(conversationId, messageId, newText)
            } catch (e: PersistenceException) {
                // Stays in edit mode with the text, so the user can send it again
                Log.w(logTag, "rewrite failed", e)
                updateStateAfterFailure(FailureReason.UNKNOWN, ChatStatus.RetryAction.ResendComposer)
                return@launch
            }
            finishEditing()
            if (rewritten) {
                requestReply(conversationId)
            } else {
                Log.w(logTag, "rewrite ignored: $messageId is not a user message of chat $conversationId")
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
        val isNewChat = currentConversationId == null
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
        val conversationId = currentConversationId ?: conversationRepository.create(text).also { openChat(it) }
        messageRepository.add(conversationId, Author.USER, text, image?.toJavaUri())
        return conversationId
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

    /** Makes the chat with the given [conversationId] the current one, which starts observing its messages. */
    private fun openChat(conversationId: Long) {
        _observation.value = Observation(conversationId)
    }

    /**
     * Shows the saved title of the chat with the given [conversationId], read once from
     * [ConversationRepository.chats]. If it cannot be read, or the chat does not exist, the
     * screen just shows no title: the messages are still observed (and their errors shown).
     */
    private fun loadTitle(conversationId: Long) {
        viewModelScope.launch {
            val title = try {
                conversationRepository.chats.first().find { it.id == conversationId }?.title
            } catch (e: PersistenceException) {
                Log.w(logTag, "title of chat $conversationId cannot be read", e)
                return@launch
            }
            if (title == null) {
                Log.d(logTag, "chat $conversationId has no saved title")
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
     * Asks for the mentor's reply to the saved conversation with the given [conversationId], and saves it.
     * Shows [ChatStatus.Waiting] meanwhile, then [ChatStatus.Idle], or [ChatStatus.Failed] if
     * it fails.
     */
    private suspend fun requestReply(conversationId: Long) {
        _local.update { it.copy(status = ChatStatus.Waiting) }
        try {
            fetchAndSaveReply(conversationId)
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
     * Sends the whole saved conversation with the given [conversationId] to the mentor and saves its reply.
     * Reads the conversation once (a snapshot, not a subscription), since the service is stateless.
     *
     * @throws RemoteServiceException If the mentor cannot give a reply.
     * @throws PersistenceException If the conversation cannot be read or the reply cannot be saved.
     */
    private suspend fun fetchAndSaveReply(conversationId: Long) {
        val history = messageRepository.messages(conversationId).first()
        val reply = llmService.generateReply(history)
        messageRepository.add(conversationId, Author.MENTOR, reply)
    }

    /** Shows the error banner: the last operation failed for [reason], and retrying does [retry]. */
    private fun updateStateAfterFailure(reason: FailureReason, retry: ChatStatus.RetryAction) {
        _local.update { it.copy(status = ChatStatus.Failed(reason, retry)) }
    }

    /**
     * The screen state for this [local] state and these [messages]. A failure to read the
     * messages is shown as an error, whatever the local status.
     */
    private fun toScreenState(local: LocalState, messages: ObservedMessages) =
        ActiveChatScreenState(
            chatTitle = local.chatTitle,
            messages = (messages as? ObservedMessages.Loaded)?.messages.orEmpty(),
            inputText = local.inputText,
            attachedImage = local.attachedImage,
            status = if (messages is ObservedMessages.Failed) {
                ChatStatus.Failed(reason = FailureReason.UNKNOWN, retry = ChatStatus.RetryAction.ReloadMessages)
            } else { local.status },
            // TODO: from the ConnectivityObserver (Paulo), combined like the messages
            isOffline = false,
            editingMessageId = local.editing?.messageId,
        )

    companion object {
        /**
         * How long the messages keep being observed after the screen stops collecting the
         * state, so that observation survives configuration changes (e.g. rotation).
         */
        val STOP_TIMEOUT: Duration = 5.seconds

        /**
         * Factory that gives the ViewModel the app's repositories and the mentor service.
         * @param conversationId The saved chat to open, or `null` for a new chat.
         */
        fun factory(dependencies: DependenciesContainer, conversationId: Long? = null) = viewModelFactory {
            initializer {
                ActiveChatScreenViewModel(
                    conversationRepository = dependencies.conversationRepository,
                    messageRepository = dependencies.messageRepository,
                    llmService = dependencies.llmProviderService,
                    initialConversationId = conversationId,
                )
            }
        }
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
