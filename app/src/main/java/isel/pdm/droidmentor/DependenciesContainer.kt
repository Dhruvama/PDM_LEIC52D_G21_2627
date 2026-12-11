package isel.pdm.droidmentor

import isel.pdm.droidmentor.adapters.datastore.CredentialsRepository
import isel.pdm.droidmentor.adapters.datastore.MentorSettingsRepository
import isel.pdm.droidmentor.adapters.datastore.SessionRepository
import isel.pdm.droidmentor.domain.chat.ApiKeyValidator
import isel.pdm.droidmentor.domain.chat.images.ImageStore
import isel.pdm.droidmentor.domain.chat.LlmProviderService
import isel.pdm.droidmentor.domain.chat.MessageRepository
import isel.pdm.droidmentor.domain.connectivity.ConnectivityObserver
import isel.pdm.droidmentor.domain.history.ChatRepository
import isel.pdm.droidmentor.navigation.ActiveChatSession
import isel.pdm.droidmentor.replies.ReplyStreamer
import isel.pdm.droidmentor.images.ImageLoader
import isel.pdm.droidmentor.ui.theme.AppColorsRepository
import kotlinx.coroutines.CoroutineScope

/**
 * The application's dependencies, shared by every screen.
 *
 * Implemented by [DroidMentorApplication], which creates each instance once. Each Activity
 * obtains it from its `application` and passes its ViewModel's `factory` only the contracts that
 * ViewModel needs.
 */
interface DependenciesContainer {

    /** The saved chats, as shown in the Chat History screen. */
    val chatRepository: ChatRepository

    /** The messages of each saved chat. */
    val messageRepository: MessageRepository

    val connectivityObserver: ConnectivityObserver

    /** The service that generates the mentor's replies. */
    val llmProviderService: LlmProviderService

    /**
     * Asks for the mentor's replies and saves them as they arrive, in the application's scope,
     * so that a reply is finished even if the user leaves the chat meanwhile.
     */
    val replyStreamer: ReplyStreamer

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

    /**
     * Keeps the local copies of the images attached to messages, so that they can still be read
     * once the access to the gallery's image expires.
     */
    val imageStore: ImageStore

    /** Loads the images shown on screen (e.g. the one attached in the composer). */
    val imageLoader: ImageLoader

    /**
     * Scope for work that must outlive the screens (e.g. a deletion asked by a screen that is
     * closing). Lives as long as the process.
     */
    val applicationScope: CoroutineScope

    /** The colors chosen by the user. */
    val appColorsRepository: AppColorsRepository
}