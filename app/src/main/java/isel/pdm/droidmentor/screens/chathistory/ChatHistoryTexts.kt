package isel.pdm.droidmentor.screens.chathistory

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import isel.pdm.droidmentor.R
import isel.pdm.droidmentor.domain.PersistenceException
import isel.pdm.droidmentor.domain.RecoverablePersistenceException
import isel.pdm.droidmentor.domain.UnrecoverablePersistenceException
import isel.pdm.droidmentor.domain.history.ChatSummary

// Domain values → text, shared by the Chat History screen and its components.

/** The title shown for [this] chat: its own, or "New chat" if it has none. */
@Composable
internal fun ChatSummary.displayTitle(): String = title ?: stringResource(R.string.new_chat)

/**
 * A hint on what the user can do about [this] failure to load the chats. It says what to do,
 * not the cause, since an unrecoverable failure can have many.
 *
 * @return The `R.string` id of the hint.
 */
@StringRes
internal fun PersistenceException.loadErrorTipRes(): Int =
    when (this) {
        is RecoverablePersistenceException -> R.string.chat_history_load_error_tip_recoverable
        is UnrecoverablePersistenceException -> R.string.chat_history_load_error_tip_unrecoverable
    }
