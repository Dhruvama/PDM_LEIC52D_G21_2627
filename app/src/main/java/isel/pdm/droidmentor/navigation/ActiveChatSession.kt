package isel.pdm.droidmentor.navigation

import android.util.Log
import isel.pdm.droidmentor.buildLogTag
import isel.pdm.droidmentor.adapters.datastore.SessionRepository
import isel.pdm.droidmentor.domain.PersistenceException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Keeps the "last active chat" of the [SessionRepository] in step with the navigation, so that
 * the app reopens a chat on launch only if the user was still in it when the app was left.
 *
 * - Entering the Active Chat with a saved chat ([enter]) remembers that chat.
 * - Leaving the Active Chat on purpose ([leave]: back to the Title, or the back button) forgets it.
 * - Going to the History or the Settings, rotating the screen, or the system killing the process
 * is not leaving: the chat stays remembered, so it is reopened on the next launch.
 *
 * The writes run in [scope], which must outlive the screens (the application's scope): the
 * Activity that calls [leave] is being closed, and its own scope would cancel the write.
 * They are applied one at a time, in the order they were asked for, so that leaving one chat and
 * returning to the one below it (e.g. Chat A → History → Chat B, then back) ends with chat A
 * remembered, not with nothing.
 *
 * Failing to write is only logged: at worst the app opens on the Title screen, or on the
 * chat that was last remembered, which the startup checks still exists.
 *
 * @param sessionRepository Where the last active chat is stored.
 * @param scope Scope where the writes run; must live as long as the application.
 */
class ActiveChatSession(
    private val sessionRepository: SessionRepository,
    private val scope: CoroutineScope,
) {
    private val logTag = buildLogTag(this::class.java.simpleName)

    /** Makes the writes run one at a time, in the order they were asked for (a Mutex is fair). */
    private val writes = Mutex()

    /**
     * The user is now in the Active Chat, showing the chat with the given [chatId].
     * Remembers it as the last active chat. A new chat ([chatId] `null`) has nothing saved yet,
     * so it changes nothing: it is remembered once it has an id.
     *
     * @param chatId The chat on screen, or `null` for a new chat with nothing sent yet.
     */
    fun enter(chatId: Long?) {
        if (chatId == null) return
        save(chatId)
    }

    /**
     * The user left the Active Chat on purpose (back to the Title, or the back button).
     * Forgets the last active chat, so the next launch starts on the Title screen.
     */
    fun leave() = save(null)

    /** Saves [chatId] as the last active chat, or forgets it when `null`, in order. */
    private fun save(chatId: Long?) {
        scope.launch {
            writes.withLock {
                try {
                    sessionRepository.saveActiveChat(chatId)
                    Log.v(logTag, if (chatId == null) "active chat cleared" else "active chat = $chatId")
                } catch (e: PersistenceException) {
                    Log.w(logTag, "active chat not saved ($chatId)", e)
                }
            }
        }
    }
}
