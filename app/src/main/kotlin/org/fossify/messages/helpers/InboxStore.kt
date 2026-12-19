package org.fossify.messages.helpers

import android.content.Context
import org.fossify.commons.extensions.getMyContactsCursor
import org.fossify.commons.helpers.MyContactsContentProvider
import org.fossify.messages.databases.MessagesDatabase
import org.fossify.messages.extensions.conversationsDB
import org.fossify.messages.extensions.getConversations
import org.fossify.messages.extensions.getMessages
import org.fossify.messages.extensions.insertOrUpdateConversation
import org.fossify.messages.extensions.messagesDB
import org.fossify.messages.models.Conversation

private const val MESSAGES_PER_INSERT = 30

/** Reads every conversation from the phone's message store. */
internal fun Context.readConversationStore(): List<Conversation> {
    val privateCursor = getMyContactsCursor(favoritesOnly = false, withPhoneNumbersOnly = true)
    val privateContacts = MyContactsContentProvider.getSimpleContacts(this, privateCursor)
    return getConversations(privateContacts = privateContacts)
}

/**
 * Brings the app's saved conversations in line with [conversations] from the message store. [cachedConversations] is
 * what was saved before the store was read.
 */
internal fun Context.updateSavedConversations(
    conversations: List<Conversation>,
    cachedConversations: ArrayList<Conversation>,
) {
    // in one go, so that a quick read of the saved copy never sees half of it
    MessagesDatabase.getInstance(this).runInTransaction {
        addNewConversations(conversations, cachedConversations)
        removeDeletedConversations(conversations, cachedConversations)
        updateChangedConversations(conversations, cachedConversations)
    }
}

private fun Context.addNewConversations(
    conversations: List<Conversation>,
    cachedConversations: ArrayList<Conversation>,
) {
    conversations.forEach { clonedConversation ->
        val threadIds = cachedConversations.map { it.threadId }
        // the store may have been read before the user deleted it
        if (!threadIds.contains(clonedConversation.threadId) && clonedConversation.threadId !in RemovedConversations) {
            conversationsDB.insertOrUpdate(clonedConversation)
            cachedConversations.add(clonedConversation)
        }
    }
}

private fun Context.removeDeletedConversations(
    conversations: List<Conversation>,
    cachedConversations: List<Conversation>,
) {
    cachedConversations.forEach { cachedConversation ->
        val threadId = cachedConversation.threadId

        val isTemporaryThread = cachedConversation.isScheduled
        val isConversationDeleted = !conversations.map { it.threadId }.contains(threadId)
        if (isConversationDeleted && !isTemporaryThread) {
            conversationsDB.deleteThreadId(threadId)
        }

        val newConversation = conversations.find { it.phoneNumber == cachedConversation.phoneNumber }
        if (isTemporaryThread && newConversation != null) {
            // delete the original temporary thread and move any scheduled messages to the new thread
            conversationsDB.deleteThreadId(threadId)
            messagesDB.getScheduledThreadMessages(threadId).forEach { message ->
                messagesDB.insertOrUpdate(message.copy(threadId = newConversation.threadId))
            }
            insertOrUpdateConversation(newConversation, cachedConversation)
        }
    }
}

private fun Context.updateChangedConversations(
    conversations: List<Conversation>,
    cachedConversations: List<Conversation>,
) {
    cachedConversations.forEach { cachedConv ->
        val conv = conversations.find {
            it.threadId == cachedConv.threadId && !Conversation.areContentsTheSame(old = cachedConv, new = it)
        }
        if (conv != null) {
            // Note from upstream: a scheduled message's date is reset here, so conversations with scheduled
            // messages keep their original date.
            updateConversation(conv)
        }
    }
}

// The store was read before this, so a conversation deleted or archived since then must stay that way. The app
// keeps its own archived state, so archiving done by another SMS app reaches it only for new conversations.
private fun Context.updateConversation(conversation: Conversation) {
    MessagesDatabase.getInstance(this).runInTransaction {
        val saved = conversationsDB.getConversationWithThreadId(conversation.threadId)
        if (saved != null && conversation.threadId !in RemovedConversations) {
            insertOrUpdateConversation(conversation.copy(isArchived = saved.isArchived), saved)
        }
    }
}

// the first run keeps every message, so that conversations open quickly
@Suppress("SpreadOperator")
internal fun Context.saveMessages(conversations: List<Conversation>) {
    conversations.map { it.threadId }.forEach { threadId ->
        val messages = getMessages(threadId, includeScheduledMessages = false)
        messages.chunked(MESSAGES_PER_INSERT).forEach { currentMessages ->
            messagesDB.insertMessages(*currentMessages.toTypedArray())
        }
    }
}
