package isel.pdm.droidmentor.adapters.gemini

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockEngineConfig
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.ContentType
import io.ktor.http.Headers
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.delay
import java.io.IOException

// Support for the tests of the HTTP access to Gemini with a MockEngine, following the GameVault
// example: each test scripts the replies Gemini gives, in order, and inspects the requests sent.

/** A scripted reply to a request to Gemini. */
internal typealias Reply = suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData

/** The API key used in the tests. Not a real key. */
internal const val TEST_API_KEY = "AIza-test-key"

/** The headers of a JSON reply. */
internal val jsonHeaders = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())

/** The headers of a streamed reply (SSE). */
internal val sseHeaders =headersOf(HttpHeaders.ContentType, ContentType.Text.EventStream.toString())

/** A successful reply with the given JSON [body]. */
internal fun json(body: String): Reply = { respond(body, HttpStatusCode.OK, jsonHeaders) }

/** A successful streamed reply (SSE) with one event for each of the given [data]. */
internal fun sse(vararg data: String): Reply =
    { respond(data.joinToString(separator = "") { "data: $it\n\n" }, HttpStatusCode.OK, sseHeaders) }

/** A reply with the given error [status], [body] and [headers]. */
internal fun status(status: HttpStatusCode, body: String = "", headers: Headers = jsonHeaders): Reply =
    { respond(body, status, headers) }

/** A request that fails because the network failed (e.g. the device went offline). */
internal val networkError: Reply = { throw IOException("Simulated network error") }

/**
 * The given [reply], only after [millis]. Meant to exceed the timeouts in virtual time, with an
 * engine that runs on the test's dispatcher (see [ScriptedGemini]).
 */
internal fun after(millis: Long, reply: Reply): Reply = { request ->
    delay(millis)
    reply(request)
}

/**
 * A chunk of a streamed reply with the given [text], as Gemini sends it.
 */
internal fun chunk(text: String): String =
    """{"candidates": [{"content": {"role": "model", "parts": [{"text": ${geminiJson.encodeToString(text)}}]}}]}"""

/** The last chunk of a streamed reply, which carries only the finish reason. */
internal const val FINISH_CHUNK = """{"candidates": [{"finishReason": "STOP"}]}"""

/** A QuotaFailure detail of a 429 response, with one violation of [quotaId], whose limit is [quotaValue]. */
internal fun quotaFailure(quotaId: String, quotaValue: String = "10"): String =
    """{"@type": "type.googleapis.com/google.rpc.QuotaFailure",
        "violations": [{"quotaId": "$quotaId", "quotaValue": "$quotaValue"}]}"""

/** A RetryInfo detail of a 429 response, asking to wait [delay] (e.g. "36s"). */
internal fun retryInfo(delay: String): String =
    """{"@type": "type.googleapis.com/google.rpc.RetryInfo", "retryDelay": "$delay"}"""

/** The body of Gemini's 429 response with the given [details]. */
internal fun rateLimitBody(vararg details: String): String =
    """{"error": {"code": 429, "status": "RESOURCE_EXHAUSTED",
        "message": "You exceeded your current quota.", "details": [${details.joinToString(",")}]}}"""

/** The body of the request, as text. */
internal suspend fun HttpRequestData.bodyText(): String = body.toByteArray().decodeToString()

/**
 * A Gemini whose replies are scripted: the requests are replied to with the given replies, in
 * order, and unexpected requests (once the replies are exhausted) fail the test.
 *
 * Gives the [api] (and its client) used by the code under test, configured as in the app (see
 * [createGeminiHttpClient]), except that the waits between retries are only recorded.
 *
 * @param replies The replies, in order.
 * @param dispatcher The engine's dispatcher, if not the default one. Timeouts are measured on it,
 * so a test dispatcher makes them elapse in virtual time, instead of real time.
 */
internal class ScriptedGemini(vararg replies: Reply, dispatcher: CoroutineDispatcher? = null) {

    private val pending = ArrayDeque(replies.toList())

    /**
     * The requests sent to Gemini, in order. MockEngine's request history is not used because it
     * does not include the requests that fail with an exception (e.g. a network error).
     */
    val requests = mutableListOf<HttpRequestData>()

    /** The waits between attempts of the retried requests, in milliseconds, in order. */
    val retryDelays = mutableListOf<Long>()

    /** The engine that replies with the scripted replies. */
    val engine = MockEngine(
        MockEngineConfig().apply {
            dispatcher?.let { this.dispatcher = it }
            addHandler { request ->
                requests += request
                val reply = pending.removeFirstOrNull() ?: error("Unexpected request to ${request.url}")
                reply(request)
            }
        }
    )

    /** The API under test, over a client created as in the app. */
    val api = GeminiApi(createGeminiHttpClient(engine, retryDelay = { retryDelays += it }))
}
