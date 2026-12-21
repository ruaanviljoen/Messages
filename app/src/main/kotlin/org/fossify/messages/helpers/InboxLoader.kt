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
import java.util.concurrent.atomic.AtomicLong

/**
 * Loads the inbox list. Each [load] shows the app's saved copy at once, which deleting, archiving and reading update
 * straight away, and then checks the phone's message store in the background, which is slow and updates the saved copy.
 *
 * Only one check of the store runs at a time; any number of loads asked for while one runs lead to one more. Of the
 * lists read, only the one read last is shown, so an older read never replaces a newer one. Conversations in
 * [RemovedConversations] are never shown. [show] gets each list on the main thread, and whether it is the saved copy
 * read on start. Call [load] and [showWithoutRemoved] on the main thread.
 */
class InboxLoader(
    private val context: Context,
    private val show: (conversations: ArrayList<Conversation>, cached: Boolean) -> Unit,
    private val readStore: () -> List<Conversation> = { context.readConversationStore() },
) {
    private val mainThread = Handler(Looper.getMainLooper())
    private val reads = AtomicLong()
    private val messagesSaved = AtomicBoolean(false)
    private var checking = false
    private var checkPending = false
    private var reading = false
    private var readPending = false
    private var checkedOnce = false
    private var shownOnce = false
    private var lastRead = 0L
    private var lastList = ArrayList<Conversation>()
    private var lastCached = false

    fun load() {
        if (reading) {
            readPending = true
        } else {
            startRead()
        }
        if (checking) {
            checkPending = true
        } else {
            startCheck()
        }
    }

    /** Shows the list again at once without conversations just deleted or archived. */
    fun showWithoutRemoved() {
        if (shownOnce) {
            deliver(lastList, lastCached, lastRead)
        }
    }

    // Until the store has been checked once, as on the first run, the saved copy may be empty or old.
    @Suppress("TooGenericExceptionCaught")
    private fun startRead() {
        reading = true
        val cached = !checkedOnce
        ensureBackgroundThread {
            val read = reads.incrementAndGet()
            var conversations: ArrayList<Conversation>? = null
            try {
                conversations = context.withoutStoredSpamOnly(context.conversationsDB.getNonArchived())
            } catch (e: Exception) {
                Log.e(TAG, "Reading the saved conversations failed", e)
            } finally {
                mainThread.post {
                    conversations?.let { deliver(it, cached, read) }
                    finishRead()
                }
            }
        }
    }

    private fun finishRead() {
        reading = false
        if (readPending) {
            readPending = false
            startRead()
        }
    }

    // the message store can fail in many ways on different phones, and a failed check must not stop later ones
    @Suppress("TooGenericExceptionCaught")
    private fun startCheck() {
        checking = true
        ensureBackgroundThread {
            val started = RemovedConversations.now()
            var stored: List<Conversation>? = null
            try {
                stored = checkStore()
            } catch (e: Exception) {
                Log.e(TAG, "Loading the inbox failed", e)
            } finally {
                val checked = stored != null
                mainThread.post { finishCheck(started, checked) }
            }

            // Keeping every message, on the first run, is slow, so later loads do not wait for it.
            if (stored != null && context.config.appRunCount == 1 && !messagesSaved.getAndSet(true)) {
                context.saveMessages(stored)
            }
        }
    }

    // Returns the conversations read from the message store.
    private fun checkStore(): List<Conversation> {
        val conversations = try {
            context.conversationsDB.getNonArchived()
        } catch (_: Exception) {
            listOf()
        }

        val archived = try {
            context.conversationsDB.getAllArchived()
        } catch (_: Exception) {
            listOf()
        }

        conversations.forEach {
            context.clearExpiredScheduledMessages(it.threadId)
        }

        val stored = readStore()
        context.updateSavedConversations(stored, ArrayList(conversations + archived))

        val read = reads.incrementAndGet()
        val allConversations = context.withoutSpamOnly(context.conversationsDB.getNonArchived())
        mainThread.post { deliver(allConversations, cached = false, read) }
        return stored
    }

    private fun deliver(conversations: ArrayList<Conversation>, cached: Boolean, read: Long) {
        if (read < lastRead) {
            return
        }
        shownOnce = true
        lastRead = read
        lastList = conversations
        lastCached = cached
        show(conversations.filterNotTo(ArrayList()) { it.threadId in RemovedConversations }, cached)
    }

    // A check that started after a change has read it, so what that change removed can show again if it is still
    // there. A failed check read nothing new, so it keeps everything removed.
    private fun finishCheck(started: Long, checked: Boolean) {
        checking = false
        if (checked) {
            checkedOnce = true
            // a quick read started before this check may have shown the list as the saved copy on start
            lastCached = false
            RemovedConversations.forgetBefore(started)
            showWithoutRemoved()
        }
        if (checkPending) {
            checkPending = false
            startCheck()
        }
    }

    private companion object {
        const val TAG = "InboxLoader"
    }
}
