package isel.pdm.droidmentor.screens.titlescreen

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import isel.pdm.droidmentor.DependenciesContainer
import isel.pdm.droidmentor.buildLogTag
import isel.pdm.droidmentor.data.datastore.SessionRepository
import isel.pdm.droidmentor.domain.history.ConversationRepository
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Os possíveis destinos após a decisão de arranque. */
sealed interface StartupDestination {
    data class ActiveChat(val conversationId: Long) : StartupDestination
    data object StayOnTitle : StartupDestination
}

class TitleViewModel(
    private val sessionRepository: SessionRepository,
    private val conversationRepository: ConversationRepository
) : ViewModel() {

    private val logTag = buildLogTag(this::class.java.simpleName)

    private val _destination = MutableSharedFlow<StartupDestination>(replay = 1)

    /** Emite o ecrã para onde a Activity deve navegar. */
    val destination: SharedFlow<StartupDestination> = _destination.asSharedFlow()

    init {
        decideStartupRoute()
    }

    private fun decideStartupRoute() {
        viewModelScope.launch {
            try {
                // 1. Lemos o DataStore para ver se o utilizador tinha uma conversa ativa
                val savedChatId = sessionRepository.activeChatId.first()

                if (savedChatId != null) {
                    // 2. Fomos ver ao Room se essa conversa ainda existe na base de dados
                    // (Isto requer o DAO do Room que ainda vais fazer no Ponto 1. Para já simulamos a leitura)
                    val chats = conversationRepository.chats.first()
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
        fun factory(dependencies: DependenciesContainer) = viewModelFactory {
            initializer {
                TitleViewModel(
                    sessionRepository = dependencies.sessionRepository,
                    conversationRepository = dependencies.conversationRepository
                )
            }
        }
    }
}