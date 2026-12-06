package isel.pdm.droidmentor.replies

import android.util.Log
import isel.pdm.droidmentor.buildLogTag
import isel.pdm.droidmentor.domain.PersistenceException
import isel.pdm.droidmentor.domain.chat.Author
import isel.pdm.droidmentor.domain.chat.ChatMessage
import isel.pdm.droidmentor.domain.chat.LlmProviderService
import isel.pdm.droidmentor.domain.chat.MessageRepository
import isel.pdm.droidmentor.domain.chat.RemoteServiceException
import isel.pdm.droidmentor.domain.chat.UnexpectedServiceException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/**
 * Asks [llmService] for the mentor's replies, a piece at a time, and saves each one in
 * [messageRepository] as it arrives.
 *
 * The replies run in [scope], which must outlive the screens (the application's scope): a reply
 * is finished and saved even if the user leaves the chat while it is arriving. The screen only
 * follows the progress while it is open, and the saved messages show the reply whenever the chat
 * is opened again.
 *
 * The message of a reply is created, empty, when the first piece arrives, and its text is replaced
 * with everything that arrived so far after each piece, so the database always has the reply up
 * to the last piece. Screens must not show an empty mentor message. If the reply fails, the part that had arrived is deleted, so that the chat ends
 * with the user's message and can be asked again.
 *
 * Only one reply per chat runs at a time.
 *
 * @param llmService The service that writes the replies.
 * @param messageRepository Where the chats are read and the replies saved.
 * @param scope Scope where the replies run; must live as long as the application.
 */
class ReplyStreamer(
    private val llmService: LlmProviderService,
    private val messageRepository: MessageRepository,
    private val scope: CoroutineScope,
) {
    private val logTag = buildLogTag(this::class.java.simpleName)

    /** The progress of the replies that are running, by chat id. */
    private val running = ConcurrentHashMap<Long, StateFlow<ReplyProgress>>()

    /**
     * The progress of the reply to the chat with the given [chatId], if one is running.
     * Used by a screen that opens a chat to follow a reply asked before (e.g. by a screen that
     * was closed meanwhile).
     */
    fun runningReply(chatId: Long): StateFlow<ReplyProgress>? = running[chatId]

    /**
     * Starts the reply to the saved chat with the given [chatId], which must end with a user
     * message. The whole chat is sent, since the service is stateless. If a reply to that chat is
     * already running, nothing new is asked and its progress is given instead.
     *
     * @return The progress of the reply, starting with [ReplyProgress.Pending] and ending with
     * [ReplyProgress.Done] or [ReplyProgress.Failed].
     */
    fun start(chatId: Long): StateFlow<ReplyProgress> {
        val progress = MutableStateFlow<ReplyProgress>(ReplyProgress.Pending)
        val existing = running.putIfAbsent(chatId, progress)
        if (existing != null) {
            Log.d(logTag, "reply to chat $chatId is already running")
            return existing
        }
        scope.launch { runToEndOrFail(chatId, progress) }
        return progress.asStateFlow()
    }

    /**
     * Runs the reply to the chat with the given [chatId] until it is done or fails, telling
     * [progress], and then stops tracking it. Never fails: the failures are given as
     * [ReplyProgress.Failed].
     */
    private suspend fun runToEndOrFail(chatId: Long, progress: MutableStateFlow<ReplyProgress>) {
        try {
            progress.value = stream(chatId, progress)
        } catch (e: RemoteServiceException) {
            Log.w(logTag, "reply to chat $chatId failed", e)
            progress.value = ReplyProgress.Failed(e)
        } catch (e: PersistenceException) {
            Log.w(logTag, "reply to chat $chatId failed: storage error", e)
            progress.value = ReplyProgress.Failed(e)
        } finally {
            running.remove(chatId, progress)
        }
    }

    /**
     * Asks for the reply to the chat with the given [chatId], saving it as it arrives and telling
     * [progress]. Deletes what was saved if it fails.
     *
     * @return The final progress ([ReplyProgress.Done]).
     * @throws RemoteServiceException If the service cannot give a reply.
     * @throws PersistenceException If the chat cannot be read or the reply cannot be saved.
     */
    private suspend fun stream(chatId: Long, progress: MutableStateFlow<ReplyProgress>): ReplyProgress {
        val history = historyOf(chatId)
        val messageId = createEmptyReply(chatId, progress)
        try {
            val text = receiveReply(history, messageId, progress)
            return ReplyProgress.Done(StreamedReply(messageId, text))
        } catch (e: Exception) {
            deletePartial(chatId, messageId)
            throw e
        }
    }

    /**
     * The saved chat with the given [chatId], as it is sent to the service. An empty mentor message
     * is left only if the app died while a reply was arriving, so it is not a turn.
     */
    private suspend fun historyOf(chatId: Long): List<ChatMessage> =
        messageRepository.messages(chatId).first()
            .filterNot { it.author == Author.MENTOR && it.text.isEmpty() }

    /**
     * Creates the reply's message, still empty, and tells [progress], so whoever shows it knows its
     * id before it has any text.
     * @return The id of the message.
     */
    private suspend fun createEmptyReply(chatId: Long, progress: MutableStateFlow<ReplyProgress>): Long {
        val messageId = messageRepository.add(chatId, Author.MENTOR, "")
        progress.value = ReplyProgress.Streaming(StreamedReply(messageId, ""))
        return messageId
    }

    /**
     * Receives the reply to [history] a piece at a time, saving the text so far in the message with
     * the given [messageId] after each piece.
     * @return The whole text of the reply.
     */
    private suspend fun receiveReply(
        history: List<ChatMessage>,
        messageId: Long,
        progress: MutableStateFlow<ReplyProgress>,
    ): String {
        var text = ""
        llmService.streamReply(history).collect { piece ->
            text += piece
            saveSoFar(messageId, text, progress)
        }
        // The service always gives some text before completing, so this is a broken service
        if (text.isEmpty()) throw UnexpectedServiceException("The reply had no text")
        return text
    }

    /** Saves [text] as the reply so far in the message with the given [messageId], and tells [progress]. */
    private suspend fun saveSoFar(messageId: Long, text: String, progress: MutableStateFlow<ReplyProgress>) {
        messageRepository.updateMessage(messageId, text)
        progress.value = ReplyProgress.Streaming(StreamedReply(messageId, text))
    }

    /**
     * Deletes the part of a failed reply, saved as the message with the given [messageId]. Done
     * even if cancelled, so the chat doesn't keep half a reply. Failing to delete is only logged:
     * the original failure is the one reported.
     */
    private suspend fun deletePartial(chatId: Long, messageId: Long) {
        withContext(NonCancellable) {
            try {
                messageRepository.deleteFrom(chatId, messageId)
            } catch (e: PersistenceException) {
                Log.w(logTag, "part of the failed reply $messageId not deleted", e)
            }
        }
    }
}
