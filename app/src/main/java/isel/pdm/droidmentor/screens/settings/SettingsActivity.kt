package isel.pdm.droidmentor.screens.settings

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.core.net.toUri
import isel.pdm.droidmentor.DependenciesContainer
import isel.pdm.droidmentor.buildLogTag

private const val API_KEY_URL = "https://aistudio.google.com/apikey"

class SettingsActivity : ComponentActivity() {

    /**
     * The dependencies to be used.
     */
    private val dependencies: DependenciesContainer by lazy {
        application as DependenciesContainer
    }

    private val viewModel: SettingsViewModel by viewModels {
        SettingsViewModel.factory(
            colorsRepository = dependencies.appColorsRepository,
            mentorSettingsRepository = dependencies.mentorSettingsRepository,
            credentialsRepository = dependencies.credentialsRepository,
            apiKeyValidator = dependencies.apiKeyValidator,
        )
    }
    private val logTag = buildLogTag(this::class.java.simpleName)

    companion object {
        fun navigateFrom(origin: ComponentActivity) {
            val msg = Intent(origin, SettingsActivity::class.java)
            origin.startActivity(msg)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Log.v(logTag, "onCreate() on ${hashCode()}")
        enableEdgeToEdge()
        setContent {
            SettingsScreen(
                viewModel = viewModel,
                onGetApiKey = { openApiKeyPage() },
                onBack = { finish() },
            )
        }
    }

    override fun onStart() {
        super.onStart()
        Log.v(logTag, "onStart() on ${hashCode()}")
    }

    override fun onStop() {
        super.onStop()
        Log.v(logTag, "onStop() on ${hashCode()}")
    }

    override fun onDestroy() {
        super.onDestroy()
        Log.v(logTag, "onDestroy() on ${hashCode()}")
    }
}

private fun Context.openApiKeyPage() {
    try {
        startActivity(Intent(Intent.ACTION_VIEW, API_KEY_URL.toUri()))
    } catch (e: Exception) {
        Log.e("SettingsActivity", "Couldnt open the API key page: ${e.message}")
    }
}