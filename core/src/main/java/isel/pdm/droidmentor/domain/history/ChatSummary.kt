package isel.pdm.droidmentor.domain.history

/**
 * A saved chat, summarised: its title, last message and how many messages it has.
 *
 * @property id Identifier of the chat, used to open it in the Active Chat screen.
 * @property title Title of the chat. `null` means it has no title yet; the screen then
 * shows the "New chat" string.
 * @property lastMessage Text of the last message, shown as a preview below the title.
 * @property lastUpdatedMillis When the last message was sent, in milliseconds since the epoch.
 * @property messageCount How many messages the chat has.
 *
 * Invariants: the id is positive; the title, if any, is not blank; the time and the number of
 * messages are not negative.
 */
data class ChatSummary(
    val id: Long,
    val title: String?,
    val lastMessage: String,
    val lastUpdatedMillis: Long,
    val messageCount: Int,
) {
    init {
        require(id > 0) { "The id of a chat must be positive, but was $id" }
        require(title == null || title.isNotBlank()) { "A chat without title must have a null title, not a blank one" }
        require(lastUpdatedMillis >= 0) { "The last update cannot be before the epoch, but was $lastUpdatedMillis" }
        require(messageCount >= 0) { "The number of messages cannot be negative, but was $messageCount" }
    }
}

/**
 * Whether this chat matches the search [query]: its title or last message contains it,
 * ignoring case. A blank query matches every chat.
 */
fun ChatSummary.matches(query: String): Boolean {
    val trimmed = query.trim()
    return trimmed.isEmpty() ||
            (title ?: "").contains(trimmed, ignoreCase = true) ||
            lastMessage.contains(trimmed, ignoreCase = true)
}