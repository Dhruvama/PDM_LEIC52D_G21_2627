package isel.pdm.droidmentor.adapters.gemini

import io.ktor.util.decodeBase64Bytes
import isel.pdm.droidmentor.domain.chat.Author
import isel.pdm.droidmentor.domain.chat.ChatMessage
import isel.pdm.droidmentor.domain.chat.images.ImageSource
import isel.pdm.droidmentor.domain.chat.images.ImageUnavailableException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Test
import java.net.URI
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Reading the messages' images to send them to Gemini, and telling their format. */
class GeminiImagesTests {

    private companion object {
        val PNG = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 1, 2)
        val JPEG = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 3)

        /** An ISO media file (e.g. HEIC): the size of the ftyp box, "ftyp", then the brand. */
        fun isoMedia(brand: String) = byteArrayOf(0, 0, 0, 24) + "ftyp$brand".toByteArray()

        val SCREENSHOT = URI("chat-image://screenshot")
        val PHOTO = URI("chat-image://photo")
        val LOST = URI("chat-image://lost")
        val GIF = URI("chat-image://gif")
    }

    @Test
    fun `the formats Gemini supports are told by their first bytes`() {
        assertEquals("image/png", imageMimeTypeOf(PNG))
        assertEquals("image/jpeg", imageMimeTypeOf(JPEG))
        assertEquals("image/webp", imageMimeTypeOf("RIFF\u0000\u0000\u0000\u0000WEBPVP8 ".toByteArray()))
        assertEquals("image/heic", imageMimeTypeOf(isoMedia("heic")))
        assertEquals("image/heif", imageMimeTypeOf(isoMedia("mif1")))
    }

    @Test
    fun `other content has no supported format`() {
        assertNull(imageMimeTypeOf("GIF89a".toByteArray()))
        assertNull(imageMimeTypeOf(isoMedia("mp42"))) // A video
        assertNull(imageMimeTypeOf(byteArrayOf()))
        assertNull(imageMimeTypeOf(byteArrayOf(0x89.toByte(), 0x50))) // Too short
    }

    /** Serves each image, counting the reads. [LOST] is unavailable. */
    private class CountingSource : ImageSource {
        var reads = 0
        override suspend fun read(uri: URI): ByteArray {
            reads++
            return when (uri) {
                SCREENSHOT -> PNG
                PHOTO -> JPEG
                GIF -> "GIF89a".toByteArray()
                else -> throw ImageUnavailableException("Not served: $uri")
            }
        }
    }

    @Test
    fun `the images are read once each, in base64 with their format`() = runTest {
        val source = CountingSource()
        val history = listOf(
            ChatMessage(1L, Author.USER, "Look", SCREENSHOT),
            ChatMessage(2L, Author.MENTOR, "I see"),
            ChatMessage(3L, Author.USER, "And this", PHOTO),
            ChatMessage(4L, Author.USER, "Again", SCREENSHOT),
        )

        val images = source.readInlineImages(history)

        assertEquals(2, source.reads)
        assertEquals(setOf(SCREENSHOT, PHOTO), images.keys)
        assertEquals("image/png", images.getValue(SCREENSHOT).mimeType)
        assertArrayEquals(PNG, images.getValue(SCREENSHOT).data.decodeBase64Bytes())
        assertEquals("image/jpeg", images.getValue(PHOTO).mimeType)
    }

    @Test
    fun `unavailable and unsupported images are left out, without failing`() = runTest {
        val history = listOf(
            ChatMessage(1L, Author.USER, "Lost", LOST),
            ChatMessage(2L, Author.USER, "Animated", GIF),
            ChatMessage(3L, Author.USER, "Fine", PHOTO),
        )

        assertEquals(setOf(PHOTO), CountingSource().readInlineImages(history).keys)
    }
}
