package isel.pdm.droidmentor.screens.titlescreen

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import isel.pdm.droidmentor.buildLogTag
import isel.pdm.droidmentor.adapters.datastore.SessionRepository
import isel.pdm.droidmentor.domain.PersistenceException
import isel.pdm.droidmentor.domain.history.ChatRepository
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Where the app goes when it starts. */
sealed interface StartupDestination {
    /** Reopens the saved chat with the given [chatId]. */
    data class ActiveChat(val chatId: Long) : StartupDestination

    /** Shows the Title screen. */
    data object StayOnTitle : StartupDestination
}

/**
 * ViewModel of the Title screen: decides where the app starts.
 *
 * When the app is launched, it reopens the last active chat (see [SessionRepository]) if it still
 * exists; otherwise it stays on the Title screen. When the user comes back to the Title from
 * inside the app, nothing is restored ([restoreSession] `false`): they chose to be here.
 *
 * @param sessionRepository Where the last active chat is stored.
 * @param chatRepository Used to check that the last active chat still exists.
 * @param restoreSession Whether to try to reopen the last active chat. `true` only when the app
 * is launched (e.g. from the launcher icon).
 */
class TitleViewModel(
    private val sessionRepository: SessionRepository,
    private val chatRepository: ChatRepository,
    private val restoreSession: Boolean = true,
) : ViewModel() {

    private val logTag = buildLogTag(this::class.java.simpleName)

    private val _destination = MutableSharedFlow<StartupDestination>(replay = 1)

    /** The screen the Activity must go to. Emitted once; replayed to new collectors. */
    val destination: SharedFlow<StartupDestination> = _destination.asSharedFlow()

    init {
        decideStartupRoute()
    }

    /**
     * Emits the startup [destination]: the last active chat if [restoreSession] and it still
     * exists, the Title screen otherwise. A remembered chat that no longer exists is forgotten.
     * Failing to read or write them (a [PersistenceException]) also ends on the Title screen.
     */
    private fun decideStartupRoute() {
        viewModelScope.launch {
            if (!restoreSession) {
                Log.v(logTag, "Opened from inside the app: nothing to restore")
                _destination.emit(StartupDestination.StayOnTitle)
                return@launch
            }
            try {
                // 1. Was a chat open when the user last left the app?
                val savedChatId = sessionRepository.activeChatId.first()

                if (savedChatId != null) {
                    // 2. Does that chat still exist (it may have been deleted meanwhile)?
                    val chats = chatRepository.chats.first()
                    val chatStillExists = chats.any { it.id == savedChatId }

                    if (chatStillExists) {
                        Log.v(logTag, "Restoring active chat: $savedChatId")
                        _destination.emit(StartupDestination.ActiveChat(savedChatId))
                        return@launch
                    } else {
                        // Forgets the chat that no longer exists
                        sessionRepository.saveActiveChat(null)
                    }
                }

                // 3. No chat to reopen: stays on the Title screen
                Log.v(logTag, "Staying on Title Screen")
                _destination.emit(StartupDestination.StayOnTitle)

            } catch (e: PersistenceException) {
                Log.e(logTag, "Error deciding startup route", e)
                _destination.emit(StartupDestination.StayOnTitle)
            }
        }
    }

    companion object {
        /**
         * Factory for creating instances of [TitleViewModel].
         * @param sessionRepository where the last active chat is stored.
         * @param chatRepository used to check that the last active chat still exists.
         * @param restoreSession Whether to reopen the last active chat (see [TitleViewModel]).
         */
        fun factory(
            sessionRepository: SessionRepository,
            chatRepository: ChatRepository,
            restoreSession: Boolean = true,
        ): ViewModelProvider.Factory =
            viewModelFactory {
                initializer {
                    TitleViewModel(
                        sessionRepository = sessionRepository,
                        chatRepository = chatRepository,
                        restoreSession = restoreSession,
                    )
                }
            }
    }
}