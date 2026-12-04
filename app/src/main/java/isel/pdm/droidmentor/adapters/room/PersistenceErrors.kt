package isel.pdm.droidmentor.adapters.room

import android.database.sqlite.SQLiteDatabaseLockedException
import android.database.sqlite.SQLiteException
import isel.pdm.droidmentor.domain.PersistenceException
import isel.pdm.droidmentor.domain.RecoverablePersistenceException
import isel.pdm.droidmentor.domain.UnrecoverablePersistenceException

// The translation of the errors of the Room repositories into persistence exceptions, as required
// by the repositories' contracts: the database being locked is considered recoverable, while any
// other database error, or corrupted stored data, is considered unrecoverable.

/**
 * Translates the given error into the corresponding persistence exception. Errors that are not
 * related to persistence (including coroutine cancellation) are returned as is, so that they are
 * rethrown.
 */
internal fun translate(error: Throwable, errorMessage: String): Throwable = when (error) {
    is PersistenceException -> error
    is SQLiteDatabaseLockedException -> RecoverablePersistenceException(errorMessage, error)
    is SQLiteException -> UnrecoverablePersistenceException(errorMessage, error)
    // Thrown by the Converters when the stored data is corrupted (e.g. an unknown author)
    is IllegalArgumentException -> UnrecoverablePersistenceException(errorMessage, error)
    else -> error
}

/**
 * Executes the given block, translating its errors into persistence exceptions (see [translate]).
 */
internal suspend fun <T> translatingErrors(errorMessage: String, block: suspend () -> T): T =
    try {
        block()
    } catch (e: Exception) {
        throw translate(e, errorMessage)
    }
