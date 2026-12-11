package isel.pdm.droidmentor.screens.activechat

import androidx.annotation.StringRes
import isel.pdm.droidmentor.R
import isel.pdm.droidmentor.ui.errors.FailureContext
import isel.pdm.droidmentor.ui.errors.messageRes

// Domain values → text, shared by the Active Chat screen and its components.

/**
 * The message of the error banner for [this] failure. A failure of the service gets the message
 * of its cause (see [messageRes]); the storage and the image failures get a generic one, since
 * the user can only try again.
 *
 * @return The `R.string` id of the message.
 */
@StringRes
internal fun ChatStatus.Failed.messageRes(): Int =
    when (this) {
        is ChatStatus.Failed.Service -> error.messageRes(FailureContext.CHAT)
        is ChatStatus.Failed.Storage -> R.string.failure_unknown
        is ChatStatus.Failed.Image -> R.string.failure_unknown
    }
