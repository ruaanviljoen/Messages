package org.fossify.messages.helpers

import android.content.Context
import android.provider.Telephony.Mms
import android.provider.Telephony.Sms
import org.fossify.commons.extensions.getLongValue
import org.fossify.commons.extensions.queryCursor
import org.fossify.messages.models.Conversation
import org.fossify.messages.models.FilteredMessage

// Unread messages in folders: the dots on the folders' chips, and the inbox's unread state, which leaves them out.

/**
 * The unread received messages per conversation, by thread id: all of them, and those of them that are not in a
 * folder.
 */
class UnreadCounts(val all: Map<Long, Int>, val outsideFolders: Map<Long, Int>)

// An unread received message: its id, type, conversation and date in seconds.
private class UnreadMessage(val id: Long, val isMMS: Boolean, val threadId: Long, val date: Int)

// The unread received messages. They are usually few, so one query per type reads them all.
private fun Context.getUnreadMessages(): List<UnreadMessage> {
    val unread = ArrayList<UnreadMessage>()
    val sms = "${Sms.READ} = 0 AND ${Sms.TYPE} = ${Sms.MESSAGE_TYPE_INBOX}"
    queryCursor(Sms.CONTENT_URI, arrayOf(Sms._ID, Sms.THREAD_ID, Sms.DATE), sms) {
        val date = (it.getLongValue(Sms.DATE) / MILLIS_PER_SECOND).toInt()
        unread += UnreadMessage(it.getLongValue(Sms._ID), false, it.getLongValue(Sms.THREAD_ID), date)
    }
    val mms = "${Mms.READ} = 0 AND ${Mms.MESSAGE_BOX} = ${Mms.MESSAGE_BOX_INBOX}"
    queryCursor(Mms.CONTENT_URI, arrayOf(Mms._ID, Mms.THREAD_ID, Mms.DATE), mms) {
        val date = it.getLongValue(Mms.DATE).toInt()
        unread += UnreadMessage(it.getLongValue(Mms._ID), true, it.getLongValue(Mms.THREAD_ID), date)
    }
    return unread
}

// The folder entries of [unread] messages; an entry whose id now belongs to another message is skipped.
private fun Context.filedEntries(unread: List<UnreadMessage>): Map<UnreadMessage, FilteredMessage> {
    val filed = filteredDB.getFiled().associateBy { it.id to it.isMMS }
    return unread.mapNotNull { message ->
        filed[message.id to message.isMMS]?.takeIf { it.date == message.date }?.let { message to it }
    }.toMap()
}

/** The folders that hold unread messages. Run it off the main thread. */
fun Context.getFoldersWithUnread(): Set<Long> =
    filedEntries(getUnreadMessages()).values.mapTo(HashSet()) { it.folderId }

/** The unread messages in a folder per conversation, by thread id. Run it off the main thread. */
fun Context.getUnreadInFolder(folderId: Long): Map<Long, Int> =
    filedEntries(getUnreadMessages()).values.filter { it.folderId == folderId }.groupingBy { it.threadId }.eachCount()

/** The unread received messages per conversation, read fresh from the phone's store. Run it off the main thread. */
fun Context.getUnreadCounts(): UnreadCounts {
    val unread = getUnreadMessages()
    val filed = filedEntries(unread)
    return UnreadCounts(
        all = unread.groupingBy { it.threadId }.eachCount(),
        outsideFolders = unread.filterNot { it in filed }.groupingBy { it.threadId }.eachCount()
    )
}

/**
 * [this] conversations with their unread state counting only the messages that are not in folders. The inbox shows
 * them this way, so that a message filed away does not make its conversation look unread. A conversation whose unread
 * messages are all outside folders, or that has none, keeps its own state, such as one the user marked as unread.
 */
fun List<Conversation>.withoutFiledUnread(counts: UnreadCounts): ArrayList<Conversation> =
    mapTo(ArrayList()) { conversation ->
        val all = counts.all[conversation.threadId] ?: 0
        val outside = counts.outsideFolders[conversation.threadId] ?: 0
        if (conversation.read || all == outside) {
            conversation
        } else {
            conversation.copy(read = outside == 0, unreadCount = outside)
        }
    }
