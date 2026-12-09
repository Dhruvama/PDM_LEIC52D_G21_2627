package isel.pdm.droidmentor.adapters.images

import isel.pdm.droidmentor.domain.chat.images.ImageSource
import isel.pdm.droidmentor.domain.chat.images.ImageUnavailableException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Test
import java.net.URI
import kotlin.test.assertFailsWith

/** Tests for [SchemeImageSource]: each URI is read from the source of its scheme. */
class SchemeImageSourceTests {

    private val gallery = ImageSource { byteArrayOf(1) }
    private val copies = ImageSource { byteArrayOf(2) }

    private val sut = SchemeImageSource(mapOf("content" to gallery, FileImageStore.SCHEME to copies))

    @Test
    fun `images are read from the source of their scheme`() = runTest {
        assertArrayEquals(byteArrayOf(1), sut.read(URI("content://media/picker/0/42")))
        assertArrayEquals(byteArrayOf(2), sut.read(URI("${FileImageStore.SCHEME}://abc")))
    }

    @Test
    fun `schemes are case insensitive`() = runTest {
        assertArrayEquals(byteArrayOf(1), sut.read(URI("CONTENT://media/picker/0/42")))
    }

    @Test
    fun `images of unsupported schemes are unavailable`() = runTest {
        assertFailsWith<ImageUnavailableException> { sut.read(URI("https://example.com/a.jpg")) }
    }

    @Test
    fun `URIs without a scheme are unavailable`() = runTest {
        assertFailsWith<ImageUnavailableException> { sut.read(URI("images/a.jpg")) }
    }
}
