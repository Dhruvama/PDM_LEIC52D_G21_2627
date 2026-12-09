package isel.pdm.droidmentor.domain.chat.images

import isel.pdm.droidmentor.domain.chat.ChatMessage
import java.net.URI

/**
 * Contract for the store that keeps local copies of the images attached to messages.
 *
 * Images picked from the gallery or taken with the camera are only readable for a while, so they
 * are copied, and messages keep the URI of the copy (see [ChatMessage.imageUri]).
 */
interface ImageStore {
    /**
     * Stores a local copy of the image at the given [source], if there is none yet. Images are
     * identified by their source, so the same image is copied once, however many times it is
     * stored. Storing a copy (i.e. a URI of this store) has no effect.
     * @param source The URI of the image to be copied (e.g. a content URI).
     * @return The URI of the local copy, which can be read through an [ImageSource] that
     * supports the store's URIs.
     * @throws ImageUnavailableException If the image cannot be read, or its copy cannot be
     * written.
     */
    suspend fun store(source: URI): URI

    /**
     * Deletes the local copy at the given [uri]. Has no effect if it is not one of the store's
     * URIs, or if the copy does not exist. As the same copy may be shared, it must only be deleted
     * once no message refers to it.
     * @param uri The URI of the local copy.
     * @throws ImageUnavailableException If the copy exists, but cannot be deleted.
     */
    suspend fun delete(uri: URI)
}

