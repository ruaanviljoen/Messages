package org.fossify.messages.helpers

import android.content.Context
import android.os.Handler
import android.os.Looper
import org.fossify.commons.helpers.ensureBackgroundThread
import org.fossify.messages.extensions.clearExpiredScheduledMessages
import org.fossify.messages.extensions.config
import org.fossify.messages.extensions.conversationsDB
import org.fossify.messages.models.Conversation

/**
 * Loads the inbox list from the app's saved copy and the phone's message store, which updates the saved copy.
 *
 * Only one load runs at a time. A load asked for while one runs waits, and any number of such requests lead to one
 * more load. The saved copy is shown only on the first load; later loads show [loading] and then one updated list.
 * [show] gets each list on the main thread, and whether it is the saved copy. Call [load] and [hide] on the main
 * thread.
 */
class InboxLoader(
    private val context: Context,
    private val show: (conversations: ArrayList<Conversation>, cached: Boolean) -> Unit,
    private val loading: () -> Unit = {},
    private val readStore: () -> List<Conversation> = { context.readConversationStore() },
) {
    private val mainThread = Handler(Looper.getMainLooper())
    private var running = false
    private var pending = false
    private var shownOnce = false
    private var requests = 0

    // conversations just deleted or archived, with the number of loads asked for until then
    private val hidden = mutableMapOf<Long, Int>()
    private var lastList = ArrayList<Conversation>()
    private var lastCached = false

    fun load() {
        requests++
        if (running) {
            pending = true
        } else {
            start()
        }
    }

    /**
     * Takes conversations off the list at once, after they were deleted or archived. Loads asked for earlier may have
     * read them before the change, so they stay off until a load asked for afterwards has finished.
     */
    fun hide(threadIds: Collection<Long>) {
        threadIds.forEach { hidden[it] = requests }
        if (shownOnce) {
            deliver(lastList, lastCached)
        }
    }

    private fun start() {
        running = true
        val covered = requests
        val first = !shownOnce
        if (!first) {
            loading()
        }
        ensureBackgroundThread {
            try {
                run(showSaved = first)
            } finally {
                mainThread.post { finish(covered) }
            }
        }
    }

    private fun run(showSaved: Boolean) {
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

        if (showSaved) {
            val inboxConversations = context.withoutStoredSpamOnly(conversations)
            mainThread.post { deliver(inboxConversations, cached = true) }
        }
        conversations.forEach {
            context.clearExpiredScheduledMessages(it.threadId)
        }
        loadFromStore(ArrayList(conversations + archived))
    }

    private fun loadFromStore(cachedConversations: ArrayList<Conversation>) {
        val conversations = readStore()
        context.updateSavedConversations(conversations, cachedConversations)

        val allConversations = context.withoutSpamOnly(context.conversationsDB.getNonArchived())
        mainThread.post { deliver(allConversations, cached = false) }

        if (context.config.appRunCount == 1) {
            context.saveMessages(conversations)
        }
    }

    private fun deliver(conversations: ArrayList<Conversation>, cached: Boolean) {
        shownOnce = true
        lastList = conversations
        lastCached = cached
        show(conversations.filterNotTo(ArrayList()) { it.threadId in hidden }, cached)
    }

    // A load that started after a change has read it, so what that change hid can show again if it is still there.
    private fun finish(covered: Int) {
        running = false
        if (hidden.values.removeAll { it < covered }) {
            deliver(lastList, lastCached)
        }
        if (pending) {
            pending = false
            start()
        }
    }
}
