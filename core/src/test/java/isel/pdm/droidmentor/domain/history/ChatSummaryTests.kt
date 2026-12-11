package isel.pdm.droidmentor.domain.history

import org.junit.Test
import kotlin.test.assertFailsWith

/** Tests for the invariants of [ChatSummary]. */
class ChatSummaryTests {

    @Test
    fun `a chat with or without title is valid`() {
        ChatSummary(1L, "Coroutines", "Uma coroutine é uma computação suspensa", 1_000L, 2)
        ChatSummary(1L, null, "", 0L, 0)
    }

    @Test
    fun `the id must be positive`() {
        assertFailsWith<IllegalArgumentException> { ChatSummary(0L, "t", "m", 0L, 1) }
        assertFailsWith<IllegalArgumentException> { ChatSummary(-1L, "t", "m", 0L, 1) }
    }

    @Test
    fun `the title cannot be blank`() {
        assertFailsWith<IllegalArgumentException> { ChatSummary(1L, "", "m", 0L, 1) }
        assertFailsWith<IllegalArgumentException> { ChatSummary(1L, "   ", "m", 0L, 1) }
    }

    @Test
    fun `the last update cannot be negative`() {
        assertFailsWith<IllegalArgumentException> { ChatSummary(1L, "t", "m", -1L, 1) }
    }

    @Test
    fun `the number of messages cannot be negative`() {
        assertFailsWith<IllegalArgumentException> { ChatSummary(1L, "t", "m", 0L, -1) }
    }
}
