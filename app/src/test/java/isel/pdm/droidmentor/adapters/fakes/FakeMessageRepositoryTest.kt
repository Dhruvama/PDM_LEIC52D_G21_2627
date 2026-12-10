package isel.pdm.droidmentor.adapters.fakes

import isel.pdm.droidmentor.domain.chat.Author
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URI

/**
 * Tests for [FakeMessageRepository]: checks that it keeps the guarantees of the
 * [isel.pdm.droidmentor.domain.chat.MessageRepository] contract (order, unique ids, and how
 * `rewrite` and `deleteFrom` cut the chat), so the ViewModels can rely on it in their tests.
 */
class FakeMessageRepositoryTest {

    private val chatId = 1L
    private val otherChatId = 2L

    @Test
    fun `added messages come back in order, oldest first`() = runBlocking {
        val repository = FakeMessageRepository()
        repository.add(chatId, Author.USER, "first")
        repository.add(chatId, Author.MENTOR, "second")

        val texts = repository.messages(chatId).first().map { it.text }
        assertEquals(listOf("first", "second"), texts)
    }

    @Test
    fun `message ids are unique across chats`() = runBlocking {
        val repository = FakeMessageRepository()
        val a = repository.add(chatId, Author.USER, "a")
        val b = repository.add(otherChatId, Author.USER, "b")
        assertNotEquals(a, b)
    }

    @Test
    fun `a chat that does not exist has no messages`() = runBlocking {
        val repository = FakeMessageRepository()
        assertTrue(repository.messages(42L).first().isEmpty())
    }

    @Test
    fun `rewrite edits the user message and deletes every message after it`() = runBlocking {
        val repository = FakeMessageRepository()
        repository.add(chatId, Author.USER, "q1")
        repository.add(chatId, Author.MENTOR, "a1")
        val edited = repository.add(chatId, Author.USER, "q2")
        repository.add(chatId, Author.MENTOR, "a2")

        assertTrue(repository.rewrite(chatId, edited, "q2 edited", null))

        val messages = repository.messages(chatId).first()
        assertEquals(listOf("q1", "a1", "q2 edited"), messages.map { it.text })
        assertEquals(edited, messages.last().id)
    }

    @Test
    fun `rewrite replaces the image of the message`() = runBlocking {
        val repository = FakeMessageRepository()
        val edited = repository.add(chatId, Author.USER, "q", URI.create("content://images/old"))
        val newImage = URI.create("content://images/new")

        repository.rewrite(chatId, edited, "q", newImage)

        assertEquals(newImage, repository.messages(chatId).first().single().imageUri)
    }

    @Test
    fun `rewrite without an image removes the one the message had`() = runBlocking {
        val repository = FakeMessageRepository()
        val edited = repository.add(chatId, Author.USER, "q", URI.create("content://images/old"))

        repository.rewrite(chatId, edited, "q", null)

        assertNull(repository.messages(chatId).first().single().imageUri)
    }

    @Test
    fun `rewrite refuses a mentor message and changes nothing`() = runBlocking {
        val repository = FakeMessageRepository()
        repository.add(chatId, Author.USER, "q1")
        val reply = repository.add(chatId, Author.MENTOR, "a1")
        val before = repository.messages(chatId).first()

        assertFalse(repository.rewrite(chatId, reply, "changed", null))
        assertEquals(before, repository.messages(chatId).first())
    }

    @Test
    fun `rewrite refuses a message from another chat`() = runBlocking {
        val repository = FakeMessageRepository()
        val elsewhere = repository.add(otherChatId, Author.USER, "q")
        assertFalse(repository.rewrite(chatId, elsewhere, "changed", null))
        assertEquals("q", repository.messages(otherChatId).first().single().text)
    }

    @Test
    fun `deleteFrom removes the message and every message after it`() = runBlocking {
        val repository = FakeMessageRepository()
        repository.add(chatId, Author.USER, "q1")
        val reply = repository.add(chatId, Author.MENTOR, "a1")
        repository.add(chatId, Author.USER, "q2")

        repository.deleteFrom(chatId, reply)

        assertEquals(listOf("q1"), repository.messages(chatId).first().map { it.text })
    }

    @Test
    fun `deleteFrom with an unknown message changes nothing`() = runBlocking {
        val repository = FakeMessageRepository()
        repository.add(chatId, Author.USER, "q1")
        repository.deleteFrom(chatId, 999L)
        assertEquals(1, repository.messages(chatId).first().size)
    }
}
