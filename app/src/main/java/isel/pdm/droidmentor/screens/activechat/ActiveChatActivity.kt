package isel.pdm.droidmentor.screens.activechat

import android.app.ActivityOptions
import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.annotation.StringRes
import androidx.compose.runtime.CompositionLocalProvider
import androidx.core.content.FileProvider
import java.io.File
import java.io.IOException
import isel.pdm.droidmentor.DependenciesContainer
import isel.pdm.droidmentor.R
import isel.pdm.droidmentor.buildLogTag
import isel.pdm.droidmentor.navigation.ActiveChatSession
import isel.pdm.droidmentor.screens.chathistory.ChatHistoryActivity
import isel.pdm.droidmentor.screens.settings.SettingsActivity
import isel.pdm.droidmentor.UserTheme
import isel.pdm.droidmentor.screens.titlescreen.TitleActivity
import isel.pdm.droidmentor.ui.components.LocalImageLoader

/**
 * Hosts the Active Chat screen. Opens and closes with a fade, so the transition
 * from and back to the Title screen looks continuous.
 */
class ActiveChatActivity : ComponentActivity() {

    private val dependencies: DependenciesContainer by lazy {
        application as DependenciesContainer
    }

    private val viewModel: ActiveChatScreenViewModel by viewModels {
        ActiveChatScreenViewModel.factory(
            chatRepository = dependencies.chatRepository,
            messageRepository = dependencies.messageRepository,
            replyStreamer = dependencies.replyStreamer,
            connectivityObserver = dependencies.connectivityObserver,
            imageStore = dependencies.imageStore,
            chatId
        )
    }

    /** The saved chat to open, from the intent, or `null` for a new chat. */
    private val chatId: Long?
        get() = if (intent.hasExtra(EXTRA_CHAT_ID)) intent.getLongExtra(EXTRA_CHAT_ID, 0L) else null
    private val logTag = buildLogTag(this::class.java.simpleName)

    /**
     * The request of an image from the system's photo picker. No permission is needed, as the user
     * chooses which image the app may read.
     *
     * It is registered along with the activity, as required, so that the chosen image is still
     * received if the activity is recreated meanwhile (e.g. if the device is rotated).
     */
    private val pickImage =
        registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
            if (uri != null) viewModel.attachImage(uri)
        }

    /**
     * The request of a photo from the camera app, which writes it to the file given to
     * [ActiveChatScreenViewModel.onCameraOpened]. No permission is needed, as long as the manifest
     * does not declare CAMERA.
     *
     * Registered along with the activity, like [pickImage].
     */
    private val takePicture =
        registerForActivityResult(ActivityResultContracts.TakePicture()) { saved ->
            viewModel.onPhotoTaken(saved)
        }

    /** Remembers this chat as the last active one, and forgets it when the user leaves. */
    private val session: ActiveChatSession
        get() = (application as DependenciesContainer).activeChatSession

    companion object {
        private const val EXTRA_ASSEMBLE_LOGO = "assembleLogo"
        private const val EXTRA_CHAT_ID = "chatId"

        /** The cache directory where the camera writes the photos. Must match res/xml/file_paths.xml. */
        private const val CAMERA_DIRECTORY = "camera"

        /**
         * Navigates to [ActiveChatActivity], fading it in over [origin].
         * @param origin the activity that is currently showing, used to start this one.
         * @param assembleLogo if true, the particle logo assembles from a cloud (Title screen transition).
         * @param chatId the saved chat to open, or `null` (the default) for a new chat.
         */
        fun navigateFrom(origin: ComponentActivity, assembleLogo: Boolean = false, chatId: Long? = null) {
            val msg = Intent(origin, ActiveChatActivity::class.java)
            msg.putExtra(EXTRA_ASSEMBLE_LOGO, assembleLogo)
            if (chatId != null) msg.putExtra(EXTRA_CHAT_ID, chatId)
            // The chat fades in over the origin, which stays fully visible underneath.
            val fade = ActivityOptions.makeCustomAnimation(origin, android.R.anim.fade_in, R.anim.hold)
            origin.startActivity(msg, fade.toBundle())
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Log.v(logTag, "onCreate() on ${hashCode()}")
        enableEdgeToEdge()
        // Closing: the chat fades out over the screen behind it, which stays fully visible.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, R.anim.hold, android.R.anim.fade_out)
        }
        // Only the first time: after a rotation the logo must not re-assemble.
        val assembleLogo = savedInstanceState == null && intent.getBooleanExtra(EXTRA_ASSEMBLE_LOGO, false)
        val imageLoader = (application as DependenciesContainer).imageLoader
        setContent {
            UserTheme {
                // The images on screen (e.g. the ones attached to the messages) are loaded by it
                CompositionLocalProvider(LocalImageLoader provides imageLoader) {
                    ActiveChatScreen(
                        viewModel = viewModel,
                        assembleLogo = assembleLogo,
                        onTitle = {
                            // Leaving the chat on purpose: the next launch starts on the Title
                            session.leave()
                            TitleActivity.navigateFrom(this@ActiveChatActivity)
                        },
                        onHistory = { ChatHistoryActivity.navigateFrom(this@ActiveChatActivity) },
                        onSettings = { SettingsActivity.navigateFrom(this@ActiveChatActivity) },
                        onAttach = ::openGallery,
                        onCamera = ::openCamera,
                    )
                }
            }
        }
    }

    /** Opens the system's photo picker, showing only images. */
    private fun openGallery() {
        try {
            pickImage.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        } catch (e: ActivityNotFoundException) {
            reportNotAvailable(R.string.gallery_not_available, e)
        }
    }

    /**
     * Opens the camera app, to take a photo into a new file of the cache, shared with it through the
     * FileProvider. Each photo has its own file, as the store of the copies identifies the images by
     * their URI.
     */
    private fun openCamera() {
        try {
            val directory = File(cacheDir, CAMERA_DIRECTORY).apply { mkdirs() }
            val file = File.createTempFile("photo_", ".jpg", directory)
            // The authority must match the one in the manifest
            val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
            viewModel.onCameraOpened(uri)
                takePicture.launch(uri)
        } catch (e: ActivityNotFoundException) {
            reportNotAvailable(R.string.camera_not_available, e)
        } catch (e: IOException) {
            reportNotAvailable(R.string.camera_not_available, e)
        }
    }

    /** Tells the user, with the given [message], that the gallery or the camera cannot be opened. */
    private fun reportNotAvailable(@StringRes message: Int, cause: Exception) {
        Log.w(logTag, "the gallery or the camera cannot be opened", cause)
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    /**
     * Remembers the chat on screen as the last active one. Done on every start, not only on
     * creation, so that coming back to this chat from another one (e.g. through the History)
     * makes it the remembered one again.
     */
    override fun onStart() {
        super.onStart()
        session.enter(chatId)
    }

    /**
     * Called when the chat is closed by the user (e.g. the back button), never on rotation or
     * when the system kills the process. The user left the chat, so it is forgotten.
     */
    override fun finish() {
        session.leave()
        super.finish()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            // Before API 34 there is no overrideActivityTransition, so the closing fade is set here.
            @Suppress("DEPRECATION")
            overridePendingTransition(R.anim.hold, android.R.anim.fade_out)
        }
    }
}