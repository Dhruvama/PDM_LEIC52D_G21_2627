package isel.pdm.droidmentor.screens.titlescreen

import android.content.Intent
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import isel.pdm.droidmentor.DroidMentorApplication
import isel.pdm.droidmentor.UserTheme
import isel.pdm.droidmentor.screens.about.AboutActivity
import isel.pdm.droidmentor.screens.activechat.ActiveChatActivity
import isel.pdm.droidmentor.screens.chathistory.ChatHistoryActivity
import isel.pdm.droidmentor.screens.settings.SettingsActivity
import kotlinx.coroutines.launch

private const val LOG_TAG = "DroidMentor.TitleActivity"

/**
 * Hosts the Title screen, the app's entry point. When launched, it first asks [TitleViewModel]
 * where to start, and jumps straight to the last active chat if there is one.
 */
class TitleActivity : ComponentActivity() {

    private val viewModel: TitleViewModel by viewModels {
        TitleViewModel.factory(
            dependencies = application as DroidMentorApplication,
            // Missing from the launcher's intent, so the session is only restored on launch
            restoreSession = intent.getBooleanExtra(EXTRA_RESTORE_SESSION, true),
        )
    }

    companion object {
        /** Intent extra: whether to reopen the last active chat. Absent (= `true`) on launch. */
        private const val EXTRA_RESTORE_SESSION = "restoreSession"

        /**
         * Navigates back to the Title screen from inside the app. Never reopens the last active
         * chat: the user chose to come here.
         *
         * If a Title screen is already in the back stack, it is brought back and every screen
         * above it is closed, so going Title → Chat → Title doesn't pile up screens.
         *
         * @param origin the activity that is currently showing, used to start this one.
         */
        fun navigateFrom(origin: ComponentActivity) {
            val msg = Intent(origin, TitleActivity::class.java)
                .putExtra(EXTRA_RESTORE_SESSION, false)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            origin.startActivity(msg)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Log.v(LOG_TAG, "onCreate")
        enableEdgeToEdge()

        // Observa a decisão do ViewModel
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.destination.collect { destination ->
                    when (destination) {
                        is StartupDestination.ActiveChat -> {
                            // Salta direto para o chat ativo, ignorando a interface do title
                            ActiveChatActivity.navigateFrom(
                                origin = this@TitleActivity,
                                assembleLogo = false,
                                chatId = destination.chatId,
                            )
                            finish() // Remove o Title da stack
                        }
                        is StartupDestination.StayOnTitle -> {
                            // A app deve arrancar normalmente, por isso dá-se render ao ecrã
                            renderTitleScreen()
                        }
                    }
                }
            }
        }
    }

    private fun renderTitleScreen() {
        setContent {
            UserTheme {
                TitleScreen(
                    onStartChat = {
                        ActiveChatActivity.navigateFrom(
                            origin = this@TitleActivity,
                            assembleLogo = true,
                        )
                    },
                    onHistory = { ChatHistoryActivity.navigateFrom(this@TitleActivity) },
                    onSettings = { SettingsActivity.navigateFrom(this@TitleActivity) },
                    onAbout = { AboutActivity.navigateFrom(this@TitleActivity) },
                )
            }
        }
    }

    override fun onStart() {
        super.onStart()
        Log.v(LOG_TAG, "onStart")
    }

    override fun onStop() {
        super.onStop()
        Log.v(LOG_TAG, "onStop")
    }

    override fun onDestroy() {
        super.onDestroy()
        Log.v(LOG_TAG, "onDestroy")
    }
}