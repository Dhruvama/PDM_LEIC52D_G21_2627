package isel.pdm.droidmentor.domain.chat

import java.net.URI

/**
 * Who wrote a [ChatMessage]: the person using the app ([USER]) or the
 * Gemini-backed senior Android mentor ([MENTOR]).
 */
enum class Author { USER, MENTOR }

/**
 * A single message shown in the Active Chat screen.
 *
 * @property id Unique identifier of the message within the chat.
 * @property author Who wrote the message.
 * @property text The message body. May contain Markdown code fences (```), which are
 * rendered later by the message bubble.
 * @property imageUri Optional image attached to the message, or `null` if there is none.
 *
 * Invariants: the id is positive; a user message has text or an image; only the user attaches
 * images. A mentor message may have empty text (e.g. while its reply is still arriving).
 */
data class ChatMessage(
    val id: Long,
    val author: Author,
    val text: String,
    val imageUri: URI? = null,
) {
    init {
        require(id > 0) { "The id of a message must be positive, but was $id" }
        if (author == Author.USER)
            require(text.isNotBlank() || imageUri != null) { "A user message must have text or an image" }
        else
            require(imageUri == null) { "Only the user attaches images" }
    }
}