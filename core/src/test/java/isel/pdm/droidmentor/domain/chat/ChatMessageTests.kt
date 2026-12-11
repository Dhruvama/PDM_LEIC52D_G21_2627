package isel.pdm.droidmentor.domain.chat

import org.junit.Test
import java.net.URI
import kotlin.test.assertFailsWith

/** Tests for the invariants of [ChatMessage]. */
class ChatMessageTests {

    private val image = URI("content://images/1")

    @Test
    fun `a user message with text, an image or both is valid`() {
        ChatMessage(1L, Author.USER, "What is a ViewModel?")
        ChatMessage(1L, Author.USER, "", image)
        ChatMessage(1L, Author.USER, "What is wrong here?", image)
    }

    @Test
    fun `a mentor message may have empty text`() {
        ChatMessage(1L, Author.MENTOR, "")
    }

    @Test
    fun `the id must be positive`() {
        assertFailsWith<IllegalArgumentException> { ChatMessage(0L, Author.USER, "q") }
        assertFailsWith<IllegalArgumentException> { ChatMessage(-1L, Author.MENTOR, "a") }
    }

    @Test
    fun `a user message without text nor image is not valid`() {
        assertFailsWith<IllegalArgumentException> { ChatMessage(1L, Author.USER, "") }
        assertFailsWith<IllegalArgumentException> { ChatMessage(1L, Author.USER, "  \n ") }
    }

    @Test
    fun `a mentor message cannot have an image`() {
        assertFailsWith<IllegalArgumentException> { ChatMessage(1L, Author.MENTOR, "a", image) }
    }
}
