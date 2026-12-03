package isel.pdm.droidmentor.screens.activechat

import android.app.ActivityOptions
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import isel.pdm.droidmentor.DependenciesContainer
import isel.pdm.droidmentor.R
import isel.pdm.droidmentor.buildLogTag
import isel.pdm.droidmentor.screens.chathistory.ChatHistoryActivity
import isel.pdm.droidmentor.screens.settings.SettingsActivity
import isel.pdm.droidmentor.UserTheme
import isel.pdm.droidmentor.screens.titlescreen.TitleActivity

/**
 * Hosts the Active Chat screen. Opens and closes with a fade, so the transition
 * from and back to the Title screen looks continuous.
 */
class ActiveChatActivity : ComponentActivity() {

    private val viewModel: ActiveChatScreenViewModel by viewModels {
        ActiveChatScreenViewModel.factory(application as DependenciesContainer, conversationId)
    }

    /** The saved chat to open, from the intent, or `null` for a new chat. */
    private val conversationId: Long?
        get() = if (intent.hasExtra(EXTRA_CONVERSATION_ID)) intent.getLongExtra(EXTRA_CONVERSATION_ID, 0L) else null
    private val logTag = buildLogTag(this::class.java.simpleName)

    companion object {
        private const val EXTRA_ASSEMBLE_LOGO = "assembleLogo"
        private const val EXTRA_CONVERSATION_ID = "conversationId"

        /**
         * Navigates to [ActiveChatActivity], fading it in over [origin].
         * @param origin the activity that is currently showing, used to start this one.
         * @param assembleLogo if true, the particle logo assembles from a cloud (Title screen transition).
         * @param conversationId the saved chat to open, or `null` (the default) for a new chat.
         */
        fun navigateFrom(origin: ComponentActivity, assembleLogo: Boolean = false, conversationId: Long? = null) {
            val msg = Intent(origin, ActiveChatActivity::class.java)
            msg.putExtra(EXTRA_ASSEMBLE_LOGO, assembleLogo)
            if (conversationId != null) msg.putExtra(EXTRA_CONVERSATION_ID, conversationId)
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
        setContent {
            UserTheme {
                ActiveChatScreen(
                    viewModel = viewModel,
                    assembleLogo = assembleLogo,
                    onTitle = { TitleActivity.navigateFrom(this@ActiveChatActivity) },
                    onHistory = { ChatHistoryActivity.navigateFrom(this@ActiveChatActivity) },
                    onSettings = { SettingsActivity.navigateFrom(this@ActiveChatActivity) }
                )
            }
        }
    }

    override fun finish() {
        super.finish()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            // Before API 34 there is no overrideActivityTransition, so the closing fade is set here.
            @Suppress("DEPRECATION")
            overridePendingTransition(R.anim.hold, android.R.anim.fade_out)
        }
    }
}