package org.fossify.messages.helpers

import android.content.Context
import android.provider.Telephony.Mms
import android.provider.Telephony.Sms
import org.fossify.commons.extensions.getLongValue
import org.fossify.commons.extensions.queryCursor
import org.fossify.messages.models.Conversation
import org.fossify.messages.models.FilteredMessage

// Unread messages in folders: the dots on the folders' chips, and the inbox's unread state, which leaves them out.

/** The folders that hold unread messages. Run it off the main thread. */
fun Context.getFoldersWithUnread(): Set<Long> = getUnreadFiled().mapTo(HashSet()) { it.folderId }

/** How many unread messages each conversation has in folders, by thread id. Run it off the main thread. */
fun Context.getUnreadFiledCounts(): Map<Long, Int> = getUnreadFiled().groupingBy { it.threadId }.eachCount()

/**
 * [this] conversations with their unread state counting only the messages that are not in folders, given how many
 * unread messages each has in folders ([unreadFiled], by thread id). The inbox shows them this way, so that a message
 * filed away does not make its conversation look unread.
 */
fun List<Conversation>.withoutFiledUnread(unreadFiled: Map<Long, Int>): ArrayList<Conversation> =
    mapTo(ArrayList()) { conversation ->
        val filed = unreadFiled[conversation.threadId]
        if (filed == null || conversation.read) {
            conversation
        } else {
            val left = (conversation.unreadCount - filed).coerceAtLeast(0)
            conversation.copy(read = left == 0, unreadCount = left)
        }
    }

// The unread messages in folders. Only the filed messages are read, in batches, and an entry whose id now belongs to
// another message is skipped.
private fun Context.getUnreadFiled(): List<FilteredMessage> {
    val unread = ArrayList<FilteredMessage>()
    val (mms, sms) = filteredDB.getFiled().partition { it.isMMS }
    sms.chunked(QUERY_BATCH_SIZE).forEach { batch ->
        val entries = batch.associateBy { it.id }
        val selection = "${Sms.READ} = 0 AND ${Sms._ID} IN (${batch.joinToString(",") { it.id.toString() }})"
        queryCursor(Sms.CONTENT_URI, arrayOf(Sms._ID, Sms.DATE), selection) { cursor ->
            val entry = entries[cursor.getLongValue(Sms._ID)] ?: return@queryCursor
            if ((cursor.getLongValue(Sms.DATE) / MILLIS_PER_SECOND).toInt() == entry.date) {
                unread += entry
            }
        }
    }
    mms.chunked(QUERY_BATCH_SIZE).forEach { batch ->
        val entries = batch.associateBy { it.id }
        val selection = "${Mms.READ} = 0 AND ${Mms._ID} IN (${batch.joinToString(",") { it.id.toString() }})"
        queryCursor(Mms.CONTENT_URI, arrayOf(Mms._ID, Mms.DATE), selection) { cursor ->
            val entry = entries[cursor.getLongValue(Mms._ID)] ?: return@queryCursor
            if (cursor.getLongValue(Mms.DATE).toInt() == entry.date) {
                unread += entry
            }
        }
    }
    return unread
}

private const val QUERY_BATCH_SIZE = 500
