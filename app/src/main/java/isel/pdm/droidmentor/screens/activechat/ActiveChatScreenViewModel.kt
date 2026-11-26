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

/** Maximum length of the chat title shown in the top bar, taken from the first message. */
private const val TITLE_MAX_LENGTH = 30

/** What the conversation is doing. Mutually exclusive, like PuzzleScreenState in the course example. */
sealed class ChatStatus {
    /** Nothing pending: the user can send a message. */
    data object Idle : ChatStatus()

    /** A message was sent and the mentor's reply is pending. */
    data object Waiting : ChatStatus()

    /** The last request failed for [reason]. */
    data class Failed(val reason: FailureReason) : ChatStatus()
}

/**
 * Everything the Active Chat screen displays, held by ActiveChatScreenViewModel.
 *
 * [status] says what the conversation is doing, and only one of those can happen at a time
 * (idle, waiting for a reply, or failed). [isOffline] is kept apart because it is independent
 * of the status: the network can drop in any of them.
 *
 * @property chatTitle Title of the current chat, shown in the top bar. `null` means a new chat
 * without a title; the screen then shows a "New chat" string.
 * @property messages Messages of the chat, in the order they are displayed.
 * @property inputText Text currently typed in the composer.
 * @property attachedImage Image attached in the composer and not yet sent, or `null` if there is none.
 * @property status What the conversation is doing: idle, waiting for the mentor's reply, or failed.
 * @property isOffline `true` when there is no network connection. Independent of [status]:
 * the network can drop in any status.
 * @property editingMessageId Id of the user message being edited. Messages after it will be
 * replaced when the edit is sent. `null` = not editing. While editing, [inputText] and
 * [attachedImage] hold the edited message's text and image.
 */
data class ActiveChatScreenState(
    val chatTitle: String? = null,
    val messages: List<ChatMessage> = emptyList(),
    val inputText: String = "",
    val attachedImage: Uri? = null,
    val status: ChatStatus = ChatStatus.Idle,
    val isOffline: Boolean = false,
    val editingMessageId: Long? = null,
) {
    /** `true` while the user is editing one of their messages (see [editingMessageId]). */
    val isEditing: Boolean
        get() = editingMessageId != null

    /**
     * Whether the user can send right now: the conversation is idle, the device is online,
     * and there is some text or an attached image to send.
     * The same rule applies when sending an edited message.
     */
    val canSend: Boolean
        get() = status is ChatStatus.Idle && !isOffline && (inputText.isNotBlank() || attachedImage != null)
}

/**
 * ViewModel of the Active Chat screen.
 *
 * Starts as a new chat: the chat is only created in [conversationRepository] when the first
 * message is sent. From then on, the messages shown are the ones saved in [messageRepository].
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
) : ViewModel() {

    private val logTag = buildLogTag(this::class.java.simpleName)

    init {
        Log.v(logTag, "init on ${hashCode()}")
    }

    /** ViewModel life confirmation */
    override fun onCleared() {
        super.onCleared()
        Log.v(logTag, "onCleared() on ${hashCode()}")
    }

    /** The part of the state that belongs only to this screen, changed by the actions. */
    private data class LocalState(
        val chatTitle: String? = null,
        val inputText: String = "",
        val attachedImage: Uri? = null,
        val status: ChatStatus = ChatStatus.Idle,
        val editingMessageId: Long? = null,
    )

    /** The outcome of reading the messages of the current chat. */
    private sealed interface MessagesRead {
        data class Read(val messages: List<ChatMessage>) : MessagesRead
        data object Failed : MessagesRead
    }

    /**
     * Which chat is observed. Retrying after reading failed produces a new observation of the
     * same chat, distinguished by its [attempt], so that it replaces the failed one.
     *
     * @property conversationId Id of the current chat, or `null` while it is a new chat with
     * nothing sent yet.
     */
    private data class Observation(val conversationId: Long? = null, val attempt: Int = 0)

    private val _local = MutableStateFlow(LocalState())

    private val _observation = MutableStateFlow(Observation())

    /** Id of the current chat, or `null` while it is a new chat with nothing sent yet. */
    private val conversationId: Long?
        get() = _observation.value.conversationId

    /**
     * The messages of the current chat. Whenever the chat changes (or reading is retried), the
     * previous observation is cancelled and replaced. Observed only while [state] is.
     */
    private val messagesRead: StateFlow<MessagesRead> = _observation
        .flatMapLatest { (id, _) ->
            if (id == null) flowOf(MessagesRead.Read(emptyList()))
            else messageRepository.messages(id)
                .map<List<ChatMessage>, MessagesRead> { MessagesRead.Read(it) }
                .catch { e ->
                    if (e !is PersistenceException) throw e
                    Log.w(logTag, "messages of chat $id cannot be read", e)
                    emit(MessagesRead.Failed)
                }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(),
            initialValue = MessagesRead.Read(emptyList()),
        )

    /** What the screen shows, built from the local state and the saved messages. */
    val state: StateFlow<ActiveChatScreenState> =
        combine(_local, messagesRead, ::toScreenState)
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
        get() = toScreenState(_local.value, messagesRead.value)

    /**
     * `true` when the last failure happened while asking for the mentor's reply, so the user
     * message is already saved and [retry] only asks again. `false` when it happened while
     * saving the user message, which was put back in the composer.
     */
    private var replyFailed = false

    /** What was in the composer before editing started, given back by [cancelEditing]. */
    private var draftBeforeEditing: Pair<String, Uri?> = "" to null

    /**
     * Sets the text typed in the composer to [text].
     * Allowed while waiting for the mentor's reply, so the user can write the next message;
     * only [send] waits for the reply.
     */
    fun updateInput(text: String) {
        _local.update { it.copy(inputText = text) }
    }

    /**
     * Attaches the image at [uri] to the message being written, replacing any previous one.
     * Allowed while waiting for the mentor's reply; the image stays in the composer until sent.
     *
     * In a later phase the file is copied to app storage before being kept.
     */
    fun attachImage(uri: Uri) {
        _local.update { it.copy(attachedImage = uri) }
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
     * While editing, the edited message is rewritten instead (see [rewriteFrom]). Otherwise the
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
        val editingId = current.editingMessageId
        if (editingId != null) {
            rewriteFrom(editingId, current.inputText.trim())
            return
        }

        val text = current.inputText.trim()
        val image = current.attachedImage
        _local.update {
            it.copy(
                inputText = "",
                attachedImage = null,
                status = ChatStatus.Waiting,
                chatTitle = it.chatTitle ?: text.takeIf { t -> t.isNotEmpty() }?.take(TITLE_MAX_LENGTH),
            )
        }
        viewModelScope.launch {
            val id = try {
                val id = conversationId ?: conversationRepository.create(text).also { openChat(it) }
                messageRepository.add(id, Author.USER, text, image?.let { URI.create(it.toString()) })
                id
            } catch (e: PersistenceException) {
                Log.w(logTag, "send failed: message not saved", e)
                replyFailed = false
                _local.update {
                    it.copy(
                        inputText = text,
                        attachedImage = image,
                        status = ChatStatus.Failed(FailureReason.UNKNOWN),
                    )
                }
                return@launch
            }
            requestReply(id)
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
        if (!current.isEditing) draftBeforeEditing = current.inputText to current.attachedImage
        _local.update {
            it.copy(
                editingMessageId = messageId,
                inputText = message.text,
                attachedImage = message.imageUri?.let { uri -> Uri.parse(uri.toString()) },
            )
        }
    }

    /** Leaves edit mode and gives back what was in the composer before. Ignored if not editing. */
    fun cancelEditing() {
        if (_local.value.editingMessageId == null) {
            Log.d(logTag, "cancelEditing ignored: not editing")
            return
        }
        val (text, image) = draftBeforeEditing
        draftBeforeEditing = "" to null
        _local.update { it.copy(editingMessageId = null, inputText = text, attachedImage = image) }
    }

    /**
     * Asks again for the mentor reply with the given [messageId]: it and every message after it
     * are deleted, and the conversation before it is sent again.
     * Ignored while waiting for a reply, or if the message is not a mentor message of this chat.
     * Relies on [state] being collected, which is the case when invoked from the UI.
     */
    fun regenerateMessage(messageId: Long) {
        val id = conversationId
        val current = currentState
        val message = current.messages.find { it.id == messageId }
        if (id == null || current.status is ChatStatus.Waiting || message?.author != Author.MENTOR) {
            Log.d(logTag, "regenerateMessage ignored: cannot regenerate $messageId now")
            return
        }
        _local.update { it.copy(status = ChatStatus.Waiting) }
        viewModelScope.launch {
            try {
                messageRepository.deleteFrom(id, messageId)
            } catch (e: PersistenceException) {
                Log.w(logTag, "regenerateMessage failed: reply not deleted", e)
                replyFailed = false
                _local.update { it.copy(status = ChatStatus.Failed(FailureReason.UNKNOWN)) }
                return@launch
            }
            requestReply(id)
        }
    }

    /**
     * Repeats what failed:
     * - If reading the messages failed, reads them again.
     * - If the reply failed, asks for it again (the user message is already saved).
     * - If saving the message failed, sends the composer again.
     * Ignored if there is no error.
     */
    fun retry() {
        if (currentState.status !is ChatStatus.Failed) {
            Log.d(logTag, "retry ignored: no error to retry")
            return
        }
        val id = conversationId
        when {
            messagesRead.value is MessagesRead.Failed ->
                _observation.update { it.copy(attempt = it.attempt + 1) }
            replyFailed && id != null ->
                viewModelScope.launch { requestReply(id) }
            else -> {
                _local.update { it.copy(status = ChatStatus.Idle) }
                send()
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

    /**
     * Rewrites the chat from the user message with the given [messageId]: its text becomes
     * [newText], every message after it is deleted, and the mentor is asked to reply again.
     * The message keeps its image (see [MessageRepository.rewrite]).
     */
    private fun rewriteFrom(messageId: Long, newText: String) {
        val id = conversationId ?: return
        _local.update { it.copy(status = ChatStatus.Waiting) }
        viewModelScope.launch {
            val rewritten = try {
                messageRepository.rewrite(id, messageId, newText)
            } catch (e: PersistenceException) {
                // Stays in edit mode with the text, so the user can send it again
                Log.w(logTag, "rewrite failed", e)
                replyFailed = false
                _local.update { it.copy(status = ChatStatus.Failed(FailureReason.UNKNOWN)) }
                return@launch
            }
            draftBeforeEditing = "" to null
            _local.update { it.copy(editingMessageId = null, inputText = "", attachedImage = null) }
            if (rewritten) {
                requestReply(id)
            } else {
                Log.w(logTag, "rewrite ignored: $messageId is not a user message of chat $id")
                _local.update { it.copy(status = ChatStatus.Idle) }
            }
        }
    }

    /**
     * Asks for the mentor's reply to the saved conversation with the given [id], and saves it.
     * Shows [ChatStatus.Waiting] meanwhile, then [ChatStatus.Idle], or [ChatStatus.Failed] if
     * it fails.
     */
    private suspend fun requestReply(id: Long) {
        _local.update { it.copy(status = ChatStatus.Waiting) }
        val status = try {
            val history = messageRepository.messages(id).first()
            val reply = llmService.generateReply(history)
            messageRepository.add(id, Author.MENTOR, reply)
            ChatStatus.Idle
        } catch (e: RemoteServiceException) {
            Log.w(logTag, "reply failed", e)
            replyFailed = true
            ChatStatus.Failed(e.toFailureReason())
        } catch (e: PersistenceException) {
            Log.w(logTag, "reply failed: storage error", e)
            replyFailed = true
            ChatStatus.Failed(FailureReason.UNKNOWN)
        }
        _local.update { it.copy(status = status) }
    }

    /** Makes the chat with the given [id] the current one, which starts observing its messages. */
    private fun openChat(id: Long) {
        _observation.value = Observation(conversationId = id)
    }

    /**
     * The screen state for this [local] state and these [messages]. A failure to read the
     * messages is shown as an error, whatever the local status.
     */
    private fun toScreenState(local: LocalState, messages: MessagesRead) =
        ActiveChatScreenState(
            chatTitle = local.chatTitle,
            messages = (messages as? MessagesRead.Read)?.messages.orEmpty(),
            inputText = local.inputText,
            attachedImage = local.attachedImage,
            status = if (messages is MessagesRead.Failed) ChatStatus.Failed(FailureReason.UNKNOWN)
            else local.status,
            // TODO: from the ConnectivityObserver (Paulo), combined like the messages
            isOffline = false,
            editingMessageId = local.editingMessageId,
        )

    companion object {
        /**
         * How long the messages keep being observed after the screen stops collecting the
         * state, so that observation survives configuration changes (e.g. rotation).
         */
        val STOP_TIMEOUT: Duration = 5.seconds

        /** Factory that gives the ViewModel the app's repositories and the mentor service. */
        fun factory(dependencies: DependenciesContainer) = viewModelFactory {
            initializer {
                ActiveChatScreenViewModel(
                    conversationRepository = dependencies.conversationRepository,
                    messageRepository = dependencies.messageRepository,
                    llmService = dependencies.llmProviderService,
                )
            }
        }
    }
}

/** The reason shown to the user for this service failure. */
private fun RemoteServiceException.toFailureReason(): FailureReason =
    when (this) {
        is InvalidApiKeyException -> FailureReason.INVALID_KEY
        is RateLimitedException -> FailureReason.RATE_LIMITED
        is ServiceUnavailableException, is RequestTimeoutException -> FailureReason.SERVER_ERROR
        is NoConnectivityException -> FailureReason.NO_CONNECTION
        is UnexpectedServiceException -> FailureReason.UNKNOWN
    }
