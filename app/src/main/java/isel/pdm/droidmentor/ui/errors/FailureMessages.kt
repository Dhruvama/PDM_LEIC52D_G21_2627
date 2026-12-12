package isel.pdm.droidmentor.ui.errors

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import isel.pdm.droidmentor.R
import isel.pdm.droidmentor.domain.chat.DailyQuotaExhaustedException
import isel.pdm.droidmentor.domain.chat.InvalidApiKeyException
import isel.pdm.droidmentor.domain.chat.ModelNotInPlanException
import isel.pdm.droidmentor.domain.chat.ModelUnavailableException
import isel.pdm.droidmentor.domain.chat.NoConnectivityException
import isel.pdm.droidmentor.domain.chat.PerMinuteLimitException
import isel.pdm.droidmentor.domain.chat.RateLimitedException
import isel.pdm.droidmentor.domain.chat.RemoteServiceException
import isel.pdm.droidmentor.domain.chat.RequestTimeoutException
import isel.pdm.droidmentor.domain.chat.ServiceUnavailableException
import isel.pdm.droidmentor.domain.chat.UnexpectedServiceException
import isel.pdm.droidmentor.domain.chat.UnknownRateLimitException

// The mapping remote service failure → message shown to the user, shared by the Active Chat and
// the Settings.
//
// The ViewModels keep the domain exception in their state and never hold UI text; the screen
// turns that exception into a string resource (messageRes / failureMessage), which Android then
// picks in the device's language (values/ = EN, values-pt/ = PT).

/**
 * Where a failure happened. The same failure can need a different message depending on what the
 * user was doing: an invalid key in the chat must send the user to the Settings, while in the
 * Settings it must tell them to check the key they just typed.
 */
enum class FailureContext {
    /** Asking the mentor for a reply in the Active Chat. */
    CHAT,

    /** Checking the API key typed in the Settings. */
    API_KEY_VALIDATION,
}

/**
 * The string resource with the message for this failure, in the given [context].
 *
 * Returns a resource id instead of the text so it can be used outside composition and tested
 * without Android (the ids are plain `Int`s); [failureMessage] resolves it in the UI.
 * Being a `when` over a sealed class, adding a new failure without a message does not compile.
 *
 * @param context Where the failure happened. Defaults to [FailureContext.CHAT].
 * @return The `R.string` id of the message.
 */
@StringRes
fun RemoteServiceException.messageRes(context: FailureContext = FailureContext.CHAT): Int =
    when (context) {
        FailureContext.CHAT -> chatMessageRes()
        FailureContext.API_KEY_VALIDATION -> keyValidationMessageRes()
    }

/**
 * The message for [error] in the given [context], in the device's language (PT or EN).
 *
 * @param error Why the request to the service failed.
 * @param context Where the failure happened. Defaults to [FailureContext.CHAT].
 * @return The text to show, ready to be passed to a banner or a `Text`.
 */
@Composable
fun failureMessage(error: RemoteServiceException, context: FailureContext = FailureContext.CHAT): String =
    stringResource(error.messageRes(context))

/**
 * The message of this failure while asking the mentor for a reply.
 * Timeouts are shown as a server error: for the user, both mean "Gemini didn't answer, try again".
 */
@StringRes
private fun RemoteServiceException.chatMessageRes(): Int =
    when (this) {
        is PerMinuteLimitException -> R.string.failure_rate_limited_per_minute
        is DailyQuotaExhaustedException -> R.string.failure_daily_quota_exhausted
        is ModelNotInPlanException -> R.string.failure_model_not_in_plan
        is UnknownRateLimitException -> R.string.failure_rate_limited
        is ServiceUnavailableException, is RequestTimeoutException -> R.string.failure_server_error
        is InvalidApiKeyException -> R.string.failure_invalid_key
        is NoConnectivityException -> R.string.failure_no_connection
        is ModelUnavailableException -> R.string.failure_model_unavailable
        is UnexpectedServiceException -> R.string.failure_unknown
    }

/**
 * The message of this failure while checking the API key. Only the failures whose chat message
 * does not fit the Settings get their own text; the others reuse the chat's.
 */
@StringRes
private fun RemoteServiceException.keyValidationMessageRes(): Int =
    when (this) {
        is InvalidApiKeyException -> R.string.key_validation_failure_invalid_key
        is NoConnectivityException -> R.string.key_validation_failure_no_connection
        is RateLimitedException,
        is ServiceUnavailableException,
        is RequestTimeoutException,
        is ModelUnavailableException,
        is UnexpectedServiceException -> chatMessageRes()
    }
