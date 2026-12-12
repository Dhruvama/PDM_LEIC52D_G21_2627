package isel.pdm.droidmentor.adapters.fakes

import isel.pdm.droidmentor.domain.chat.Author
import isel.pdm.droidmentor.domain.chat.ChatMessage
import isel.pdm.droidmentor.domain.chat.RateLimitedException
import isel.pdm.droidmentor.domain.chat.UnknownRateLimitException
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Behaviour of [FakeLlmProviderService]: canned replies in order and in pieces, injected failures
 * thrown once, and rejection of an empty history. Runs in virtual time, so the simulated latency
 * costs nothing.
 */
class FakeLlmProviderServiceTests {

    /** A chat with a single user message. */
    private fun historyOf(text: String) = listOf(ChatMessage(1L, Author.USER, text))

    /** The whole reply streamed by [service] for [history]: its pieces, joined. */
    private suspend fun wholeReplyOf(service: FakeLlmProviderService, history: List<ChatMessage>) =
        service.streamReply(history).toList().joinToString(separator = "")

    @Test
    fun `streams a reply in several pieces for a non-empty history`() = runTest {
        val service = FakeLlmProviderService()

        val pieces = service.streamReply(historyOf("Hello")).toList()

        assertTrue(pieces.size > 1)
        assertTrue(pieces.joinToString(separator = "").isNotBlank())
    }

    @Test
    fun `each stream gives the next canned reply, in order`() = runTest {
        val service = FakeLlmProviderService()
        val history = historyOf("Hello")

        val replies = List(5) { wholeReplyOf(service, history) }

        assertNotEquals(replies[0], replies[1])
        assertEquals(replies[0], replies[4])
    }

    @Test
    fun `a stream fails with the injected failure before any piece, then answers again`() = runTest {
        val service = FakeLlmProviderService()
        val history = historyOf("Hello")
        service.nextFailure = UnknownRateLimitException()
        val pieces = mutableListOf<String>()

        assertFailsWith<RateLimitedException> { service.streamReply(history).collect { pieces += it } }
        val reply = wholeReplyOf(service, history)

        assertTrue(pieces.isEmpty())
        assertTrue(reply.isNotBlank())
    }

    @Test
    fun `nextFailure is reset after being thrown`() = runTest {
        val service = FakeLlmProviderService()
        service.nextFailure = UnknownRateLimitException()

        assertFailsWith<RateLimitedException> { wholeReplyOf(service, historyOf("Hello")) }

        assertNull(service.nextFailure)
    }

    @Test
    fun `a stream fails with the mid-stream failure after its first piece`() = runTest {
        val service = FakeLlmProviderService()
        service.nextFailureMidStream = UnknownRateLimitException()
        val pieces = mutableListOf<String>()

        assertFailsWith<RateLimitedException> { service.streamReply(historyOf("Hello")).collect { pieces += it } }

        assertEquals(1, pieces.size)
        assertNull(service.nextFailureMidStream)
    }

    @Test
    fun `throws IllegalArgumentException for an empty history`() = runTest {
        assertFailsWith<IllegalArgumentException> { FakeLlmProviderService().streamReply(emptyList()) }
    }
}
