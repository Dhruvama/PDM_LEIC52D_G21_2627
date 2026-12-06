package isel.pdm.droidmentor.ui.errors

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import isel.pdm.droidmentor.R
import isel.pdm.droidmentor.domain.chat.FailureReason
import isel.pdm.droidmentor.domain.chat.InvalidApiKeyException
import isel.pdm.droidmentor.domain.chat.NoConnectivityException
import isel.pdm.droidmentor.domain.chat.RateLimitedException
import isel.pdm.droidmentor.domain.chat.RemoteServiceException
import isel.pdm.droidmentor.domain.chat.RequestTimeoutException
import isel.pdm.droidmentor.domain.chat.ServiceUnavailableException
import isel.pdm.droidmentor.domain.chat.UnexpectedServiceException

// The mapping failure → message shown to the user, shared by the Active Chat and the Settings.
//
// It is done in two steps, so the ViewModels never hold UI text:
// 1. The ViewModel turns the exception it caught into a FailureReason (toFailureReason).
// 2. The screen turns that FailureReason into a string resource (messageRes / failureMessage),
//    which Android then picks in the device's language (values/ = EN, values-pt/ = PT).

/**
 * Where a failure happened. The same [FailureReason] can need a different message depending on
 * what the user was doing: an invalid key in the chat must send the user to the Settings, while
 * in the Settings it must tell them to check the key they just typed.
 */
enum class FailureContext {
    /** Asking the mentor for a reply in the Active Chat. */
    CHAT,

    /** Checking the API key typed in the Settings. */
    API_KEY_VALIDATION,
}

/**
 * The [FailureReason] shown to the user for this service failure.
 *
 * Timeouts are shown as a server error: for the user, both mean "Gemini didn't answer, try again".
 * Being a `when` over a sealed class, adding a new failure without mapping it does not compile.
 */
fun RemoteServiceException.toFailureReason(): FailureReason =
    when (this) {
        is InvalidApiKeyException -> FailureReason.INVALID_KEY
        is RateLimitedException -> FailureReason.RATE_LIMITED
        is ServiceUnavailableException, is RequestTimeoutException -> FailureReason.SERVER_ERROR
        is NoConnectivityException -> FailureReason.NO_CONNECTION
        is UnexpectedServiceException -> FailureReason.UNKNOWN
    }

/**
 * The string resource with the message for this failure, in the given [context].
 *
 * Returns a resource id instead of the text so it can be used outside composition and tested
 * without Android (the ids are plain `Int`s); [failureMessage] resolves it in the UI.
 *
 * @param context Where the failure happened. Defaults to [FailureContext.CHAT].
 * @return The `R.string` id of the message.
 */
@StringRes
fun FailureReason.messageRes(context: FailureContext = FailureContext.CHAT): Int =
    when (context) {
        FailureContext.CHAT -> chatMessageRes()
        FailureContext.API_KEY_VALIDATION -> keyValidationMessageRes()
    }

/**
 * The message for [reason] in the given [context], in the device's language (PT or EN).
 *
 * @param reason Why the operation failed.
 * @param context Where the failure happened. Defaults to [FailureContext.CHAT].
 * @return The text to show, ready to be passed to a banner or a `Text`.
 */
@Composable
fun failureMessage(reason: FailureReason, context: FailureContext = FailureContext.CHAT): String =
    stringResource(reason.messageRes(context))

/** The message of this failure while asking the mentor for a reply. */
@StringRes
private fun FailureReason.chatMessageRes(): Int =
    when (this) {
        FailureReason.RATE_LIMITED -> R.string.failure_rate_limited
        FailureReason.SERVER_ERROR -> R.string.failure_server_error
        FailureReason.INVALID_KEY -> R.string.failure_invalid_key
        FailureReason.NO_CONNECTION -> R.string.failure_no_connection
        FailureReason.UNKNOWN -> R.string.failure_unknown
    }

/**
 * The message of this failure while checking the API key. Only the reasons whose chat message
 * does not fit the Settings get their own text; the others reuse the chat's.
 */
@StringRes
private fun FailureReason.keyValidationMessageRes(): Int =
    when (this) {
        FailureReason.INVALID_KEY -> R.string.key_validation_failure_invalid_key
        FailureReason.NO_CONNECTION -> R.string.key_validation_failure_no_connection
        FailureReason.RATE_LIMITED,
        FailureReason.SERVER_ERROR,
        FailureReason.UNKNOWN -> chatMessageRes()
    }
