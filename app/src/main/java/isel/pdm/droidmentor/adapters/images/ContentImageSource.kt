package isel.pdm.droidmentor.adapters.images

import android.content.ContentResolver
import androidx.core.net.toUri
import isel.pdm.droidmentor.domain.chat.images.ImageSource
import isel.pdm.droidmentor.domain.chat.images.ImageUnavailableException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.URI

/**
 * An [ImageSource] that reads images from content URIs, i.e. the ones picked from the gallery or
 * taken with the camera.
 *
 * The content is given as it is, in its original format and size.
 *
 * @param resolver Opens the content URIs.
 * @param ioDispatcher The dispatcher where the images are read.
 */
class ContentImageSource(
    private val resolver: ContentResolver,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ImageSource {

    /**
     * Reads the image at the given content [uri] as it is, on [ioDispatcher].
     * @param uri The content URI of the image (e.g. picked from the gallery).
     * @return The image's content, in its original format.
     * @throws ImageUnavailableException If [uri] is not a content URI, or the image cannot be
     * opened or read, or there is no access to it (e.g. the access given by the gallery has
     * expired).
     */
    override suspend fun read(uri: URI): ByteArray {
        if (uri.scheme != ContentResolver.SCHEME_CONTENT)
            throw ImageUnavailableException("Not a content URI: $uri")
        return withContext(ioDispatcher) {
            try {
                resolver.openInputStream(uri.toString().toUri())?.use { it.readBytes() }
                    ?: throw ImageUnavailableException("The image could not be opened: $uri")
            } catch (e: IOException) {
                throw ImageUnavailableException("The image could not be read: $uri", e)
            } catch (e: SecurityException) {
                throw ImageUnavailableException("No access to the image: $uri", e)
            }
        }
    }
}
