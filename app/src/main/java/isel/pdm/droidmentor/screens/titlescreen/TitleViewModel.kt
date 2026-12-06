package isel.pdm.droidmentor.screens.titlescreen

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import isel.pdm.droidmentor.DependenciesContainer
import isel.pdm.droidmentor.buildLogTag
import isel.pdm.droidmentor.adapters.datastore.SessionRepository
import isel.pdm.droidmentor.domain.history.ChatRepository
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Os possíveis destinos após a decisão de arranque. */
sealed interface StartupDestination {
    data class ActiveChat(val chatId: Long) : StartupDestination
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

    /** Emite o ecrã para onde a Activity deve navegar. */
    val destination: SharedFlow<StartupDestination> = _destination.asSharedFlow()

    init {
        decideStartupRoute()
    }

    /**
     * Emits the startup [destination]: the last active chat if [restoreSession] and it still
     * exists, the Title screen otherwise. A remembered chat that no longer exists is forgotten.
     * Any error reading them also ends on the Title screen.
     */
    private fun decideStartupRoute() {
        viewModelScope.launch {
            if (!restoreSession) {
                Log.v(logTag, "Opened from inside the app: nothing to restore")
                _destination.emit(StartupDestination.StayOnTitle)
                return@launch
            }
            try {
                // 1. Lemos o DataStore para ver se o utilizador tinha uma conversa ativa
                val savedChatId = sessionRepository.activeChatId.first()

                if (savedChatId != null) {
                    // 2. Fomos ver ao Room se essa conversa ainda existe na base de dados
                    // (Isto requer o DAO do Room que ainda vais fazer no Ponto 1. Para já simulamos a leitura)
                    val chats = chatRepository.chats.first()
                    val chatStillExists = chats.any { it.id == savedChatId }

                    if (chatStillExists) {
                        Log.v(logTag, "Restoring active chat: $savedChatId")
                        _destination.emit(StartupDestination.ActiveChat(savedChatId))
                        return@launch
                    } else {
                        // Limpar sessão fantasma
                        sessionRepository.saveActiveChat(null)
                    }
                }

                // 3. Se não há chat ativo (ou se já foi apagado), ficamos no Title Screen
                Log.v(logTag, "Staying on Title Screen")
                _destination.emit(StartupDestination.StayOnTitle)

            } catch (e: Exception) {
                Log.e(logTag, "Error deciding startup route", e)
                _destination.emit(StartupDestination.StayOnTitle)
            }
        }
    }

    companion object {
        /**
         * Factory that gives the ViewModel the session and the chats.
         * @param restoreSession Whether to reopen the last active chat (see [TitleViewModel]).
         */
        fun factory(dependencies: DependenciesContainer, restoreSession: Boolean = true) = viewModelFactory {
            initializer {
                TitleViewModel(
                    sessionRepository = dependencies.sessionRepository,
                    chatRepository = dependencies.chatRepository,
                    restoreSession = restoreSession,
                )
            }
        }
    }
}