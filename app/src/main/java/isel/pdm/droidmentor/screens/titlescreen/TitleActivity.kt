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

class TitleActivity : ComponentActivity() {

    private val viewModel: TitleViewModel by viewModels {
        TitleViewModel.factory(application as DroidMentorApplication)
    }

    companion object {
        fun navigateFrom(origin: ComponentActivity) {
            origin.startActivity(Intent(origin, TitleActivity::class.java))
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
                                // TODO: passar o ID da conversa via Intent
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