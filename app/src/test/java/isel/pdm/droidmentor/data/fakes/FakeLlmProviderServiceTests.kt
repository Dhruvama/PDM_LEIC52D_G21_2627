package isel.pdm.droidmentor.data.fakes

import isel.pdm.droidmentor.domain.chat.Author
import isel.pdm.droidmentor.domain.chat.ChatMessage
import isel.pdm.droidmentor.domain.chat.RateLimitedException
import kotlinx.coroutines.test.runTest
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Behaviour of [FakeLlmProviderService]: canned replies in order, injected failures thrown once,
 * and rejection of an empty history. Runs in virtual time, so the simulated latency costs nothing.
 */
class FakeLlmProviderServiceTests {

    /** A conversation with a single user message. */
    private fun historyOf(text: String) = listOf(ChatMessage(1L, Author.USER, text))

    @Test
    fun `returns a reply for a non-empty history`() = runTest {
        val service = FakeLlmProviderService()

        val reply = service.generateReply(historyOf("Hello"))

        assertTrue(reply.isNotBlank())
    }

    @Test
    fun `cycles through the canned replies in order`() = runTest {
        val service = FakeLlmProviderService()
        val history = historyOf("Hello")

        val replies = List(5) { service.generateReply(history) }

        assertNotEquals(replies[0], replies[1])
        assertEquals(replies[0], replies[4])
    }

    @Test
    fun `throws the injected failure once then answers again`() = runTest {
        val service = FakeLlmProviderService()
        val history = historyOf("Hello")
        service.nextFailure = RateLimitedException()

        assertFailsWith<RateLimitedException> { service.generateReply(history) }
        val reply = service.generateReply(history)

        assertTrue(reply.isNotBlank())
    }

    @Test
    fun `nextFailure is reset after being thrown`() = runTest {
        val service = FakeLlmProviderService()
        service.nextFailure = RateLimitedException()

        assertFailsWith<RateLimitedException> { service.generateReply(historyOf("Hello")) }

        assertNull(service.nextFailure)
    }

    @Test
    fun `throws IllegalArgumentException for an empty history`() = runTest {
        val service = FakeLlmProviderService()

        assertFailsWith<IllegalArgumentException> { service.generateReply(emptyList()) }
    }
}
