package isel.pdm.droidmentor.adapters.gemini

import io.ktor.client.HttpClient
import io.ktor.client.plugins.timeout
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.accept
import io.ktor.client.request.header
import io.ktor.client.request.prepareRequest
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.HttpStatement
import io.ktor.client.statement.bodyAsChannel
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpMethod
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import isel.pdm.droidmentor.domain.chat.InvalidApiKeyException
import isel.pdm.droidmentor.domain.chat.RemoteServiceException
import isel.pdm.droidmentor.domain.settings.ApiKeyRules
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import java.io.IOException

/**
 * Sends requests to the Gemini REST API, translating every failure into a
 * [RemoteServiceException], as required by the contracts. Meant to be shared by everything that
 * talks to Gemini: the mentor's replies ([GeminiLlmProviderService]) and the validation of the
 * API key.
 *
 * The failures are only translated after the resilience measures of the [client] have run (see
 * [createGeminiHttpClient]), that is, once the retries are exhausted.
 *
 * The API key is a parameter of each request, not read here, because the key being validated
 * in the settings is not saved yet.
 *
 * @param client The HTTP client, created with [createGeminiHttpClient].
 */
class GeminiApi(private val client: HttpClient) {

    /**
     * Sends [body] (JSON) to the given [path] with a POST, and reads the response as it arrives,
     * as Server-Sent Events (see [forEachSseData]).
     *
     * The flow is cold: the request is sent when it is collected. It emits the data of each event
     * (JSON), in order, and completes when Gemini closes the response.
     *
     * A response with an error status fails before emitting anything, and is retried like any
     * other request (see [createGeminiHttpClient]). A failure in the middle of the response is not
     * retried: the events already emitted cannot be taken back.
     *
     * Instead of the client's timeouts, the request may take up to
     * [GEMINI_STREAM_REQUEST_TIMEOUT_MILLIS] in all, and up to
     * [GEMINI_STREAM_SOCKET_TIMEOUT_MILLIS] without receiving anything.
     *
     * @param path The path after the base URL, with the query that asks for SSE
     * (e.g. "models/gemini-flash-latest:streamGenerateContent?alt=sse").
     * @param apiKey The API key to send.
     * @return The data of each event of the response.
     * Fails with [RemoteServiceException] if the request fails.
     */
    fun postStream(path: String, apiKey: String, body: String): Flow<String> =
        flow {
            checkApiKey(apiKey)
            streamRequest(path, apiKey, body)
                .execute { res ->
                    res.requireSuccess()
                    emitAll(res.bodyAsChannel().sseData())
                }
        }.catch { e ->
            // Only the errors of the request reach here, not the ones of the collector
            // Timeouts are IOExceptions too: toServiceFailure tells them apart from being offline
            throw e.toServiceFailure()
        }

    /**
     * Gets the given [path] with a GET.
     * @param path The path after the base URL (e.g. "models").
     * @param apiKey The API key to send.
     * @return The response's body (JSON).
     * @throws RemoteServiceException If the request fails.
     */
    suspend fun get(path: String, apiKey: String): String =
        execute(apiKey) { send(HttpMethod.Get, path, apiKey) }

    //------------------------------------- SUPPORT FUNCTIONS ------------------------------------//

    /**
     * Sends a request with the given [method] to [path], with the API key in its header (see
     * [target]). [configure] adds what is specific to the request.
     */
    private suspend fun send(
        method: HttpMethod,
        path: String,
        apiKey: String,
        configure: HttpRequestBuilder.() -> Unit = {},
    ): HttpResponse =
        client.request(urlOf(path)) {
            target(method, apiKey)
            configure()
        }

    /**
     * Makes this request use the given [method] and carry the API key in its header (never in the
     * URL, so it doesn't end up in logs).
     */
    private fun HttpRequestBuilder.target(method: HttpMethod, apiKey: String) {
        this.method = method
        header(GEMINI_API_KEY_HEADER, apiKey)
    }

    /** Rejects, without sending anything, a key that cannot be valid. */
    private fun checkApiKey(apiKey: String) {
        if (!ApiKeyRules.isNotEmpty(apiKey)) throw InvalidApiKeyException("The API key cannot be empty")
    }

    /**
     * Runs the request made by [request] and returns the body of its response, translating every
     * failure with [toServiceException] and [toServiceFailure]. A key that cannot be valid is
     * rejected without sending anything.
     */
    private suspend fun execute(apiKey: String, request: suspend () -> HttpResponse): String {
        checkApiKey(apiKey)
        try {
            val response = request()
            if (!response.status.isSuccess())
                throw response.toServiceException()
            return response.bodyAsText()
        } catch (e: IOException) {
            // Timeouts are IOExceptions too: toServiceFailure tells them apart from being offline
            throw e.toServiceFailure()
        }
    }

    /** The full URL of the given [path]. */
    private fun urlOf(path: String): String = "$GEMINI_BASE_URL/$path"

    /** The POST of [body] to [path] that asks for Server-Sent Events, ready to be executed. */
    private suspend fun streamRequest(path: String, apiKey: String, body: String): HttpStatement =
        client.prepareRequest(urlOf(path)) {
            target(HttpMethod.Post, apiKey)
            contentType(ContentType.Application.Json)
            accept(ContentType.Text.EventStream)
            streamTimeouts()
            setBody(body)
        }

    /**
     * Replaces the client's timeouts for a streamed response: it may take up to
     * [GEMINI_STREAM_REQUEST_TIMEOUT_MILLIS] in all, and up to
     * [GEMINI_STREAM_SOCKET_TIMEOUT_MILLIS] without receiving anything.
     */
    private fun HttpRequestBuilder.streamTimeouts() {
        timeout {
            requestTimeoutMillis = GEMINI_STREAM_REQUEST_TIMEOUT_MILLIS
            socketTimeoutMillis = GEMINI_STREAM_SOCKET_TIMEOUT_MILLIS
        }
    }

    /** Fails with the matching service exception if this response has an error status. */
    private suspend fun HttpResponse.requireSuccess() {
        if (!status.isSuccess()) throw toServiceException()
    }
}