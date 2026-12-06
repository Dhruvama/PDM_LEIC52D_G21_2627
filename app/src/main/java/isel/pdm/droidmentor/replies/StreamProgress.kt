package isel.pdm.droidmentor.replies

import isel.pdm.droidmentor.domain.PersistenceException
import isel.pdm.droidmentor.domain.chat.RemoteServiceException

/** A mentor reply as saved so far: the message with the given [messageId] has [text]. */
data class StreamedReply(val messageId: Long, val text: String)

/** How the reply to a chat is going, as given by [ReplyStreamer]. */
sealed interface ReplyProgress {
    /** The reply was asked and nothing has arrived yet; there is no message for it yet. */
    data object Pending : ReplyProgress

    /** Part of the reply has arrived and is saved as [reply]; more is coming. */
    data class Streaming(val reply: StreamedReply) : ReplyProgress

    /** The whole reply arrived and is saved as [reply]. The last value. */
    data class Done(val reply: StreamedReply) : ReplyProgress

    /**
     * The reply failed with [cause], a [RemoteServiceException] or a [PersistenceException].
     * The part that had arrived was deleted. The last value.
     */
    data class Failed(val cause: Exception) : ReplyProgress
}

/** The reply as saved so far, or `null` if nothing of it is saved ([ReplyProgress.Pending] or [ReplyProgress.Failed]). */
val ReplyProgress.getSavedReply: StreamedReply?
    get() = when (this) {
        is ReplyProgress.Streaming -> reply
        is ReplyProgress.Done -> reply
        ReplyProgress.Pending, is ReplyProgress.Failed -> null
    }

/** How much of the reply has arrived and is saved, in characters. */
val ReplyProgress.arrivedLength: Int
    get() = getSavedReply?.text?.length ?: 0

/** Whether this is the last value of a progress ([ReplyProgress.Done] or [ReplyProgress.Failed]). */
val ReplyProgress.isFinished: Boolean
    get() = this is ReplyProgress.Done || this is ReplyProgress.Failed