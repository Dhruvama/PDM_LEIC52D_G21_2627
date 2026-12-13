package isel.pdm.droidmentor.adapters.gemini

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import isel.pdm.droidmentor.domain.chat.InvalidApiKeyException
import isel.pdm.droidmentor.domain.chat.NoConnectivityException
import isel.pdm.droidmentor.domain.chat.PerMinuteLimitException
import isel.pdm.droidmentor.domain.chat.RequestTimeoutException
import isel.pdm.droidmentor.domain.chat.ServiceUnavailableException
import isel.pdm.droidmentor.domain.chat.UnexpectedServiceException
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.io.IOException
import java.net.SocketTimeoutException
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

/** Validation of the API key against Gemini ([ApiKeyValidator]), with a mock HTTP engine. */
class ApiKeyValidatorTests {

    private val key = "AIza-test-key"

    /** Gemini's answer to a key that is not valid (HTTP 400 with the reason in the body). */
    private val invalidKeyBody =
        """{"error": {"code": 400, "status": "INVALID_ARGUMENT", "details": [{"reason": "API_KEY_INVALID"}]}}"""

    /**
     * An engine that answers every request with [answer], and keeps the requests it received.
     */
    private class RecordingEngine(
        answer: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData,
    ) {
        val requests = mutableListOf<HttpRequestData>()
        val engine = MockEngine { request ->
            requests += request
            answer(request)
        }
    }

    /** A validator whose requests are answered by [engine], without waiting between retries. */
    private fun validatorWith(engine: MockEngine) =
        ApiKeyValidator(GeminiApi(createGeminiHttpClient(engine, retryDelay = {})))

    /** An engine that answers every request with [status] and [body]. */
    private fun answering(status: HttpStatusCode, body: String = "{}") = RecordingEngine {
        respond(body, status, headersOf(HttpHeaders.ContentType, "application/json"))
    }

    // Success

    @Test
    fun `a key accepted by Gemini is valid`() = runTest {
        val recording = answering(HttpStatusCode.OK, """{"models": []}""")

        validatorWith(recording.engine).validate(key)

        assertEquals(1, recording.requests.size)
    }

    @Test
    fun `the key is checked by listing the models, with the key in the header and not in the URL`() = runTest {
        val recording = answering(HttpStatusCode.OK, """{"models": []}""")

        validatorWith(recording.engine).validate(key)

        val request = recording.requests.single()
        assertEquals(HttpMethod.Get, request.method)
        assertEquals("$GEMINI_BASE_URL/models", request.url.toString())
        assertEquals(key, request.headers[GEMINI_API_KEY_HEADER])
        assertFalse(key in request.url.toString())
    }

    // Invalid keys

    @Test
    fun `a blank key is rejected without sending anything`() = runTest {
        val recording = answering(HttpStatusCode.OK)

        assertFailsWith<InvalidApiKeyException> { validatorWith(recording.engine).validate("   ") }
        assertEquals(0, recording.requests.size)
    }

    @Test
    fun `a key rejected with 400 API_KEY_INVALID is invalid`() = runTest {
        val recording = answering(HttpStatusCode.BadRequest, invalidKeyBody)

        assertFailsWith<InvalidApiKeyException> { validatorWith(recording.engine).validate(key) }
    }

    @Test
    fun `a key without permission (403) is invalid`() = runTest {
        val recording = answering(HttpStatusCode.Forbidden)

        assertFailsWith<InvalidApiKeyException> { validatorWith(recording.engine).validate(key) }
    }

    @Test
    fun `a 401 is an invalid key`() = runTest {
        val recording = answering(HttpStatusCode.Unauthorized)

        assertFailsWith<InvalidApiKeyException> { validatorWith(recording.engine).validate(key) }
    }

    @Test
    fun `any other 400 is an unexpected failure, not an invalid key`() = runTest {
        val recording = answering(HttpStatusCode.BadRequest, """{"error": {"code": 400}}""")

        assertFailsWith<UnexpectedServiceException> { validatorWith(recording.engine).validate(key) }
    }

    // Service failures

    @Test
    fun `too many requests (429) is rate limited and is not retried`() = runTest {
        // Gemini says which quota was exceeded and how long to wait in the body, not in headers
        val body = """{"error": {"code": 429, "status": "RESOURCE_EXHAUSTED", "message": "quota",
            "details": [
              {"@type": "type.googleapis.com/google.rpc.QuotaFailure",
               "violations": [{"quotaId": "GenerateRequestsPerMinutePerProjectPerModel-FreeTier", "quotaValue": "10"}]},
              {"@type": "type.googleapis.com/google.rpc.RetryInfo", "retryDelay": "30s"}]}}"""
        val recording = answering(HttpStatusCode.TooManyRequests, body)

        val error = assertFailsWith<PerMinuteLimitException> { validatorWith(recording.engine).validate(key) }

        assertEquals(30L, error.retryAfterSeconds)
        assertEquals(1, recording.requests.size)
    }

    @Test
    fun `a server error (5xx) is retried and then reported as unavailable`() = runTest {
        val recording = answering(HttpStatusCode.InternalServerError)

        assertFailsWith<ServiceUnavailableException> { validatorWith(recording.engine).validate(key) }

        assertEquals(1 + GEMINI_MAX_RETRIES, recording.requests.size)
    }

    @Test
    fun `a server error followed by success is valid`() = runTest {
        var attempts = 0
        val recording = RecordingEngine {
            attempts++
            if (attempts == 1) respond("{}", HttpStatusCode.ServiceUnavailable)
            else respond("""{"models": []}""", HttpStatusCode.OK)
        }

        validatorWith(recording.engine).validate(key)

        assertEquals(2, recording.requests.size)
    }

    // Network failures

    @Test
    fun `a network failure is reported as no connectivity`() = runTest {
        val recording = RecordingEngine { throw IOException("Simulated network failure") }

        assertFailsWith<NoConnectivityException> { validatorWith(recording.engine).validate(key) }
    }

    @Test
    fun `a socket timeout is reported as a timeout`() = runTest {
        val recording = RecordingEngine { throw SocketTimeoutException("Simulated timeout") }

        assertFailsWith<RequestTimeoutException> { validatorWith(recording.engine).validate(key) }
    }
}
