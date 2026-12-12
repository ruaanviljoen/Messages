package org.fossify.messages.helpers

import android.content.Context
import android.os.Handler
import android.os.Looper
import org.fossify.commons.extensions.getMyContactsCursor
import org.fossify.commons.helpers.MyContactsContentProvider
import org.fossify.commons.helpers.ensureBackgroundThread
import org.fossify.messages.extensions.clearExpiredScheduledMessages
import org.fossify.messages.extensions.config
import org.fossify.messages.extensions.conversationsDB
import org.fossify.messages.extensions.getConversations
import org.fossify.messages.extensions.getMessages
import org.fossify.messages.extensions.insertOrUpdateConversation
import org.fossify.messages.extensions.messagesDB
import org.fossify.messages.models.Conversation

/**
 * Loads the inbox list: first the app's saved copy, then the phone's message store, which updates the saved copy.
 * [show] gets each list on the main thread, and whether it is the saved copy.
 */
class InboxLoader(
    private val context: Context,
    private val show: (conversations: ArrayList<Conversation>, cached: Boolean) -> Unit,
    private val readStore: () -> List<Conversation> = { context.readConversationStore() },
) {
    private val mainThread = Handler(Looper.getMainLooper())

    fun load() {
        ensureBackgroundThread {
            val conversations = try {
                ArrayList(context.conversationsDB.getNonArchived())
            } catch (_: Exception) {
                ArrayList()
            }

            val archived = try {
                context.conversationsDB.getAllArchived()
            } catch (_: Exception) {
                listOf()
            }

            val inboxConversations = context.withoutStoredSpamOnly(conversations)
            mainThread.post {
                show(inboxConversations, true)
                ensureBackgroundThread { loadFromStore(ArrayList(conversations + archived)) }
            }
            conversations.forEach {
                context.clearExpiredScheduledMessages(it.threadId)
            }
        }
    }

    private fun loadFromStore(cachedConversations: ArrayList<Conversation>) {
        val conversations = readStore()
        addNewConversations(conversations, cachedConversations)
        removeDeletedConversations(conversations, cachedConversations)
        updateChangedConversations(conversations, cachedConversations)

        val allConversations = context.withoutSpamOnly(context.conversationsDB.getNonArchived())
        mainThread.post { show(allConversations, false) }

        if (context.config.appRunCount == 1) {
            saveMessages(conversations)
        }
    }

    private fun addNewConversations(conversations: List<Conversation>, cachedConversations: ArrayList<Conversation>) {
        conversations.forEach { clonedConversation ->
            val threadIds = cachedConversations.map { it.threadId }
            if (!threadIds.contains(clonedConversation.threadId)) {
                context.conversationsDB.insertOrUpdate(clonedConversation)
                cachedConversations.add(clonedConversation)
            }
        }
    }

    private fun removeDeletedConversations(conversations: List<Conversation>, cachedConversations: List<Conversation>) {
        cachedConversations.forEach { cachedConversation ->
            val threadId = cachedConversation.threadId

            val isTemporaryThread = cachedConversation.isScheduled
            val isConversationDeleted = !conversations.map { it.threadId }.contains(threadId)
            if (isConversationDeleted && !isTemporaryThread) {
                context.conversationsDB.deleteThreadId(threadId)
            }

            val newConversation = conversations.find { it.phoneNumber == cachedConversation.phoneNumber }
            if (isTemporaryThread && newConversation != null) {
                // delete the original temporary thread and move any scheduled messages to the new thread
                context.conversationsDB.deleteThreadId(threadId)
                context.messagesDB.getScheduledThreadMessages(threadId).forEach { message ->
                    context.messagesDB.insertOrUpdate(message.copy(threadId = newConversation.threadId))
                }
                context.insertOrUpdateConversation(newConversation, cachedConversation)
            }
        }
    }

    private fun updateChangedConversations(conversations: List<Conversation>, cachedConversations: List<Conversation>) {
        cachedConversations.forEach { cachedConv ->
            val conv = conversations.find {
                it.threadId == cachedConv.threadId && !Conversation.areContentsTheSame(old = cachedConv, new = it)
            }
            if (conv != null) {
                // Note from upstream: a scheduled message's date is reset here, so conversations with scheduled
                // messages keep their original date.
                context.insertOrUpdateConversation(conv)
            }
        }
    }

    // the first run keeps every message, so that conversations open quickly
    @Suppress("SpreadOperator")
    private fun saveMessages(conversations: List<Conversation>) {
        conversations.map { it.threadId }.forEach { threadId ->
            val messages = context.getMessages(threadId, includeScheduledMessages = false)
            messages.chunked(MESSAGES_PER_INSERT).forEach { currentMessages ->
                context.messagesDB.insertMessages(*currentMessages.toTypedArray())
            }
        }
    }

    private companion object {
        const val MESSAGES_PER_INSERT = 30
    }
}

private fun Context.readConversationStore(): List<Conversation> {
    val privateCursor = getMyContactsCursor(favoritesOnly = false, withPhoneNumbersOnly = true)
    val privateContacts = MyContactsContentProvider.getSimpleContacts(this, privateCursor)
    return getConversations(privateContacts = privateContacts)
}
