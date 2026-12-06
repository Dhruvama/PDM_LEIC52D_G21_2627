package isel.pdm.droidmentor

import isel.pdm.droidmentor.adapters.datastore.CredentialsRepository
import isel.pdm.droidmentor.adapters.datastore.MentorSettingsRepository
import isel.pdm.droidmentor.adapters.datastore.SessionRepository
import isel.pdm.droidmentor.domain.chat.ApiKeyValidator
import isel.pdm.droidmentor.domain.chat.LlmProviderService
import isel.pdm.droidmentor.domain.chat.MessageRepository
import isel.pdm.droidmentor.domain.connectivity.ConnectivityObserver
import isel.pdm.droidmentor.domain.history.ChatRepository
import isel.pdm.droidmentor.navigation.ActiveChatSession

/**
 * The application's dependencies, shared by every screen.
 *
 * Implemented by [DroidMentorApplication], which creates each instance once. ViewModels receive
 * it in their `factory` and take only the contracts they need.
 */
interface DependenciesContainer {

    /** The saved chats, as shown in the Chat History screen. */
    val chatRepository: ChatRepository

    /** The messages of each saved chat. */
    val messageRepository: MessageRepository

    val connectivityObserver: ConnectivityObserver

    /** The service that generates the mentor's replies. */
    val llmProviderService: LlmProviderService

    /** The repository's session*/
    val sessionRepository: SessionRepository

    /**
     * Remembers or forgets the last active chat as the user enters and leaves the Active Chat
     * (see [ActiveChatSession]).
     */
    val activeChatSession: ActiveChatSession

    /** The repository's credentials*/
    val credentialsRepository: CredentialsRepository

    /** The repository's mentor settings*/
    val mentorSettingsRepository: MentorSettingsRepository

    /** The validator that tests Gemini API Keys. */
    val apiKeyValidator: ApiKeyValidator
}