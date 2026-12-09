package isel.pdm.droidmentor.adapters.images

import isel.pdm.droidmentor.domain.chat.images.ImageSource
import isel.pdm.droidmentor.domain.chat.images.ImageUnavailableException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.URI
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * Tests for [FileImageStore]: copies, sharing of a copy by the same source, and the deletion of
 * the copies that are no longer referenced.
 */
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

        val deleted = sut.deleteAllExcept(referenced = setOf(photo))

        assertEquals(1, deleted)
        assertArrayEquals(byteArrayOf(1), sut.read(photo))
        assertFailsWith<ImageUnavailableException> { sut.read(screenshot) }
    }

    @Test
    fun `referenced URIs that are not copies are ignored`() = runTest {
        val photo = sut.store(PHOTO)

        val deleted = sut.deleteAllExcept(referenced = setOf(PHOTO))

        assertEquals(1, deleted)
        assertFailsWith<ImageUnavailableException> { sut.read(photo) }
    }

    @Test
    fun `files that are not copies are left alone`() = runTest {
        sut.store(PHOTO)
        val other = File(directory, "notes.txt").apply { writeText("not a copy") }

        sut.deleteAllExcept(referenced = emptySet())

        assertTrue(other.exists())
    }

    @Test
    fun `deleting from a store with no copies deletes nothing`() = runTest {
        assertEquals(0, sut.deleteAllExcept(referenced = emptySet()))
    }
}
