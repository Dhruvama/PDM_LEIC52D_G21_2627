package isel.pdm.droidmentor.adapters.gemini

import android.util.Log
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.client.statement.request
import io.ktor.http.HttpStatusCode
import isel.pdm.droidmentor.buildLogTag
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
import kotlinx.serialization.SerializationException
import java.io.IOException
import java.net.SocketTimeoutException
import kotlin.math.ceil

// The translation of the failures of the requests to Gemini into service exceptions, as required
// by the contracts. The messages and the logs carry only the HTTP status, the path and the types
// of the failures, never the API key or the body.

private val logTag = buildLogTag("GeminiFailures")

/** The reason in the body of Gemini's 400 responses when the API key is not valid. */
private const val INVALID_KEY_REASON = "API_KEY_INVALID"

// The quota ids of the 429 responses have no stable contract, so only their stable parts are looked for

/** Part of a quota id that tells the quota is daily. */
private const val DAILY_QUOTA = "PerDay"

/** Part of a quota id that tells the quota is per minute (requests or tokens). */
private const val PER_MINUTE_QUOTA = "PerMinute"

/** The quota value of a model that the key's plan does not include. */
private const val NO_QUOTA = "0"

/**
 * Translates this unsuccessful response into the corresponding service exception.
 *
 * Gemini answers an invalid key with 400 (with [INVALID_KEY_REASON] in the body), and a key
 * without permission with 403. Any other 400 is a malformed request, which is a bug in the app.
 *
 * Reading the body may itself fail, so call this where [toServiceFailure] also handles the
 * exceptions.
 */
internal suspend fun HttpResponse.toServiceException(): RemoteServiceException {
    val message = "Gemini request failed ($status)"
    val exception = when {
        status == HttpStatusCode.Unauthorized || status == HttpStatusCode.Forbidden ->
            InvalidApiKeyException(message)
        status == HttpStatusCode.BadRequest && INVALID_KEY_REASON in bodyAsText() ->
            InvalidApiKeyException(message)
        // The same status for very different limits: the body tells which one (see rateLimitFrom)
        status == HttpStatusCode.TooManyRequests -> decodeRateLimitResponse(bodyAsText(), message)
        // The paths are fixed by the app, so a 404 means the model in the path does not exist
        status == HttpStatusCode.NotFound -> ModelUnavailableException(message)
        status.value in 500..599 -> ServiceUnavailableException(message)
        else -> UnexpectedServiceException(message)
    }
    Log.w(logTag, "${call.request.url.encodedPath} failed with $status: ${exception::class.simpleName}")
    return exception
}

/**
 * Tells which limit a 429 response with the given [body] is about. Never fails: a body that
 * cannot be read gives [UnknownRateLimitException].
 *
 * Only the structured details of the body are read (see [GeminiErrorBody]), never its free-text
 * message, which changes without notice: which quota was exceeded (QuotaFailure) and how long to
 * wait (RetryInfo). Gemini does not send the Retry-After header, so RetryInfo is the only source
 * of the wait.
 *
 * When several quotas were exceeded at once, the one that takes longer to clear wins: no quota
 * for the model, then the daily one, then the per-minute one.
 *
 * @param body The body of the response (JSON).
 * @param message The message of the exception, with only technical detail (never the body).
 */
internal fun decodeRateLimitResponse(body: String, message: String): RateLimitedException {
    val error = try {
        geminiJson.decodeFromString<GeminiErrorBody>(body).error
    } catch (_: SerializationException) {
        // Not JSON, or not Gemini's error format
        return UnknownRateLimitException(message)
    }
    val violations = error.details.flatMap { it.violations }
    val quotaIds = violations.mapNotNull { it.quotaId }
    val retryAfter = error.details.firstNotNullOfOrNull { it.retryDelay?.toWholeSecondsOrNull() }
    return when {
        violations.any { it.quotaValue == NO_QUOTA } -> ModelNotInPlanException(message)
        quotaIds.any { DAILY_QUOTA in it } -> DailyQuotaExhaustedException(message)
        quotaIds.any { PER_MINUTE_QUOTA in it } -> PerMinuteLimitException(message, retryAfterSeconds = retryAfter)
        else -> UnknownRateLimitException(message, retryAfterSeconds = retryAfter)
    }
}

/** This duration in seconds ("36s", "36.5s") as whole seconds, rounded up, or `null` if it is not one. */
private fun String.toWholeSecondsOrNull(): Long? =
    removeSuffix("s").toDoubleOrNull()?.let { ceil(it).toLong() }

/**
 * Translates this error, thrown while sending a request or reading its response, into the
 * corresponding service exception. Errors that are not network failures (including coroutine
 * cancellation) and service exceptions are returned as is, so that they are rethrown.
 *
 * Timeouts are also [IOException]s, but mean that Gemini is slow, not that the device is offline.
 * Failing to connect in time counts as offline, since Gemini was never reached.
 */
internal fun Throwable.toServiceFailure(): Throwable {
    val failure = when (this) {
        is HttpRequestTimeoutException, is SocketTimeoutException ->
            RequestTimeoutException("Gemini took too long to answer", this)
        is IOException -> NoConnectivityException("Gemini could not be reached", this)
        else -> return this
    }
    // Only the types: the message of a network error may carry the request's details
    Log.w(logTag, "request failed with ${this::class.simpleName}: ${failure::class.simpleName}")
    return failure
}