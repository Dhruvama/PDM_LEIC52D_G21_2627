package isel.pdm.droidmentor.adapters.gemini

import android.util.Log
import io.ktor.client.HttpClient
import io.ktor.client.HttpClientConfig
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.plugins.HttpRequestRetry
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.plugins.HttpTimeout
import io.ktor.http.encodedPath
import isel.pdm.droidmentor.buildLogTag
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json
import java.io.IOException
import kotlin.time.Duration.Companion.milliseconds

/** Base URL of the Gemini REST API. */
internal const val GEMINI_BASE_URL = "https://generativelanguage.googleapis.com/v1beta"

/** Header that carries the API key. The key is never put in the URL, so it doesn't end up in logs. */
internal const val GEMINI_API_KEY_HEADER = "x-goog-api-key"

/**
 * The JSON configuration used for Gemini requests and responses. Only the fields used by the app
 * are declared in the DTOs, so the remaining ones are ignored.
 */
internal val geminiJson = Json { ignoreUnknownKeys = true }

/** The maximum number of retries of a request that failed with a transient error. */
internal const val GEMINI_MAX_RETRIES = 2

/** How long establishing a connection may take, in each attempt, before it is considered failed. */
internal const val GEMINI_CONNECT_TIMEOUT_MILLIS = 10_000L

/**
 * How long a request may take, in each attempt, from sending it to receiving the whole response.
 * Used by the requests that are not streamed (e.g. the validation of the API key); the streamed
 * replies have their own timeouts.
 */
internal const val GEMINI_REQUEST_TIMEOUT_MILLIS = 60_000L

/**
 * How long a streamed request may take in all, from sending it to receiving the last piece of
 * the reply (see [GeminiApi.postStream]). Longer than [GEMINI_REQUEST_TIMEOUT_MILLIS], since a
 * long reply keeps arriving for a while; it only stops a stream that never ends.
 */
internal const val GEMINI_STREAM_REQUEST_TIMEOUT_MILLIS = 300_000L

/**
 * How long a streamed request may go without receiving anything (the first piece, or the next
 * one) before it is considered failed. Long, because the model may think for a while before
 * writing the first piece (longer with the Pro model).
 */
internal const val GEMINI_STREAM_SOCKET_TIMEOUT_MILLIS = 60_000L

/**
 * Creates the HTTP client used to access Gemini. Meant to be shared by everything that talks to
 * Gemini (the mentor's replies and the validation of the API key), created once in the
 * Application.
 *
 * The client includes the following resilience measures, through Ktor plugins:
 * - Retries ([HttpRequestRetry]): requests that fail with a transient error (5xx responses and
 * network errors) are retried up to [GEMINI_MAX_RETRIES] times, with an exponential delay between
 * attempts. 429 is not retried: Gemini's limits are per minute or per day, so a retry a few
 * seconds later would fail again. Timeouts are not retried either: a request that took too long
 * would most likely take as long again, and the user would wait minutes for an error.
 * - Timeouts ([HttpTimeout]): installed after the retries, so each attempt has its own timeout.
 *
 * The API key is not handled here: [GeminiApi] sends it on each request (see
 * [GEMINI_API_KEY_HEADER]), so a key changed in the settings is used at once.
 *
 * @param engine The HTTP engine (OkHttp in the app, MockEngine in tests).
 * @param retryDelay The function used to wait between retries. Meant to be replaced in tests.
 */
fun createGeminiHttpClient(
    engine: HttpClientEngine,
    retryDelay: suspend (millis: Long) -> Unit = { delay(it.milliseconds) },
): HttpClient = HttpClient(engine) {
    // Responses are not turned into exceptions: their status is translated by GeminiApi
    expectSuccess = false
    installRetries(retryDelay)
    installTimeouts()
}

/**
 * Retries requests that fail with a transient error (5xx responses and network errors) up to
 * [GEMINI_MAX_RETRIES] times, with an exponential delay between attempts.
 *
 * 429 is not retried: Gemini's limits are per minute or per day, so a retry a few seconds later
 * would fail again. Timeouts are not retried either: a request that took too long would most
 * likely take as long again, and the user would wait minutes for an error.
 */
private fun HttpClientConfig<*>.installRetries(retryDelay: suspend (millis: Long) -> Unit) {
    install(HttpRequestRetry) {
        retryIf(maxRetries = GEMINI_MAX_RETRIES) { _, response -> response.status.value in 500..599 }
        retryOnExceptionIf(maxRetries = GEMINI_MAX_RETRIES) { _, cause -> cause.isRetryableNetworkError() }
        exponentialDelay(baseDelayMs = 500, maxDelayMs = 4_000, randomizationMs = 250)
        delay(retryDelay)
        modifyRequest { request ->
            if (retryCount > 0)
                Log.i(logTag, "retrying ${request.url.encodedPath} ($retryCount of $GEMINI_MAX_RETRIES)")
        }
    }
}

private val logTag = buildLogTag("GeminiHttpClient")

/** Limits how long connecting and each attempt of a request may take. */
private fun HttpClientConfig<*>.installTimeouts() {
    install(HttpTimeout) {
        connectTimeoutMillis = GEMINI_CONNECT_TIMEOUT_MILLIS
        requestTimeoutMillis = GEMINI_REQUEST_TIMEOUT_MILLIS
    }
}

/**
 * Whether this exception, thrown while sending a request, is a network error worth retrying.
 * The [HttpTimeout] plugin reports a timeout by cancelling the request, so it may arrive as the
 * cause of a [CancellationException], which is unwrapped. Other cancellations (e.g. the user
 * leaving the screen) and request timeouts (see [createGeminiHttpClient]) are not retried.
 */
private fun Throwable.isRetryableNetworkError(): Boolean {
    var exception: Throwable = this
    while (exception is CancellationException) {
        exception = exception.cause ?: return false
    }
    return exception is IOException && exception !is HttpRequestTimeoutException
}
