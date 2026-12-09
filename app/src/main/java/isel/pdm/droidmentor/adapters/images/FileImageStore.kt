package isel.pdm.droidmentor.adapters.images

import isel.pdm.droidmentor.domain.chat.images.ImageSource
import isel.pdm.droidmentor.domain.chat.images.ImageStore
import isel.pdm.droidmentor.domain.chat.images.ImageUnavailableException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.net.URI
import java.security.MessageDigest

/**
 * An [ImageStore] that keeps the copies as files in the given [directory] (e.g. a directory of
 * the app's internal storage). It is also the [ImageSource] of its copies.
 *
 * The copies are identified by URIs of the [SCHEME] scheme, whose path is the file's name (e.g.
 * chat-image://3f2a…), instead of the files' paths, which may differ between devices.
 *
 * Each file is named after the SHA-256 hash of its source URI, so that the same image is copied
 * once. Each photo taken with the camera must therefore have its own URI. As names are restricted
 * to hashes, the store's URIs cannot refer to files outside the [directory] (e.g.
 * chat-image://../secrets).
 *
 * As the same copy may be shared by several messages, copies are not deleted with them: the ones
 * no message refers to anymore are deleted all at once, with [deleteAllExcept], when the app
 * starts.
 *
 * @param directory The directory where the copies are kept. It is created when needed.
 * @param original The source the original images, to be copied, are read from (e.g. the
 * gallery). Not to be confused with the store itself, which is the source of the copies.
 * @param ioDispatcher The dispatcher where the file system is accessed.
 */
class FileImageStore(
    private val directory: File,
    private val original: ImageSource,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ImageStore, ImageSource {

    /**
     * Excludes [store] while [deleteAllExcept] runs, so that a copy being stored, whose message
     * is not saved yet, is never taken as unreferenced.
     */
    private val mutex = Mutex()

    /**
     * Copies the image at the given [source] to a file of the [directory], named after the hash
     * of [source]. If that file already exists, the image is not read again. Waits for
     * [deleteAllExcept], if it is running.
     * @param source The URI of the image to be copied (e.g. a content URI). If it is already one
     * of the store's URIs, it is returned as it is.
     * @return The URI of the copy, of the [SCHEME] scheme.
     * @throws ImageUnavailableException If the image cannot be read from [original], or its copy
     * cannot be written.
     */
    override suspend fun store(source: URI): URI {
        if (source.scheme == SCHEME)
            return source
        val name = nameOf(source)   // calculate hash
        val copy = URI.create("$SCHEME://$name")
        mutex.withLock {
            if (withContext(ioDispatcher) { File(directory, name).exists() })
                return copy
            val content = original.read(source)
            withContext(ioDispatcher) { write(name, content) }
        }
        return copy
    }

    /**
     * Reads the content of the COPY at the given [uri].
     * @param uri The URI of the copy, as returned by [store].
     * @return The bytes of the image.
     * @throws ImageUnavailableException If [uri] is not one of the store's URIs, or the copy
     * does not exist or cannot be read.
     */
    override suspend fun read(uri: URI): ByteArray {
        val file = fileOf(uri) ?: throw ImageUnavailableException("Not a copy of this store: $uri")
        return withContext(ioDispatcher) {
            try {
                file.readBytes()
            } catch (e: IOException) {
                throw ImageUnavailableException("The copy could not be read: $uri", e)
            }
        }
    }

    /**
     * Writes the given content to the file with the given name. It is written to a temporary
     * file first, which is then renamed, so that a partially written copy is never read (e.g. if
     * the app is killed while writing it). If writing fails, the temporary file is deleted; if
     * the app is killed, it is left behind and deleted by [deleteAllExcept].
     * @param name The name of the copy's file, as given by [nameOf].
     * @param content The bytes of the image.
     * @throws ImageUnavailableException If the file cannot be written or renamed.
     */
    private fun write(name: String, content: ByteArray) {
        try {
            directory.mkdirs()
            val temporary = File.createTempFile(name.take(TEMPORARY_PREFIX_LENGTH), TEMPORARY_SUFFIX, directory)
            try {
                temporary.writeBytes(content)
                if (!temporary.renameTo(File(directory, name)))
                    throw IOException("The copy could not be renamed: $name")
            } finally {
                temporary.delete()   // no effect once it is renamed
            }
        } catch (e: IOException) {
            throw ImageUnavailableException("The copy could not be written: $name", e)
        }
    }

    /**
     * Deletes the file of the copy at the given [uri]. Has no effect if [uri] is not one of the
     * store's URIs, or if the copy does not exist.
     * @param uri The URI of the copy, as returned by [store].
     * @throws ImageUnavailableException If the copy exists, but cannot be deleted.
     */
    override suspend fun delete(uri: URI) {
        val file = fileOf(uri) ?: return
        withContext(ioDispatcher) {
            if (file.exists() && !file.delete())
                throw ImageUnavailableException("The copy could not be deleted: $uri")
        }
    }

    /**
     * Deletes every copy that is not among the [referenced] ones (e.g. the images of the saved
     * messages). Copies that cannot be deleted are left for the next time. The temporary files
     * left behind by copies that were never completed (e.g. because the app was killed while
     * writing them) are deleted as well.
     *
     * The lock is taken before anything else, even before [referenced] is called, and [store]
     * waits for it: no image is stored between reading the references and deleting the copies.
     * Still, a copy stored before this is called, whose message is saved after [referenced] is
     * called, would be deleted. Hence, this must only be called when the app starts, before any
     * image is stored.
     * @param referenced Gives the URIs of the copies to keep (e.g. reads them from the
     * database). Other URIs among them are ignored. Called with the lock held.
     * @return The number of copies deleted, not counting the temporary files.
     */
    suspend fun deleteAllExcept(referenced: suspend () -> Set<URI>): Int = mutex.withLock {
        val kept = referenced().mapNotNullTo(mutableSetOf()) { fileOf(it)?.name }
        withContext(ioDispatcher) {
            val files = directory.listFiles().orEmpty()
            files.filter { it.name.endsWith(TEMPORARY_SUFFIX) }.forEach { it.delete() }
            files.filter { NAME.matches(it.name) && it.name !in kept }
                .count { it.delete() }
        }
    }

    /**
     * The file of the copy with the given URI. The file may not exist.
     * @param uri A URI, of any scheme.
     * @return The file in the [directory], or `null` if [uri] is not one of the store's URIs
     * (i.e. its scheme is not [SCHEME], or its name is not a [NAME]).
     */
    private fun fileOf(uri: URI): File? {
        if (uri.scheme != SCHEME)
            return null
        val name = uri.toString().substringAfter("://")
        return if (NAME.matches(name)) File(directory, name) else null
    }

    companion object {
        /** The scheme of the store's URIs. */
        const val SCHEME = "chat-image"

        /** The names of the copies: the hexadecimal SHA-256 hash of their source. */
        private val NAME = Regex("[0-9a-f]{64}")

        /**
         * How many characters of the copy's name prefix its temporary file, so that it can be
         * told which copy it belongs to. Must be at least 3, as required by [File.createTempFile].
         */
        private const val TEMPORARY_PREFIX_LENGTH = 8

        /** The suffix of the temporary files. */
        private const val TEMPORARY_SUFFIX = ".tmp"

        /**
         * The name of the copy of the image at the given source.
         * @param source The URI of the image.
         * @return The hexadecimal SHA-256 hash of [source]: 64 lowercase hexadecimal digits,
         * which always match [NAME].
         */
        private fun nameOf(source: URI): String =
            MessageDigest.getInstance("SHA-256")
                .digest(source.toString().toByteArray())
                .joinToString("") { "%02x".format(it) }
    }
}
