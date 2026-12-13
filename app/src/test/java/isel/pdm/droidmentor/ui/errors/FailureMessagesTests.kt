package isel.pdm.droidmentor.ui.errors

import isel.pdm.droidmentor.R
import isel.pdm.droidmentor.domain.chat.DailyQuotaExhaustedException
import isel.pdm.droidmentor.domain.chat.InvalidApiKeyException
import isel.pdm.droidmentor.domain.chat.ModelNotInPlanException
import isel.pdm.droidmentor.domain.chat.ModelUnavailableException
import isel.pdm.droidmentor.domain.chat.NoConnectivityException
import isel.pdm.droidmentor.domain.chat.PerMinuteLimitException
import isel.pdm.droidmentor.domain.chat.RemoteServiceException
import isel.pdm.droidmentor.domain.chat.RequestTimeoutException
import isel.pdm.droidmentor.domain.chat.ServiceUnavailableException
import isel.pdm.droidmentor.domain.chat.UnexpectedServiceException
import isel.pdm.droidmentor.domain.chat.UnknownRateLimitException
import org.junit.Test
import kotlin.test.assertEquals

/** The mapping remote service failure → message ([messageRes]), in each [FailureContext]. */
class FailureMessagesTests {

    /** One instance of every remote service failure. */
    private val everyFailure: List<RemoteServiceException> = listOf(
        InvalidApiKeyException(),
        PerMinuteLimitException(),
        DailyQuotaExhaustedException(),
        ModelNotInPlanException(),
        UnknownRateLimitException(),
        ServiceUnavailableException(),
        RequestTimeoutException(),
        NoConnectivityException(),
        ModelUnavailableException(),
        UnexpectedServiceException(),
    )

    // In the chat

    @Test
    fun `each failure in the chat has its own message`() {
        val expected = mapOf(
            InvalidApiKeyException::class to R.string.failure_invalid_key,
            PerMinuteLimitException::class to R.string.failure_rate_limited_per_minute,
            DailyQuotaExhaustedException::class to R.string.failure_daily_quota_exhausted,
            ModelNotInPlanException::class to R.string.failure_model_not_in_plan,
            UnknownRateLimitException::class to R.string.failure_rate_limited,
            ServiceUnavailableException::class to R.string.failure_server_error,
            RequestTimeoutException::class to R.string.failure_server_error,
            NoConnectivityException::class to R.string.failure_no_connection,
            ModelUnavailableException::class to R.string.failure_model_unavailable,
            UnexpectedServiceException::class to R.string.failure_unknown,
        )

        everyFailure.forEach { failure ->
            assertEquals(expected[failure::class], failure.messageRes(FailureContext.CHAT), "${failure::class.simpleName}")
        }
    }

    @Test
    fun `the chat is the default context`() {
        everyFailure.forEach { failure ->
            assertEquals(failure.messageRes(FailureContext.CHAT), failure.messageRes(), "${failure::class.simpleName}")
        }
    }

    @Test
    fun `a timeout is shown as a server error`() {
        assertEquals(
            ServiceUnavailableException().messageRes(),
            RequestTimeoutException().messageRes(),
        )
    }

    // In the validation of the API key

    @Test
    fun `an invalid key in the settings tells the user to check the key typed`() {
        assertEquals(
            R.string.key_validation_failure_invalid_key,
            InvalidApiKeyException().messageRes(FailureContext.API_KEY_VALIDATION),
        )
    }

    @Test
    fun `no connection in the settings has its own message`() {
        assertEquals(
            R.string.key_validation_failure_no_connection,
            NoConnectivityException().messageRes(FailureContext.API_KEY_VALIDATION),
        )
    }

    @Test
    fun `the other failures in the settings reuse the chat's message`() {
        val reused = listOf(
            PerMinuteLimitException(),
            DailyQuotaExhaustedException(),
            ModelNotInPlanException(),
            UnknownRateLimitException(),
            ServiceUnavailableException(),
            RequestTimeoutException(),
            ModelUnavailableException(),
            UnexpectedServiceException(),
        )

        reused.forEach { failure ->
            assertEquals(
                failure.messageRes(FailureContext.CHAT),
                failure.messageRes(FailureContext.API_KEY_VALIDATION),
                "${failure::class.simpleName}",
            )
        }
    }
}
