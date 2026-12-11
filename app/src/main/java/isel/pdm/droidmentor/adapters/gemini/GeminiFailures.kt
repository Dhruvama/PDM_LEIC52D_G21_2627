package isel.pdm.droidmentor.adapters.gemini

import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import isel.pdm.droidmentor.domain.chat.InvalidApiKeyException
import isel.pdm.droidmentor.domain.chat.ModelUnavailableException
import isel.pdm.droidmentor.domain.chat.NoConnectivityException
import isel.pdm.droidmentor.domain.chat.RateLimitedException
import isel.pdm.droidmentor.domain.chat.RemoteServiceException
import isel.pdm.droidmentor.domain.chat.RequestTimeoutException
import isel.pdm.droidmentor.domain.chat.ServiceUnavailableException
import isel.pdm.droidmentor.domain.chat.UnexpectedServiceException
import java.io.IOException
import java.net.SocketTimeoutException

// The translation of the failures of the requests to Gemini into service exceptions, as required
// by the contracts. The messages carry only the HTTP status, never the API key or the body.

/** The reason in the body of Gemini's 400 responses when the API key is not valid. */
private const val INVALID_KEY_REASON = "API_KEY_INVALID"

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
    return when {
        status == HttpStatusCode.Unauthorized || status == HttpStatusCode.Forbidden ->
            InvalidApiKeyException(message)
        status == HttpStatusCode.BadRequest && INVALID_KEY_REASON in bodyAsText() ->
            InvalidApiKeyException(message)
        status == HttpStatusCode.TooManyRequests ->
            RateLimitedException(message, retryAfterSeconds = headers[HttpHeaders.RetryAfter]?.toLongOrNull())
        // The paths are fixed by the app, so a 404 means the model in the path does not exist
        status == HttpStatusCode.NotFound -> ModelUnavailableException(message)
        status.value in 500..599 -> ServiceUnavailableException(message)
        else -> UnexpectedServiceException(message)
    }
}

/**
 * Translates this error, thrown while sending a request or reading its response, into the
 * corresponding service exception. Errors that are not network failures (including coroutine
 * cancellation) and service exceptions are returned as is, so that they are rethrown.
 *
 * Timeouts are also [IOException]s, but mean that Gemini is slow, not that the device is offline.
 * Failing to connect in time counts as offline, since Gemini was never reached.
 */
internal fun Throwable.toServiceFailure(): Throwable = when (this) {
    is HttpRequestTimeoutException, is SocketTimeoutException ->
        RequestTimeoutException("Gemini took too long to answer", this)
    is IOException -> NoConnectivityException("Gemini could not be reached", this)
    else -> this
}