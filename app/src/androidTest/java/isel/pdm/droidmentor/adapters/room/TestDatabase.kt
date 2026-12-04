package isel.pdm.droidmentor.adapters.room

import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry

/** Creates an empty [AppDatabase], in memory, to test the DAOs and the Room repositories. */
fun createTestDatabase(): AppDatabase = Room.inMemoryDatabaseBuilder(
    InstrumentationRegistry.getInstrumentation().targetContext,
    AppDatabase::class.java,
).build()
