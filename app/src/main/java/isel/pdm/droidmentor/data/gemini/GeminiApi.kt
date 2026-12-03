package isel.pdm.droidmentor.data.gemini

import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import isel.pdm.droidmentor.domain.chat.InvalidApiKeyException
import isel.pdm.droidmentor.domain.chat.NoConnectivityException
import isel.pdm.droidmentor.domain.chat.RateLimitedException
import isel.pdm.droidmentor.domain.chat.RemoteServiceException
import isel.pdm.droidmentor.domain.chat.RequestTimeoutException
import isel.pdm.droidmentor.domain.chat.ServiceUnavailableException
import isel.pdm.droidmentor.domain.chat.UnexpectedServiceException
import isel.pdm.droidmentor.domain.settings.ApiKeyRules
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
     * Sends [body] (JSON) to the given [path] with a POST.
     * @param path The path after the base URL (e.g. "models/gemini-2.5-flash:generateContent").
     * @param apiKey The API key to send.
     * @return The response's body (JSON).
     * @throws RemoteServiceException If the request fails.
     */
    suspend fun post(path: String, apiKey: String, body: String): String =
        execute(apiKey) {
            send(HttpMethod.Post, path, apiKey) {
                contentType(ContentType.Application.Json)
                setBody(body)
            }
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

    /**
     * Sends a request with the given [method] to [path], with the API key in its header (never in
     * the URL, so it doesn't end up in logs). [configure] adds what is specific to the request.
     */
    private suspend fun send(
        method: HttpMethod,
        path: String,
        apiKey: String,
        configure: HttpRequestBuilder.() -> Unit = {},
    ): HttpResponse =
        client.request("$GEMINI_BASE_URL/$path") {
            this.method = method
            header(GEMINI_API_KEY_HEADER, apiKey)
            configure()
        }

    /**
     * Runs the request made by [request] and returns the body of its response, translating every
     * failure. A key that cannot be valid is rejected without sending anything.
     */
    private suspend fun execute(apiKey: String, request: suspend () -> HttpResponse): String {
        if (!ApiKeyRules.isNotEmpty(apiKey)) throw InvalidApiKeyException("The API key cannot be empty")
        try {
            val response = request()
            if (!response.status.isSuccess())
                throw response.toRemoteServiceException()
            return response.bodyAsText()
        } catch (e: HttpRequestTimeoutException) {
            // Before IOException: a timeout is also an IOException, but means "too slow", not "offline"
            throw RequestTimeoutException("Gemini took too long to answer", e)
        } catch (e: IOException) {
            throw NoConnectivityException("Gemini could not be reached", e)
        }
    }
}

/**
 * Translates this unsuccessful response into the corresponding service exception. The message
 * carries only the status, never the API key.
 *
 * Gemini answers an invalid key with 400 (reason API_KEY_INVALID in the body), and a key without
 * permission with 403. Any other 400 is a malformed request, which is a bug.
 *
 * TODO: replace with the failure mapping function published by Dhruva (phase 3).
 */
private suspend fun HttpResponse.toRemoteServiceException(): RemoteServiceException {
    val message = "Gemini request failed ($status)"
    return when {
        status == HttpStatusCode.Unauthorized || status == HttpStatusCode.Forbidden ->
            InvalidApiKeyException(message)
        status == HttpStatusCode.BadRequest && "API_KEY_INVALID" in bodyAsText() ->
            InvalidApiKeyException(message)
        status == HttpStatusCode.TooManyRequests ->
            RateLimitedException(message, retryAfterSeconds = headers[HttpHeaders.RetryAfter]?.toLongOrNull())
        status.value in 500..599 -> ServiceUnavailableException(message)
        else -> UnexpectedServiceException(message)
    }
}
