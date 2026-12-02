package isel.pdm.droidmentor.data.room

import androidx.room.ColumnInfo
import isel.pdm.droidmentor.domain.history.ChatSummary

/**
 * A chat as listed in the Chat History screen, computed by the queries of [ConversationDao] from
 * the chat and its messages (see [ChatSummary] for the meaning of each property).
 */
data class ChatSummaryRow(
    val id: Long,
    val title: String?,
    @ColumnInfo(name = "last_message")
    val lastMessage: String,
    @ColumnInfo(name = "last_updated")
    val lastUpdated: Long,
    @ColumnInfo(name = "message_count")
    val messageCount: Int,
)

/** Converts this row to the corresponding domain summary. */
fun ChatSummaryRow.toChatSummary(): ChatSummary = ChatSummary(
    id = id,
    title = title,
    lastMessage = lastMessage,
    lastUpdatedMillis = lastUpdated,
    messageCount = messageCount,
)
