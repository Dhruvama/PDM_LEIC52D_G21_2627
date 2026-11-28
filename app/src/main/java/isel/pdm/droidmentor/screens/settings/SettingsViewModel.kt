package isel.pdm.droidmentor.screens.settings

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import isel.pdm.droidmentor.DroidMentorApplication
import isel.pdm.droidmentor.buildLogTag
import isel.pdm.droidmentor.data.datastore.CredentialsRepository
import isel.pdm.droidmentor.data.datastore.MentorSettingsRepository
import isel.pdm.droidmentor.domain.settings.MentorSettings
import isel.pdm.droidmentor.ui.theme.AppColors
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Everything the Settings screen displays.
 */
data class SettingsScreenState(
    val colors: AppColors? = null,
    val topLinked: Boolean = true,
    val bottomLinked: Boolean = true,
    val loaded: Boolean = false,
    val mentor: MentorSettings = MentorSettings(),
)

/**
 * The part of the state that belongs only to this screen and changes in real-time
 * without hitting the disk (e.g. while dragging color sliders).
 */
private data class LocalSettingsState(
    val draftColors: AppColors? = null,
    val isEditingColors: Boolean = false, // True if the user is actively changing colors
    val topLinked: Boolean = true,
    val bottomLinked: Boolean = true
)

class SettingsViewModel(
    private val colorsRepository: AppColorsRepository,
    private val mentorSettingsRepository: MentorSettingsRepository,
    private val credentialsRepository: CredentialsRepository
) : ViewModel() {

    private val logTag = buildLogTag(this::class.java.simpleName)

    private val _local = MutableStateFlow(LocalSettingsState())

    /**
     * Combines the local UI state (draft colors, linking) with the persistent DataStore flows.
     */
    val state: StateFlow<SettingsScreenState> = combine(
        _local,
        colorsRepository.colors,
        mentorSettingsRepository.settings,
        credentialsRepository.apiKey
    ) { local, savedColors, savedMentor, savedKey ->
        val loadedMentorSettings = savedMentor.copy(apiKey = savedKey ?: "")

        // Se estivermos no modo de edição (isEditingColors), mostramos as "draftColors" do _local.
        // Caso contrário, mostramos o que está efetivamente guardado no repositório.
        val displayColors = if (local.isEditingColors) local.draftColors else savedColors

        // Atualizar as flags de linked na primeira vez que as cores carregam
        // ou se não houverem drafts.
        val topLink = if (local.isEditingColors) local.topLinked else (displayColors?.let { it.top.rawAccent == it.top.glow } ?: true)
        val bottomLink = if (local.isEditingColors) local.bottomLinked else (displayColors?.let { it.bottom.rawAccent == it.bottom.glow } ?: true)

        SettingsScreenState(
            colors = displayColors,
            topLinked = topLink,
            bottomLinked = bottomLink,
            loaded = true, // We assume true since the flow started emitting
            mentor = loadedMentorSettings
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000), // Mantém a subscrição ativa durante config changes
        initialValue = SettingsScreenState()
    )

    /** Changes the colors being edited, without saving (so the screen updates live). */
    fun changeColors(colors: AppColors) {
        _local.update { it.copy(draftColors = colors, isEditingColors = true) }
    }

    fun changeTopLinked(linked: Boolean) {
        _local.update { it.copy(topLinked = linked, isEditingColors = true) }
    }

    fun changeBottomLinked(linked: Boolean) {
        _local.update { it.copy(bottomLinked = linked, isEditingColors = true) }
    }

    /** Saves the colors currently being edited and exits draft mode. */
    fun saveColors() {
        val colorsToSave = _local.value.draftColors ?: return
        viewModelScope.launch {
            colorsRepository.save(colorsToSave)
            // Sai do modo de edição para que a UI passe a ler as cores do repositório novamente
            _local.update { it.copy(isEditingColors = false, draftColors = null) }
        }
    }

    fun applyPreset(preset: AppColors) {
        viewModelScope.launch {
            colorsRepository.save(preset)
            _local.update { it.copy(isEditingColors = false, draftColors = null) }
        }
    }

    fun useSystemColors() {
        viewModelScope.launch {
            colorsRepository.save(null)
            _local.update { it.copy(isEditingColors = false, draftColors = null) }
        }
    }

    fun updateMentorSettings(newSettings: MentorSettings) {
        viewModelScope.launch {
            mentorSettingsRepository.saveSettings(newSettings)
            if (newSettings.apiKey.isBlank()) {
                credentialsRepository.clear()
            } else {
                credentialsRepository.saveApiKey(newSettings.apiKey)
            }
        }
    }

    companion object {
        fun factory(app: DroidMentorApplication) = viewModelFactory {
            initializer {
                SettingsViewModel(
                    colorsRepository = app.appColorsRepository,
                    mentorSettingsRepository = app.mentorSettingsRepository,
                    credentialsRepository = app.credentialsRepository
                )
            }
        }
    }
}