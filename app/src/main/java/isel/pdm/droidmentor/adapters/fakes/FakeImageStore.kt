package isel.pdm.droidmentor.adapters.fakes

import isel.pdm.droidmentor.adapters.images.FileImageStore
import isel.pdm.droidmentor.domain.chat.images.ImageSource
import isel.pdm.droidmentor.domain.chat.images.ImageStore
import isel.pdm.droidmentor.domain.chat.images.ImageUnavailableException
import kotlinx.coroutines.delay
import java.net.URI
import kotlin.time.Duration.Companion.milliseconds

/**
 * A fake implementation of the [ImageStore] interface, keeping the copies in memory. Like
 * [FileImageStore], the same source always gives the same copy, with a URI of the
 * [FileImageStore.SCHEME] scheme, and storing a copy gives it back as is.
 *
 * Meant to be used only during development and in tests, confined to the main thread.
 *
 * @param available Whether the source images can be read. When `false`, [store] fails with
 * [ImageUnavailableException], as when the access to a gallery image expired.
 */
class FakeImageStore(var available: Boolean = true) : ImageStore, ImageSource {

    /** The copies, by URI: their content is the source URI they were copied from. */
    private val copies = mutableMapOf<URI, ByteArray>()

    /** The URIs of the copies kept right now. */
    val stored: Set<URI>
        get() = copies.keys.toSet()

    /** Waits 50 ms, to simulate copying the image. */
    override suspend fun store(source: URI): URI {
        if (source.scheme == FileImageStore.SCHEME) return source
        delay(50.milliseconds) // Simulate copying the image
        if (!available) throw ImageUnavailableException("Not available: $source")
        val copy = copyOf(source)
        copies.getOrPut(copy) { source.toString().toByteArray() }
        return copy
    }

    override suspend fun read(uri: URI): ByteArray =
        copies[uri] ?: throw ImageUnavailableException("No such copy: $uri")

    override suspend fun delete(uri: URI) {
        copies.remove(uri)
    }

    companion object {
        /** The URI of the copy of the image at the given [source]. */
        fun copyOf(source: URI): URI =
            URI.create("${FileImageStore.SCHEME}://${Integer.toHexString(source.toString().hashCode())}")
    }
}
