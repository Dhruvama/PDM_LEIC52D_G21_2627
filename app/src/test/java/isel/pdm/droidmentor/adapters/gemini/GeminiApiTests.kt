package isel.pdm.droidmentor.adapters.gemini

import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.utils.io.ByteChannel
import io.ktor.utils.io.writeStringUtf8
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
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.io.IOException
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Tests for [GeminiApi] over a client made by [createGeminiHttpClient]: the requests it sends,
 * the translation of the failures into [RemoteServiceException]s, and the resilience measures
 * (retries and timeouts). Shared by the mentor's replies and by the validation of the API key.
 *
 * Both kinds of requests ([GeminiApi.get] and [GeminiApi.postStream]) translate the failures in
 * the same way, so most failures have one test for each.
 */
class GeminiApiTests {

    private companion object {
        const val MODELS_PATH = "models"
        const val STREAM_PATH = "models/gemini-flash-latest:streamGenerateContent?alt=sse"
        const val BODY = """{"contents": []}"""

        /** The body of Gemini's 400 response to an invalid API key (abridged). */
        val INVALID_KEY_BODY = """
            { "error": { "code": 400, "message": "API key not valid. Please pass a valid API key.",
                         "status": "INVALID_ARGUMENT",
                         "details": [ { "@type": "type.googleapis.com/google.rpc.ErrorInfo",
                                        "reason": "API_KEY_INVALID" } ] } }
        """.trimIndent()

        /** The body of a 400 response to a malformed request (not because of the key). */
        const val BAD_REQUEST_BODY =
            """{ "error": { "code": 400, "status": "INVALID_ARGUMENT", "message": "Bad contents" } }"""

        /** The body of a 429 response because of a per-minute limit, asking to wait 36 seconds. */
        val PER_MINUTE_BODY = rateLimitBody(
            quotaFailure("GenerateRequestsPerMinutePerProjectPerModel-FreeTier"),
            retryInfo("36s"),
        )

        /** The body of a 429 response because the daily quota was exhausted. */
        val DAILY_BODY = rateLimitBody(quotaFailure("GenerateRequestsPerDayPerProjectPerModel-FreeTier", "250"))

        /** The body of a 429 response because the key's plan has no quota for the model. */
        val NOT_IN_PLAN_BODY = rateLimitBody(quotaFailure("GenerateRequestsPerDayPerProjectPerModel-FreeTier", "0"))
    }

    /** Sends a GET with the test key, through the given [api]. */
    private suspend fun sendGet(api: GeminiApi): String = api.get(MODELS_PATH, TEST_API_KEY)

    /** Sends a streamed POST with the test key, through the given [api], and reads the whole stream. */
    private suspend fun sendStream(api: GeminiApi): List<String> =
        api.postStream(STREAM_PATH, TEST_API_KEY, BODY).toList()

    // Requests

    @Test
    fun `get sends a GET to the path with the key in its header, not in the URL`() = runTest {
        // Arrange
        val gemini = ScriptedGemini(json("""{"models": []}"""))

        // Act
        val body = gemini.api.get(MODELS_PATH, TEST_API_KEY)

        // Assert
        val request = gemini.requests.single()
        assertEquals(HttpMethod.Get, request.method)
        assertEquals("$GEMINI_BASE_URL/$MODELS_PATH", request.url.toString())
        assertEquals(TEST_API_KEY, request.headers[GEMINI_API_KEY_HEADER])
        assertFalse(TEST_API_KEY in request.url.toString())
        assertEquals("""{"models": []}""", body)
    }

    @Test
    fun `postStream sends the body with a POST that asks for Server-Sent Events`() = runTest {
        // Arrange
        val gemini = ScriptedGemini(sse("first", "second"))

        // Act
        val data = gemini.api.postStream(STREAM_PATH, TEST_API_KEY, BODY).toList()

        // Assert
        val request = gemini.requests.single()
        assertEquals(HttpMethod.Post, request.method)
        assertEquals("$GEMINI_BASE_URL/$STREAM_PATH", request.url.toString())
        assertEquals(TEST_API_KEY, request.headers[GEMINI_API_KEY_HEADER])
        assertFalse(TEST_API_KEY in request.url.toString())
        assertEquals("text/event-stream", request.headers[HttpHeaders.Accept])
        assertEquals("application/json", request.body.contentType?.withoutParameters().toString())
        assertEquals(BODY, request.bodyText())
        assertEquals(listOf("first", "second"), data)
    }

    @Test
    fun `postStream is cold, sending nothing until collected`() = runTest {
        // Arrange
        val gemini = ScriptedGemini()

        // Act
        gemini.api.postStream(STREAM_PATH, TEST_API_KEY, BODY)

        // Assert
        assertTrue(gemini.requests.isEmpty())
    }

    @Test
    fun `get with an empty key fails without sending anything`() = runTest {
        // Arrange
        val gemini = ScriptedGemini()

        // Act & Assert
        assertFailsWith<InvalidApiKeyException> { gemini.api.get(MODELS_PATH, "") }
        assertTrue(gemini.requests.isEmpty())
    }

    @Test
    fun `postStream with a blank key fails without sending anything`() = runTest {
        // Arrange
        val gemini = ScriptedGemini()

        // Act & Assert
        assertFailsWith<InvalidApiKeyException> { gemini.api.postStream(STREAM_PATH, " ", BODY).toList() }
        assertTrue(gemini.requests.isEmpty())
    }

    // Invalid key: 400 (with API_KEY_INVALID), 401 and 403

    @Test
    fun `get with 400 because of the key is reported as an invalid key, without retries`() = runTest {
        // Arrange
        val gemini = ScriptedGemini(status(HttpStatusCode.BadRequest, INVALID_KEY_BODY))

        // Act & Assert
        assertFailsWith<InvalidApiKeyException> { sendGet(gemini.api) }
        assertEquals(1, gemini.requests.size)
    }

    @Test
    fun `postStream with 400 because of the key is reported as an invalid key, without retries`() = runTest {
        // Arrange
        val gemini = ScriptedGemini(status(HttpStatusCode.BadRequest, INVALID_KEY_BODY))

        // Act & Assert
        assertFailsWith<InvalidApiKeyException> { sendStream(gemini.api) }
        assertEquals(1, gemini.requests.size)
    }

    @Test
    fun `get with any other 400 is reported as unexpected, without retries`() = runTest {
        // Arrange
        val gemini = ScriptedGemini(status(HttpStatusCode.BadRequest, BAD_REQUEST_BODY))

        // Act & Assert
        assertFailsWith<UnexpectedServiceException> { sendGet(gemini.api) }
        assertEquals(1, gemini.requests.size)
    }

    @Test
    fun `postStream with any other 400 is reported as unexpected, without retries`() = runTest {
        // Arrange
        val gemini = ScriptedGemini(status(HttpStatusCode.BadRequest, BAD_REQUEST_BODY))

        // Act & Assert
        assertFailsWith<UnexpectedServiceException> { sendStream(gemini.api) }
        assertEquals(1, gemini.requests.size)
    }

    @Test
    fun `get with 401 is reported as an invalid key, without retries`() = runTest {
        // Arrange
        val gemini = ScriptedGemini(status(HttpStatusCode.Unauthorized))

        // Act & Assert
        assertFailsWith<InvalidApiKeyException> { sendGet(gemini.api) }
        assertEquals(1, gemini.requests.size)
    }

    @Test
    fun `postStream with 401 is reported as an invalid key, without retries`() = runTest {
        // Arrange
        val gemini = ScriptedGemini(status(HttpStatusCode.Unauthorized))

        // Act & Assert
        assertFailsWith<InvalidApiKeyException> { sendStream(gemini.api) }
        assertEquals(1, gemini.requests.size)
    }

    @Test
    fun `get with 403 is reported as an invalid key, without retries`() = runTest {
        // Arrange
        val gemini = ScriptedGemini(status(HttpStatusCode.Forbidden))

        // Act & Assert
        assertFailsWith<InvalidApiKeyException> { sendGet(gemini.api) }
        assertEquals(1, gemini.requests.size)
    }

    @Test
    fun `postStream with 403 is reported as an invalid key, without retries`() = runTest {
        // Arrange
        val gemini = ScriptedGemini(status(HttpStatusCode.Forbidden))

        // Act & Assert
        assertFailsWith<InvalidApiKeyException> { sendStream(gemini.api) }
        assertEquals(1, gemini.requests.size)
    }

    // Rate limiting: 429 (the decoding of its body is covered by GeminiFailuresTests)

    @Test
    fun `get with 429 of a per-minute limit is reported with how long to wait, without retries`() = runTest {
        // Arrange
        val gemini = ScriptedGemini(status(HttpStatusCode.TooManyRequests, PER_MINUTE_BODY))

        // Act
        val failure = assertFailsWith<PerMinuteLimitException> { sendGet(gemini.api) }

        // Assert
        assertEquals(36L, failure.retryAfterSeconds)
        assertEquals(1, gemini.requests.size)
    }

    @Test
    fun `postStream with 429 of a per-minute limit is reported with how long to wait, without retries`() = runTest {
        // Arrange
        val gemini = ScriptedGemini(status(HttpStatusCode.TooManyRequests, PER_MINUTE_BODY))

        // Act
        val failure = assertFailsWith<PerMinuteLimitException> { sendStream(gemini.api) }

        // Assert
        assertEquals(36L, failure.retryAfterSeconds)
        assertEquals(1, gemini.requests.size)
    }

    @Test
    fun `get with 429 of the daily quota is reported as such, without retries`() = runTest {
        // Arrange
        val gemini = ScriptedGemini(status(HttpStatusCode.TooManyRequests, DAILY_BODY))

        // Act & Assert
        assertFailsWith<DailyQuotaExhaustedException> { sendGet(gemini.api) }
        assertEquals(1, gemini.requests.size)
    }

    @Test
    fun `postStream with 429 of the daily quota is reported as such, without retries`() = runTest {
        // Arrange
        val gemini = ScriptedGemini(status(HttpStatusCode.TooManyRequests, DAILY_BODY))

        // Act & Assert
        assertFailsWith<DailyQuotaExhaustedException> { sendStream(gemini.api) }
        assertEquals(1, gemini.requests.size)
    }

    @Test
    fun `get with 429 of a model outside the plan is reported as such, without retries`() = runTest {
        // Arrange
        val gemini = ScriptedGemini(status(HttpStatusCode.TooManyRequests, NOT_IN_PLAN_BODY))

        // Act & Assert
        assertFailsWith<ModelNotInPlanException> { sendGet(gemini.api) }
        assertEquals(1, gemini.requests.size)
    }

    @Test
    fun `postStream with 429 of a model outside the plan is reported as such, without retries`() = runTest {
        // Arrange
        val gemini = ScriptedGemini(status(HttpStatusCode.TooManyRequests, NOT_IN_PLAN_BODY))

        // Act & Assert
        assertFailsWith<ModelNotInPlanException> { sendStream(gemini.api) }
        assertEquals(1, gemini.requests.size)
    }

    @Test
    fun `429 whose body does not tell the limit is reported as unknown, without a wait`() = runTest {
        // Arrange - Gemini does not send Retry-After: the wait comes only from the body
        val headers = headersOf(HttpHeaders.RetryAfter, "30")
        val gemini = ScriptedGemini(status(HttpStatusCode.TooManyRequests, "Too Many Requests", headers))

        // Act
        val failure = assertFailsWith<UnknownRateLimitException> { sendGet(gemini.api) }

        // Assert
        assertNull(failure.retryAfterSeconds)
        assertEquals(1, gemini.requests.size)
    }

    // Unknown model: 404

    @Test
    fun `get with 404 is reported as an unavailable model, without retries`() = runTest {
        // Arrange
        val gemini = ScriptedGemini(status(HttpStatusCode.NotFound))

        // Act & Assert
        assertFailsWith<ModelUnavailableException> { sendGet(gemini.api) }
        assertEquals(1, gemini.requests.size)
    }

    @Test
    fun `postStream with 404 is reported as an unavailable model, without retries`() = runTest {
        // Arrange
        val gemini = ScriptedGemini(status(HttpStatusCode.NotFound))

        // Act & Assert
        assertFailsWith<ModelUnavailableException> { sendStream(gemini.api) }
        assertEquals(1, gemini.requests.size)
    }

    // Server errors: 5xx

    @Test
    fun `get with a transient server error is retried`() = runTest {
        // Arrange
        val gemini = ScriptedGemini(status(HttpStatusCode.ServiceUnavailable), json("{}"))

        // Act
        sendGet(gemini.api)

        // Assert
        assertEquals(2, gemini.requests.size)
    }

    @Test
    fun `postStream with a transient server error is retried, and the stream is read`() = runTest {
        // Arrange
        val gemini = ScriptedGemini(status(HttpStatusCode.InternalServerError), sse("only"))

        // Act
        val data = sendStream(gemini.api)

        // Assert
        assertEquals(listOf("only"), data)
        assertEquals(2, gemini.requests.size)
    }

    @Test
    fun `get with a persistent server error is reported as service unavailable after retries`() = runTest {
        // Arrange
        val gemini = ScriptedGemini(*Array(GEMINI_MAX_RETRIES + 1) { status(HttpStatusCode.InternalServerError) })

        // Act & Assert
        assertFailsWith<ServiceUnavailableException> { sendGet(gemini.api) }
        assertEquals(GEMINI_MAX_RETRIES + 1, gemini.requests.size)
    }

    @Test
    fun `postStream with a persistent server error is reported as service unavailable after retries`() = runTest {
        // Arrange
        val gemini = ScriptedGemini(*Array(GEMINI_MAX_RETRIES + 1) { status(HttpStatusCode.ServiceUnavailable) })

        // Act & Assert
        assertFailsWith<ServiceUnavailableException> { sendStream(gemini.api) }
        assertEquals(GEMINI_MAX_RETRIES + 1, gemini.requests.size)
    }

    @Test
    fun `each retry waits longer than the previous one`() = runTest {
        // Arrange
        val gemini = ScriptedGemini(*Array(GEMINI_MAX_RETRIES + 1) { status(HttpStatusCode.ServiceUnavailable) })

        // Act
        assertFailsWith<ServiceUnavailableException> { sendGet(gemini.api) }

        // Assert
        val delays = gemini.retryDelays
        assertEquals(GEMINI_MAX_RETRIES, delays.size)
        assertTrue(delays.first() > 0)
        assertTrue(delays.zipWithNext().all { (previous, next) -> next > previous })
    }

    // Network errors

    @Test
    fun `get with a transient network error is retried`() = runTest {
        // Arrange
        val gemini = ScriptedGemini(networkError, json("{}"))

        // Act
        sendGet(gemini.api)

        // Assert
        assertEquals(2, gemini.requests.size)
    }

    @Test
    fun `postStream with a transient network error is retried`() = runTest {
        // Arrange
        val gemini = ScriptedGemini(networkError, sse(chunk("Hi")))

        // Act
        sendStream(gemini.api)

        // Assert
        assertEquals(2, gemini.requests.size)
    }

    @Test
    fun `get with a persistent network error is reported as no connectivity after retries`() = runTest {
        // Arrange
        val gemini = ScriptedGemini(*Array(GEMINI_MAX_RETRIES + 1) { networkError })

        // Act & Assert
        assertFailsWith<NoConnectivityException> { sendGet(gemini.api) }
        assertEquals(GEMINI_MAX_RETRIES + 1, gemini.requests.size)
    }

    @Test
    fun `postStream with a persistent network error is reported as no connectivity after retries`() = runTest {
        // Arrange
        val gemini = ScriptedGemini(*Array(GEMINI_MAX_RETRIES + 1) { networkError })

        // Act & Assert
        assertFailsWith<NoConnectivityException> { sendStream(gemini.api) }
        assertEquals(GEMINI_MAX_RETRIES + 1, gemini.requests.size)
    }

    @Test
    fun `a failure in the middle of a stream is reported, after what was received, without retries`() = runTest {
        // Arrange - The stream stays open after the first event, until the test breaks it
        val channel = ByteChannel(autoFlush = true)
        val gemini = ScriptedGemini({
            channel.writeStringUtf8("data: first\n\n")
            respond(channel, HttpStatusCode.OK, sseHeaders)
        })
        val received = mutableListOf<String>()

        // Act & Assert
        assertFailsWith<NoConnectivityException> {
            gemini.api.postStream(STREAM_PATH, TEST_API_KEY, BODY).collect { data ->
                received += data
                channel.cancel(IOException("Connection reset"))
            }
        }
        assertEquals(listOf("first"), received)
        assertEquals(1, gemini.requests.size)
    }

    // Timeouts (in virtual time)

    @Test
    fun `get that times out is reported as a timeout, without retries`() = runTest {
        // Arrange
        val gemini = ScriptedGemini(
            after(GEMINI_REQUEST_TIMEOUT_MILLIS + 1_000, json("{}")),
            dispatcher = StandardTestDispatcher(testScheduler),
        )

        // Act & Assert
        assertFailsWith<RequestTimeoutException> { sendGet(gemini.api) }
        assertEquals(1, gemini.requests.size)
    }

    @Test
    fun `postStream may take longer than the other requests`() = runTest {
        // Arrange
        val gemini = ScriptedGemini(
            after(GEMINI_REQUEST_TIMEOUT_MILLIS + 1_000, sse("late")),
            dispatcher = StandardTestDispatcher(testScheduler),
        )

        // Act
        val data = sendStream(gemini.api)

        // Assert
        assertEquals(listOf("late"), data)
    }

    @Test
    fun `postStream that never ends in time is reported as a timeout, without retries`() = runTest {
        // Arrange
        val gemini = ScriptedGemini(
            after(GEMINI_STREAM_REQUEST_TIMEOUT_MILLIS + 1_000, sse("too late")),
            dispatcher = StandardTestDispatcher(testScheduler),
        )

        // Act & Assert
        assertFailsWith<RequestTimeoutException> { sendStream(gemini.api) }
        assertEquals(1, gemini.requests.size)
    }

    // What the failures carry

    /** The messages of this failure and of all its causes. */
    private fun Throwable.allMessages(): List<String> =
        generateSequence(this) { it.cause }.mapNotNull { it.message }.toList()

    @Test
    fun `a failure of an invalid key carries neither the key nor the body`() = runTest {
        // Arrange
        val gemini = ScriptedGemini(status(HttpStatusCode.BadRequest, "$INVALID_KEY_BODY $TEST_API_KEY"))

        // Act
        val failure = assertFailsWith<InvalidApiKeyException> { sendGet(gemini.api) }

        // Assert - Neither in the failure nor in its causes
        assertTrue(failure.allMessages().none { TEST_API_KEY in it || "API key not valid" in it }, "Leaked in: ${failure.allMessages()}")
    }

    @Test
    fun `a failure of an unexpected status carries neither the key nor the body`() = runTest {
        // Arrange
        val gemini = ScriptedGemini(status(HttpStatusCode.Conflict, "Key $TEST_API_KEY denied"))

        // Act
        val failure = assertFailsWith<UnexpectedServiceException> { sendGet(gemini.api) }

        // Assert
        assertTrue(failure.allMessages().none { TEST_API_KEY in it || "denied" in it }, "Leaked in: ${failure.allMessages()}")
    }

    @Test
    fun `a 429 whose body is not JSON carries neither the key nor the body`() = runTest {
        // Arrange
        val gemini = ScriptedGemini(status(HttpStatusCode.TooManyRequests, "Quota of $TEST_API_KEY exceeded"))

        // Act
        val failure = assertFailsWith<UnknownRateLimitException> { sendGet(gemini.api) }

        // Assert
        assertTrue(failure.allMessages().none { TEST_API_KEY in it || "Quota" in it }, "Leaked in: ${failure.allMessages()}")
    }
}
