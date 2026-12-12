package isel.pdm.droidmentor.adapters.fakes

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Test

/**
 * Tests for [FakeChatRepository]: checks that it keeps the guarantees of the
 * [isel.pdm.droidmentor.domain.history.ChatRepository] contract that the ViewModels rely on.
 */
class FakeChatRepositoryTest {

    @Test
    fun `the id of the most recent deleted chat is not given to a new chat`() = runTest {
        // Arrange
        val repository = FakeChatRepository(initialChats = emptyList())
        repository.create("first")
        val deleted = repository.create("second")
        repository.delete(deleted)

        // Act
        val created = repository.create("third")

        // Assert
        assertNotEquals(deleted, created)
    }

    @Test
    fun `ids of deleted chats are not reused even when every chat was deleted`() = runTest {
        // Arrange
        val repository = FakeChatRepository()
        val deleted = repository.chats.first().map { it.id }.toSet()
        deleted.forEach { repository.delete(it) }

        // Act
        val created = repository.create("new")

        // Assert
        assertFalse(created in deleted)
    }
}
