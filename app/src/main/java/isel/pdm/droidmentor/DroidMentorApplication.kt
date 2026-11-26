package isel.pdm.droidmentor

import android.app.Application
import isel.pdm.droidmentor.data.fakes.FakeConversationRepository
import isel.pdm.droidmentor.data.fakes.FakeLlmProviderService
import isel.pdm.droidmentor.data.fakes.FakeMessageRepository
import isel.pdm.droidmentor.domain.chat.LlmProviderService
import isel.pdm.droidmentor.domain.chat.MessageRepository
import isel.pdm.droidmentor.domain.history.ConversationRepository
import isel.pdm.droidmentor.screens.settings.AppColorsRepository
import isel.pdm.droidmentor.screens.settings.settingsDataStore

/** Application class: creates the objects shared by the whole app, once. */
class DroidMentorApplication : DependenciesContainer, Application() {

    /** Saved chats. In memory until the Room implementation exists. */
    override val conversationRepository: ConversationRepository by lazy {
        FakeConversationRepository()
    }

    /** Messages of each saved chat. In memory until the Room implementation exists. */
    override val messageRepository: MessageRepository by lazy {
        FakeMessageRepository()
    }

    /** Mentor's replies. Canned replies until the Ktor implementation exists. */
    override val llmProviderService: LlmProviderService by lazy {
        FakeLlmProviderService()
    }

    /** Colors chosen by the user. */
    val appColorsRepository: AppColorsRepository by lazy {
        AppColorsRepository(settingsDataStore)
    }
}