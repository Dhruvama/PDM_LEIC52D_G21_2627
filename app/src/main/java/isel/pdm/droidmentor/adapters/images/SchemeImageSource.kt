package isel.pdm.droidmentor.adapters.images

import isel.pdm.droidmentor.domain.chat.images.ImageSource
import isel.pdm.droidmentor.domain.chat.images.ImageUnavailableException
import java.net.URI

/**
 * Combines several sources into one, choosing by the URI's scheme (the part before `://`). Each
 * image is read from the source of its scheme: e.g. content://… (the gallery's or the camera's
 * images) from a [ContentImageSource], and chat-image://… (the local copies) from a
 * [FileImageStore]. Thus, whoever reads the images does not need to know where they are kept.
 *
 * Schemes are case insensitive, so the URI's scheme is looked up in lower case.
 *
 * @param sources The sources of each scheme, in lower case (e.g. "content").
 */
class SchemeImageSource(
    private val sources: Map<String, ImageSource>
) : ImageSource {

    /**
     * Reads the image at the given [uri] from the source of its scheme.
     * @param uri The URI of the image, of any of the supported schemes.
     * @return The image's encoded content, as given by the source of its scheme.
     * @throws ImageUnavailableException If [uri] has no scheme, or no source supports it, or the
     * source of its scheme cannot read the image.
     */
    override suspend fun read(uri: URI): ByteArray {
        val source = uri.scheme?.lowercase()?.let { sources[it] }
            ?: throw ImageUnavailableException("Unsupported scheme: $uri")
        return source.read(uri)
    }
}
