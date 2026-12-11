package isel.pdm.droidmentor

import android.app.Application
import android.content.ContentResolver
import android.database.sqlite.SQLiteException
import android.util.Log
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import androidx.room.Room
import isel.pdm.droidmentor.adapters.connectivity.AndroidConnectivityObserver
import isel.pdm.droidmentor.adapters.datastore.CredentialsRepository
import isel.pdm.droidmentor.adapters.datastore.MentorSettingsRepository
import isel.pdm.droidmentor.adapters.datastore.SessionRepository
import isel.pdm.droidmentor.adapters.datastore.credentialsDataStore
import isel.pdm.droidmentor.adapters.datastore.sessionDataStore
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
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import isel.pdm.droidmentor.domain.chat.LlmProviderService
import isel.pdm.droidmentor.domain.chat.MessageRepository
import isel.pdm.droidmentor.domain.connectivity.ConnectivityObserver
import isel.pdm.droidmentor.domain.history.ChatRepository
import isel.pdm.droidmentor.adapters.datastore.settingsDataStore
import isel.pdm.droidmentor.adapters.images.ContentImageSource
import isel.pdm.droidmentor.adapters.images.FileImageStore
import isel.pdm.droidmentor.adapters.images.SchemeImageSource
import isel.pdm.droidmentor.adapters.images.cachingImageLoader
import isel.pdm.droidmentor.domain.settings.toSystemInstruction
import isel.pdm.droidmentor.images.ImageLoader
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStore
import isel.pdm.droidmentor.adapters.datastore.DataStoreAppColorsRepository
import isel.pdm.droidmentor.ui.theme.AppColorsRepository
import java.io.File

/** Name of the database file, in the app's private storage. */
private const val DATABASE_NAME = "droidmentor.db"

/** Name of the directory of the images' copies, in the app's private storage. */
private const val IMAGES_DIRECTORY = "images"

/** Application class: creates the objects shared by the whole app, once. */
class DroidMentorApplication : DependenciesContainer, Application() {

    private val logTag = buildLogTag(this::class.java.simpleName)

    /**
     * The data store where the user's colors are kept (file datastore/theme.preferences_pb).
     * DataStore requires a single instance per file, which holds because there is a single
     * application instance per process. Not excluded from backups: the colors are not sensitive.
     */
    private val themeDataStore: DataStore<Preferences> by preferencesDataStore(
        name = "theme",
        corruptionHandler = DataStoreAppColorsRepository.corruptionHandler
    )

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

    override fun onCreate() {
        super.onCreate()
        deleteUnreferencedImages()
    }

    /**
     * Deletes, in the background, the copies of the images that no saved message refers to
     * anymore (e.g. their messages were deleted or edited since the last time the app started).
     * If it fails, the copies are kept until the next start.
     *
     * Started undispatched, so that it runs at once, still in [onCreate], until the store's lock
     * is taken: no image can be stored (e.g. sent by an Activity) before the cleanup is done.
     */
    private fun deleteUnreferencedImages() {
        // UNDISPATCHED so it runs immediately in onCreate (in case the appScope is changed)
        applicationScope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                val deleted = imageStore.deleteAllExcept {
                    database.messageDao().referencedImageUris().toSet()
                }
                Log.d(logTag, "$deleted unreferenced image copies deleted")
            } catch (e: SQLiteException) {
                Log.w(logTag, "image copies not cleaned: messages could not be read", e)
            }
        }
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
     * Mentor's replies, from Gemini. The API key and the mentor's settings are the ones saved in
     * the Settings, read on every request, so a change there is used at once. Without a saved key,
     * the request fails as an invalid key, and the chat tells the user to set one.
     */
    override val llmProviderService: LlmProviderService by lazy {
        GeminiLlmProviderService(
            api = geminiApi,
            settings = { currentMentorSettings() },
            systemInstruction = { it.toSystemInstruction() },
            images = imageStore,
        )
    }

    /** The mentor's saved settings, joined to the saved API key (stored apart, in `credentials`). */
    private suspend fun currentMentorSettings(): MentorSettings {
        val settings = mentorSettingsRepository.settings.first()
        val apiKey = credentialsRepository.apiKey.first().orEmpty()
        return settings.copy(apiKey = apiKey)
    }

    /** Colors chosen by the user. */
    override val appColorsRepository: AppColorsRepository by lazy {
        DataStoreAppColorsRepository(themeDataStore)
    }

    /**
     * Scope for work that must outlive the screens (e.g. a write asked by an Activity that is
     * closing). Lives as long as the process. A failed child doesn't cancel the others.
     */
    override val applicationScope: CoroutineScope by lazy {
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
        MentorSettingsRepository(settingsDataStore) // Same DataStore as the colors
    }

    override val connectivityObserver: ConnectivityObserver by lazy {
        AndroidConnectivityObserver(context = this)
    }

    override val apiKeyValidator: ApiKeyValidator by lazy {
        // Shares the Gemini API (and its HTTP client) with the mentor's replies
        ApiKeyValidator(api = geminiApi)
    }

    /** Reads the images picked from the gallery or taken with the camera (content URIs). */
    private val contentImageSource: ContentImageSource by lazy {
        ContentImageSource(resolver = contentResolver)
    }

    /**
     * The local copies of the attached images, normalized once when stored (see
     * [ContentImageSource]), and kept in the app's private storage.
     *
     * IMPORTANT: The directory (images/) is excluded from cloud backups in res/xml/backup_rules.xml
     * and res/xml/data_extraction_rules.xml, as the copies may exceed Auto Backup's quota (25 MB),
     * in which case nothing would be backed up. After a restore, the images of the restored
     * messages are shown as unavailable.
     * If the name of the directory changes, those XML files MUST be updated accordingly.
     */
    override val imageStore: FileImageStore by lazy {
        FileImageStore(directory = File(filesDir, IMAGES_DIRECTORY), original = contentImageSource)
    }

    /**
     * Loads the images shown on screen, keeping the most recent ones in memory: the copies kept by
     * the [imageStore], and content URIs, for an image attached in the composer and not sent yet.
     */
    override val imageLoader: ImageLoader by lazy {
        cachingImageLoader(
            source = SchemeImageSource(
                mapOf(
                    ContentResolver.SCHEME_CONTENT to contentImageSource,
                    FileImageStore.SCHEME to imageStore,
                )
            )
        )
    }
}
