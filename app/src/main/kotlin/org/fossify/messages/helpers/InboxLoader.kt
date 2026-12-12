package org.fossify.messages.helpers

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import org.fossify.commons.helpers.ensureBackgroundThread
import org.fossify.messages.extensions.clearExpiredScheduledMessages
import org.fossify.messages.extensions.config
import org.fossify.messages.extensions.conversationsDB
import org.fossify.messages.models.Conversation
import java.util.concurrent.atomic.AtomicBoolean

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
    private val messagesSaved = AtomicBoolean(false)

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
        // showing the list hid the loading bar
        if (running) {
            loading()
        }
    }

    // the message store can fail in many ways on different phones, and a failed load must not stop later ones
    @Suppress("TooGenericExceptionCaught")
    private fun start() {
        running = true
        val covered = requests
        val first = !shownOnce
        if (!first) {
            loading()
        }
        ensureBackgroundThread {
            var stored: List<Conversation>? = null
            try {
                stored = loadOnce(showSaved = first)
            } catch (e: Exception) {
                Log.e(TAG, "Loading the inbox failed", e)
            } finally {
                val loaded = stored != null
                mainThread.post { finish(covered, loaded) }
            }

            // Keeping every message, on the first run, is slow, so later loads do not wait for it.
            if (stored != null && context.config.appRunCount == 1 && !messagesSaved.getAndSet(true)) {
                context.saveMessages(stored)
            }
        }
    }

    // Returns the conversations read from the message store.
    private fun loadOnce(showSaved: Boolean): List<Conversation> {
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
        return loadFromStore(ArrayList(conversations + archived))
    }

    private fun loadFromStore(cachedConversations: ArrayList<Conversation>): List<Conversation> {
        val conversations = readStore()
        context.updateSavedConversations(conversations, cachedConversations)

        val allConversations = context.withoutSpamOnly(context.conversationsDB.getNonArchived())
        mainThread.post { deliver(allConversations, cached = false) }
        return conversations
    }

    private fun deliver(conversations: ArrayList<Conversation>, cached: Boolean) {
        shownOnce = true
        lastList = conversations
        lastCached = cached
        show(conversations.filterNotTo(ArrayList()) { it.threadId in hidden }, cached)
    }

    // A load that started after a change has read it, so what that change hid can show again if it is still there.
    // A failed load showed nothing new, so it keeps everything hidden and shows the list again to end the loading bar.
    private fun finish(covered: Int, loaded: Boolean) {
        running = false
        if (!loaded) {
            if (shownOnce) {
                deliver(lastList, lastCached)
            }
        } else if (hidden.values.removeAll { it < covered }) {
            deliver(lastList, lastCached)
        }
        if (pending) {
            pending = false
            start()
        }
    }

    private companion object {
        const val TAG = "InboxLoader"
    }
}
