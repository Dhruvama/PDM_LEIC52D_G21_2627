package isel.pdm.droidmentor

import android.app.Application
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import isel.pdm.droidmentor.adapters.connectivity.AndroidConnectivityObserver
import isel.pdm.droidmentor.adapters.datastore.CredentialsRepository
import isel.pdm.droidmentor.adapters.datastore.MentorSettingsRepository
import isel.pdm.droidmentor.adapters.datastore.SessionRepository
import isel.pdm.droidmentor.adapters.datastore.credentialsDataStore
import isel.pdm.droidmentor.adapters.datastore.sessionDataStore
import isel.pdm.droidmentor.adapters.fakes.FakeChatRepository
import isel.pdm.droidmentor.adapters.gemini.GeminiApi
import isel.pdm.droidmentor.adapters.gemini.GeminiLlmProviderService
import isel.pdm.droidmentor.adapters.gemini.createGeminiHttpClient
import isel.pdm.droidmentor.domain.settings.MentorSettings
import isel.pdm.droidmentor.adapters.fakes.FakeLlmProviderService
import isel.pdm.droidmentor.adapters.fakes.FakeMessageRepository
import isel.pdm.droidmentor.adapters.gemini.ApiKeyValidator
import isel.pdm.droidmentor.domain.chat.LlmProviderService
import isel.pdm.droidmentor.domain.chat.MessageRepository
import isel.pdm.droidmentor.domain.connectivity.ConnectivityObserver
import isel.pdm.droidmentor.domain.history.ChatRepository
import isel.pdm.droidmentor.adapters.datastore.settingsDataStore
import isel.pdm.droidmentor.ui.theme.AppColorsRepository

/** Temporary persona, until Dhruva's function builds it from the mentor settings. */
private const val PLACEHOLDER_SYSTEM_INSTRUCTION =
    "You are a senior Android developer mentoring a student. Answer about Kotlin, " +
        "Jetpack Compose and Android architecture, clearly and with short code examples when useful. " +
        "Answer in the language the student writes in."

/** Application class: creates the objects shared by the whole app, once. */
class DroidMentorApplication : DependenciesContainer, Application() {

    /** Saved chats. In memory until the Room implementation exists. */
    override val chatRepository: ChatRepository by lazy {
        FakeChatRepository()
    }

    /** Messages of each saved chat. In memory until the Room implementation exists. */
    override val messageRepository: MessageRepository by lazy {
        FakeMessageRepository()
    }

    /** The HTTP client for Gemini. */
    private val geminiHttpClient: HttpClient by lazy {
        createGeminiHttpClient(engine = OkHttp.create())
    }

    /** Sends the requests to Gemini, shared by everything that talks to it (replies, key validation). */
    private val geminiApi: GeminiApi by lazy {
        GeminiApi(client = geminiHttpClient)
    }

    /**
     * Mentor's replies, from Gemini. Without a key in local.properties (GEMINI_API_KEY), the
     * fake's canned replies are used instead, so the app works without one.
     */
    override val llmProviderService: LlmProviderService by lazy {
        if (BuildConfig.GEMINI_API_KEY.isBlank()) FakeLlmProviderService()

        else GeminiLlmProviderService(
            api = geminiApi,
            // TODO: from the SettingsRepository / ApiKeyRepository (Paulo)
            settings = { MentorSettings(apiKey = BuildConfig.GEMINI_API_KEY) },
            // TODO: the persona function published by Dhruva
            systemInstruction = { PLACEHOLDER_SYSTEM_INSTRUCTION },
        )
    }

    /** Colors chosen by the user. */
    val appColorsRepository: AppColorsRepository by lazy {
        AppColorsRepository(settingsDataStore)
    }

    override val sessionRepository: SessionRepository by lazy {
        SessionRepository(sessionDataStore)
    }

    override val credentialsRepository: CredentialsRepository by lazy {
        CredentialsRepository(credentialsDataStore)
    }

    override val mentorSettingsRepository: MentorSettingsRepository by lazy {
        MentorSettingsRepository(settingsDataStore) // Usa a mesma datastore das cores
    }

    override val connectivityObserver: ConnectivityObserver by lazy {
        AndroidConnectivityObserver(context = this)
    }

    override val apiKeyValidator: ApiKeyValidator by lazy {
        // Usa o geminiHttpClient que já estava criado nessa classe (linha 35)
        ApiKeyValidator(api = geminiApi)
    }

    // TODO: Descomentar quando o Room estiver pronto
    /*
    private val database: AppDatabase by lazy {
        Room.databaseBuilder(
            this,
            AppDatabase::class.java,
            "droidmentor_db"
        ).build()
    }
    */
}