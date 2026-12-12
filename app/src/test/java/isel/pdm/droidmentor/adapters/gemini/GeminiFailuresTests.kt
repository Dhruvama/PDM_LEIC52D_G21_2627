package isel.pdm.droidmentor.adapters.gemini

import isel.pdm.droidmentor.domain.chat.DailyQuotaExhaustedException
import isel.pdm.droidmentor.domain.chat.ModelNotInPlanException
import isel.pdm.droidmentor.domain.chat.PerMinuteLimitException
import isel.pdm.droidmentor.domain.chat.UnknownRateLimitException
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

/** Translation of Gemini's failures: telling apart the limits behind its 429 responses. */
class GeminiFailuresTests {

    private val message = "Gemini request failed (429)"

    /** A QuotaFailure entry with one violation of [quotaId], whose limit is [quotaValue]. */
    private fun quotaFailure(quotaId: String, quotaValue: String = "10") =
        """{"@type": "type.googleapis.com/google.rpc.QuotaFailure",
            "violations": [{"quotaMetric": "generativelanguage.googleapis.com/generate_content_free_tier_requests",
                            "quotaId": "$quotaId", "quotaValue": "$quotaValue"}]}"""

    /** A RetryInfo entry asking to wait [delay]. */
    private fun retryInfo(delay: String) =
        """{"@type": "type.googleapis.com/google.rpc.RetryInfo", "retryDelay": "$delay"}"""

    /** The body of a 429 response with the given [details]. */
    private fun bodyWith(vararg details: String) =
        """{"error": {"code": 429, "status": "RESOURCE_EXHAUSTED",
            "message": "You exceeded your current quota, please check your plan and billing details.",
            "details": [${details.joinToString(",")}]}}"""

    @Test
    fun `a per-minute request quota gives PerMinuteLimitException with the wait`() {
        val body = bodyWith(quotaFailure("GenerateRequestsPerMinutePerProjectPerModel-FreeTier"), retryInfo("36s"))

        val error = assertIs<PerMinuteLimitException>(decodeRateLimitResponse(body, message))
        assertEquals(36L, error.retryAfterSeconds)
    }

    @Test
    fun `a per-minute token quota gives PerMinuteLimitException`() {
        val body = bodyWith(quotaFailure("GenerateContentInputTokensPerModelPerMinute-FreeTier"))

        val error = assertIs<PerMinuteLimitException>(decodeRateLimitResponse(body, message))
        assertNull(error.retryAfterSeconds)
    }

    @Test
    fun `a fractional wait is rounded up`() {
        val body = bodyWith(quotaFailure("GenerateRequestsPerMinutePerProjectPerModel-FreeTier"), retryInfo("12.2s"))

        assertEquals(13L, decodeRateLimitResponse(body, message).retryAfterSeconds)
    }

    @Test
    fun `a daily quota gives DailyQuotaExhaustedException`() {
        val body = bodyWith(quotaFailure("GenerateRequestsPerDayPerProjectPerModel-FreeTier"), retryInfo("20s"))

        assertIs<DailyQuotaExhaustedException>(decodeRateLimitResponse(body, message))
    }

    @Test
    fun `the daily quota wins over the per-minute one`() {
        val body = bodyWith(
            quotaFailure("GenerateRequestsPerMinutePerProjectPerModel-FreeTier"),
            quotaFailure("GenerateRequestsPerDayPerProjectPerModel-FreeTier"),
        )

        assertIs<DailyQuotaExhaustedException>(decodeRateLimitResponse(body, message))
    }

    @Test
    fun `a quota of zero gives ModelNotInPlanException, even if it is daily`() {
        val body = bodyWith(quotaFailure("GenerateRequestsPerDayPerProjectPerModel-FreeTier", quotaValue = "0"))

        assertIs<ModelNotInPlanException>(decodeRateLimitResponse(body, message))
    }

    @Test
    fun `an unknown quota gives UnknownRateLimitException, with the wait`() {
        val body = bodyWith(quotaFailure("SomethingElse"), retryInfo("5s"))

        val error = assertIs<UnknownRateLimitException>(decodeRateLimitResponse(body, message))
        assertEquals(5L, error.retryAfterSeconds)
    }

    @Test
    fun `a body without details gives UnknownRateLimitException`() {
        val body = """{"error": {"code": 429, "message": "Resource has been exhausted", "status": "RESOURCE_EXHAUSTED"}}"""

        assertIs<UnknownRateLimitException>(decodeRateLimitResponse(body, message))
    }

    @Test
    fun `a body that is not JSON gives UnknownRateLimitException`() {
        assertIs<UnknownRateLimitException>(decodeRateLimitResponse("Too Many Requests", message))
        assertIs<UnknownRateLimitException>(decodeRateLimitResponse("", message))
    }

    @Test
    fun `the message of the exception is the given one, never the body`() {
        val body = bodyWith(quotaFailure("GenerateRequestsPerDayPerProjectPerModel-FreeTier"))

        assertEquals(message, decodeRateLimitResponse(body, message).message)
    }
}
