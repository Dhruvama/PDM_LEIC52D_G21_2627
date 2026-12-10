package isel.pdm.droidmentor.adapters.gemini

import android.util.Log
import isel.pdm.droidmentor.buildLogTag
import isel.pdm.droidmentor.domain.chat.ChatMessage
import isel.pdm.droidmentor.domain.chat.images.ImageSource
import isel.pdm.droidmentor.domain.chat.images.ImageUnavailableException
import java.net.URI
import kotlin.io.encoding.Base64

private val logTag = buildLogTag("GeminiImages")

/**
 * Reads the images of the given [history] from this source, ready to be sent to Gemini within
 * the request (see [geminiRequestOf]). Each image is read once, even if several messages have it.
 *
 * An image that cannot be read (e.g. its copy was not restored from a backup), or whose format
 * Gemini does not support, is left out with a warning in the log, so that the chat can still go
 * on: [toGeminiContent] tells the model about it instead.
 *
 * @param history The messages whose images are to be sent.
 * @return The images that can be sent, by URI.
 */
internal suspend fun ImageSource.readInlineImages(history: List<ChatMessage>): Map<URI, GeminiInlineData> =
    history.mapNotNull { it.imageUri }
        .distinct()
        .mapNotNull { uri -> readInlineImage(uri)?.let { uri to it } }
        .toMap()

/**
 * Reads the image at [uri], ready to be sent to Gemini.
 * @return The image, or `null` if it cannot be read or its format is not supported.
 */
private suspend fun ImageSource.readInlineImage(uri: URI): GeminiInlineData? {
    val content = try {
        read(uri)
    } catch (e: ImageUnavailableException) {
        Log.w(logTag, "image not sent, as it is unavailable: $uri", e)
        return null
    }
    val mimeType = imageMimeTypeOf(content)
    if (mimeType == null) {
        Log.w(logTag, "image not sent, as Gemini does not support its format: $uri")
        return null
    }
    return GeminiInlineData(mimeType = mimeType, data = Base64.encode(content))
}

/**
 * The MIME type of the given encoded image, told by its first bytes (its "magic number"), as the
 * images' copies have no extension. Only the formats Gemini supports are recognized: PNG, JPEG,
 * WebP, HEIC and HEIF.
 * @param content The encoded content of the image.
 * @return The MIME type (e.g. "image/png"), or `null` if the format is not one of those.
 */
internal fun imageMimeTypeOf(content: ByteArray): String? = when {
    content.startsWith(PNG_SIGNATURE) -> "image/png"
    content.startsWith(JPEG_SIGNATURE) -> "image/jpeg"
    content.hasAscii(0, "RIFF") && content.hasAscii(8, "WEBP") -> "image/webp"
    content.hasAscii(4, "ftyp") -> when (content.ascii(8, 4)) {
        in HEIC_BRANDS -> "image/heic"
        in HEIF_BRANDS -> "image/heif"
        else -> null
    }
    else -> null
}

private val PNG_SIGNATURE = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
private val JPEG_SIGNATURE = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte())

/** The brands of the ISO media files (ftyp box) that are HEIC images (HEVC encoded). */
private val HEIC_BRANDS = setOf("heic", "heix", "hevc", "hevx")

/** The brands of the ISO media files (ftyp box) that are HEIF images of other encodings. */
private val HEIF_BRANDS = setOf("mif1", "msf1", "heif")

/** Whether this array starts with the given [prefix]. */
private fun ByteArray.startsWith(prefix: ByteArray): Boolean =
    size >= prefix.size && prefix.indices.all { this[it] == prefix[it] }

/** The [length] bytes of this array from [offset], as ASCII, or `null` if it is too short. */
private fun ByteArray.ascii(offset: Int, length: Int): String? =
    if (size < offset + length) null else String(this, offset, length, Charsets.US_ASCII)

/** Whether this array has the given ASCII [text] at [offset]. */
private fun ByteArray.hasAscii(offset: Int, text: String): Boolean = ascii(offset, text.length) == text
