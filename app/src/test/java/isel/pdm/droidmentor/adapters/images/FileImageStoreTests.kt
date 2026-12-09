package isel.pdm.droidmentor.adapters.images

import isel.pdm.droidmentor.domain.chat.images.ImageSource
import isel.pdm.droidmentor.domain.chat.images.ImageUnavailableException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.URI
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Tests for [FileImageStore]: copies, sharing of a copy by the same source, and the deletion of
 * the copies that are no longer referenced.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class FileImageStoreTests {

    private companion object {
        val PHOTO = URI("content://media/picker/0/1")
        val SCREENSHOT = URI("content://media/picker/0/2")
    }

    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private val directory: File
        get() = File(temporaryFolder.root, "images")

    /** Serves one byte per image, the same for each source. Other sources are unavailable. */
    private val source = ImageSource { uri ->
        when (uri) {
            PHOTO -> byteArrayOf(1)
            SCREENSHOT -> byteArrayOf(2)
            else -> throw ImageUnavailableException("Not served: $uri")
        }
    }

    private val sut by lazy { FileImageStore(directory, source) }

    @Test
    fun `a stored image can be read through its copy`() = runTest {
        val copy = sut.store(PHOTO)

        assertEquals(FileImageStore.SCHEME, copy.scheme)
        assertArrayEquals(byteArrayOf(1), sut.read(copy))
    }

    @Test
    fun `the same source gives the same copy`() = runTest {
        assertEquals(sut.store(PHOTO), sut.store(PHOTO))
        assertEquals(1, directory.listFiles()!!.size)
    }

    @Test
    fun `an image that cannot be read is not stored`() = runTest {
        assertFailsWith<ImageUnavailableException> { sut.store(URI("content://gone/1")) }
    }

    @Test
    fun `copies that are not referenced are deleted`() = runTest {
        val photo = sut.store(PHOTO)
        val screenshot = sut.store(SCREENSHOT)

        val deleted = sut.deleteAllExcept { setOf(photo) }

        assertEquals(1, deleted)
        assertArrayEquals(byteArrayOf(1), sut.read(photo))
        assertFailsWith<ImageUnavailableException> { sut.read(screenshot) }
    }

    @Test
    fun `referenced URIs that are not copies are ignored`() = runTest {
        val photo = sut.store(PHOTO)

        val deleted = sut.deleteAllExcept { setOf(PHOTO) }

        assertEquals(1, deleted)
        assertFailsWith<ImageUnavailableException> { sut.read(photo) }
    }

    @Test
    fun `files that are not copies are left alone`() = runTest {
        sut.store(PHOTO)
        val other = File(directory, "notes.txt").apply { writeText("not a copy") }

        sut.deleteAllExcept { emptySet() }

        assertTrue(other.exists())
    }

    @Test
    fun `temporary files left by unfinished copies are deleted`() = runTest {
        val photo = sut.store(PHOTO)
        val unfinished = File(directory, "3f2a1b9c4812736451.tmp").apply { writeBytes(byteArrayOf(1)) }

        val deleted = sut.deleteAllExcept { setOf(photo) }

        assertEquals(0, deleted)
        assertFalse(unfinished.exists())
        assertArrayEquals(byteArrayOf(1), sut.read(photo))
    }

    @Test
    fun `storing leaves no temporary files`() = runTest {
        sut.store(PHOTO)

        assertTrue(directory.list()!!.none { it.endsWith(".tmp") })
    }

    @Test
    fun `deleting from a store with no copies deletes nothing`() = runTest {
        assertEquals(0, sut.deleteAllExcept { emptySet() })
    }

    @Test
    fun `an image stored during the cleanup is not deleted by it`() = runTest {
        // The files are accessed in the test's thread, so the order of the steps is deterministic
        val sut = FileImageStore(directory, source, ioDispatcher = StandardTestDispatcher(testScheduler))
        val messages = CompletableDeferred<Set<URI>>()
        val cleanup = launch { sut.deleteAllExcept { messages.await() } }
        runCurrent()   // the cleanup holds the lock, reading the messages

        val storing = async { sut.store(PHOTO) }
        runCurrent()
        assertFalse(storing.isCompleted)

        messages.complete(emptySet())   // no message refers to the photo yet
        cleanup.join()
        val copy = storing.await()

        assertArrayEquals(byteArrayOf(1), sut.read(copy))
    }

    @Test
    fun `a failed cleanup does not keep images from being stored`() = runTest {
        assertFailsWith<IllegalStateException> {
            sut.deleteAllExcept { throw IllegalStateException("messages could not be read") }
        }

        val copy = sut.store(PHOTO)

        assertArrayEquals(byteArrayOf(1), sut.read(copy))
    }
}
