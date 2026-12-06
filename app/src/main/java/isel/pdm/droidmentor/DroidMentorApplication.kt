package isel.pdm.droidmentor

import android.app.Application
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import androidx.room.Room
import isel.pdm.droidmentor.adapters.connectivity.AndroidConnectivityObserver
import isel.pdm.droidmentor.adapters.datastore.CredentialsRepository
import isel.pdm.droidmentor.adapters.datastore.MentorSettingsRepository
import isel.pdm.droidmentor.adapters.datastore.SessionRepository
import isel.pdm.droidmentor.adapters.datastore.credentialsDataStore
import isel.pdm.droidmentor.adapters.datastore.sessionDataStore
import isel.pdm.droidmentor.adapters.fakes.FakeLlmProviderService
import isel.pdm.droidmentor.adapters.gemini.ApiKeyValidator
import isel.pdm.droidmentor.adapters.gemini.GeminiApi
import isel.pdm.droidmentor.adapters.gemini.GeminiLlmProviderService
import isel.pdm.droidmentor.adapters.gemini.createGeminiHttpClient
import isel.pdm.droidmentor.adapters.room.AppDatabase
import isel.pdm.droidmentor.adapters.room.RoomChatRepository
import isel.pdm.droidmentor.adapters.room.RoomMessageRepository
import isel.pdm.droidmentor.domain.settings.MentorSettings
import isel.pdm.droidmentor.navigation.ActiveChatSession
import isel.pdm.droidmentor.replies.ReplyStreamer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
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

/** Name of the database file, in the app's private storage. */
private const val DATABASE_NAME = "droidmentor.db"

/** Application class: creates the objects shared by the whole app, once. */
class DroidMentorApplication : DependenciesContainer, Application() {

    /**
     * The app's database, with the saved chats and their messages. Created once, on first use,
     * and kept for the whole life of the process, as Room recommends (opening it is expensive).
     */
    private val database: AppDatabase by lazy {
        Room.databaseBuilder(this, AppDatabase::class.java, DATABASE_NAME).build()
    }

    /** Saved chats, stored in the [database]. */
    override val chatRepository: ChatRepository by lazy {
        RoomChatRepository(database.chatDao())
    }

    /** Messages of each saved chat, stored in the [database]. */
    override val messageRepository: MessageRepository by lazy {
        RoomMessageRepository(database.messageDao())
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

    /**
     * Scope for work that must outlive the screens (e.g. a write asked by an Activity that is
     * closing). Lives as long as the process. A failed child doesn't cancel the others.
     */
    private val applicationScope: CoroutineScope by lazy {
        CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    }

    /** Mentor's replies, streamed and saved in the [applicationScope], so leaving the chat doesn't stop them. */
    override val replyStreamer: ReplyStreamer by lazy {
        ReplyStreamer(llmProviderService, messageRepository, applicationScope)
    }

    override val sessionRepository: SessionRepository by lazy {
        SessionRepository(sessionDataStore)
    }

    override val activeChatSession: ActiveChatSession by lazy {
        ActiveChatSession(sessionRepository, applicationScope)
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
}