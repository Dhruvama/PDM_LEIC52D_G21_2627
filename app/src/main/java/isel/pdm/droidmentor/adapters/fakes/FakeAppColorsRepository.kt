package isel.pdm.droidmentor.adapters.fakes

import isel.pdm.droidmentor.ui.theme.AppColors
import isel.pdm.droidmentor.ui.theme.AppColorsRepository
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.onStart
import kotlin.time.Duration.Companion.milliseconds

/**
 * A fake implementation of the [AppColorsRepository] interface, keeping the colors in memory.
 *
 * It is meant to be used only during development and in tests, confined to the main thread.
 *
 * @param initialColors The colors saved when the repository is created (`null`: none).
 */
class FakeAppColorsRepository(initialColors: AppColors? = null) : AppColorsRepository {

    private val saved = MutableStateFlow(initialColors)

    override val colors: Flow<AppColors?> = saved
        .onStart { delay(100.milliseconds) } // Simulate reading from the data store

    override suspend fun save(colors: AppColors?) {
        delay(100.milliseconds) // Simulate writing to the data store
        saved.value = colors
    }
}
