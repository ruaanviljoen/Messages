package org.fossify.messages.helpers

import android.app.Application
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import org.fossify.messages.extensions.conversationsDB
import org.fossify.messages.extensions.deleteConversation
import org.fossify.messages.extensions.updateConversationArchivedStatus
import org.fossify.messages.models.Conversation
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * A deleted or archived conversation leaves the inbox at once, without waiting for the slow check of the message store,
 * and a check that read the store before the change does not bring it back. The message store is replaced by lists,
 * so the test decides what each check reads and when.
 */
@RunWith(RobolectricTestRunner::class)
class InboxLoadingTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()

    // every list the inbox was given, as thread ids
    private val shown = Collections.synchronizedList(mutableListOf<List<Long>>())

    private val firstCheckReading = CountDownLatch(1)
    private val releaseFirstCheck = CountDownLatch(1)
    private val lock = Any()
    private var reads = 0
    private var readingNow = 0
    private var mostReadingAtOnce = 0
    private var shownBeforeTheChange = 0

    @Before
    fun setUp() {
        FakeTelephonyProvider.install()
        background {
            context.cacheConversation(KEPT)
            context.cacheConversation(CHANGED, read = false)
        }
    }

    @After
    fun tearDown() {
        // no check may still be running when the databases close
        releaseFirstCheck.countDown()
        settle()
        RemovedConversations.forgetBefore(RemovedConversations.now())
        resetDatabases()
    }

    @Test
    fun aDeletedConversationLeavesAtOnceAndDoesNotComeBack() {
        // the first check read the store before the delete, when the conversation had just been read
        val loader = loaderReading(
            before = listOf(conversation(KEPT), conversation(CHANGED, read = true)),
            after = listOf(conversation(KEPT)),
        )
        startFirstCheck(loader)

        background { context.deleteConversation(CHANGED) }
        assertRemovedAtOnce(loader)
        finishChecks()

        assertNeverShownAfterTheChange(CHANGED)
        background { assertEquals(null, context.conversationsDB.getConversationWithThreadId(CHANGED)) }
    }

    @Test
    fun anArchivedConversationLeavesAtOnceAndStaysArchived() {
        val loader = loaderReading(
            before = listOf(conversation(KEPT), conversation(CHANGED, read = true)),
            after = listOf(conversation(KEPT), conversation(CHANGED, read = true, archived = true)),
        )
        startFirstCheck(loader)

        background { context.updateConversationArchivedStatus(CHANGED, true) }
        assertRemovedAtOnce(loader)
        finishChecks()

        assertNeverShownAfterTheChange(CHANGED)
        background { assertTrue(context.conversationsDB.getConversationWithThreadId(CHANGED)!!.isArchived) }
    }

    @Test
    fun anUnarchivedConversationComesBackAtOnce() {
        val both = listOf(conversation(KEPT), conversation(CHANGED))
        val loader = loaderReading(before = both, after = both)
        startFirstCheck(loader)

        background { context.updateConversationArchivedStatus(CHANGED, true) }
        loader.showWithoutRemoved()
        assertEquals(listOf(KEPT), shown.last())

        background { context.updateConversationArchivedStatus(CHANGED, false) }
        loader.load()
        // while the first check is still reading the store
        waitFor { shown.size > shownBeforeTheChange && shown.last().toSet() == setOf(KEPT, CHANGED) }
        assertEquals(1, synchronized(lock) { reads })
        finishChecks()
    }

    @Test
    fun checksAskedForDuringACheckRunOnceAfterItNeverAtTheSameTime() {
        val both = listOf(conversation(KEPT), conversation(CHANGED))
        val loader = loaderReading(before = both, after = both)
        startFirstCheck(loader)

        repeat(3) { loader.load() }
        finishChecks()

        assertEquals(2, synchronized(lock) { reads })
        assertEquals(1, synchronized(lock) { mostReadingAtOnce })
    }

    @Test
    fun aFailedCheckKeepsRemovedConversationsOffUntilALaterCheckWorks() {
        val both = listOf(conversation(KEPT), conversation(CHANGED))
        val loader = loaderReading(before = both, after = both, failFirst = true)
        startFirstCheck(loader)

        // removed while the check runs, though the saved copy and the store still have it
        RemovedConversations.mark(CHANGED)
        loader.showWithoutRemoved()
        releaseFirstCheck.countDown()
        settle()
        assertNeverShownAfterTheChange(CHANGED)

        // a check that starts after the change and works shows what it finds
        loader.load()
        waitFor { synchronized(lock) { reads } >= 2 }
        waitFor { shown.last().toSet() == setOf(KEPT, CHANGED) }
    }

    // The first read of the store waits until the test releases it and returns what the store held before the
    // change, or fails. Every later read returns what it holds after.
    private fun loaderReading(
        before: List<Conversation>,
        after: List<Conversation>,
        failFirst: Boolean = false,
    ) = InboxLoader(context, show = { list, _ -> shown += list.map { it.threadId } }) {
        val read = synchronized(lock) {
            readingNow++
            mostReadingAtOnce = maxOf(mostReadingAtOnce, readingNow)
            reads++
        }
        try {
            if (read == 0) {
                firstCheckReading.countDown()
                assertTrue(releaseFirstCheck.await(TIMEOUT_SECONDS, TimeUnit.SECONDS))
                check(!failFirst) { "the message store could not be read" }
                before
            } else {
                after
            }
        } finally {
            synchronized(lock) { readingNow-- }
        }
    }

    private fun startFirstCheck(loader: InboxLoader) {
        loader.load()
        waitFor { firstCheckReading.count == 0L && shown.isNotEmpty() }
        shownBeforeTheChange = shown.size
    }

    // Both when the inbox is shown again and on the next load, before the first check has finished.
    private fun assertRemovedAtOnce(loader: InboxLoader) {
        loader.showWithoutRemoved()
        assertEquals(listOf(KEPT), shown.last())
        loader.load()
        waitFor { shown.size >= shownBeforeTheChange + 2 }
        assertEquals(listOf(KEPT), shown.last())
        assertEquals(1, synchronized(lock) { reads })
    }

    private fun finishChecks() {
        releaseFirstCheck.countDown()
        waitFor { synchronized(lock) { reads } >= 2 }
        settle()
    }

    private fun assertNeverShownAfterTheChange(threadId: Long) {
        val after = shown.drop(shownBeforeTheChange)
        assertFalse("shown again: $after", after.any { threadId in it })
        assertTrue(after.isNotEmpty())
    }

    // lets whatever is still on its way arrive
    private fun settle() = repeat(SETTLE_ROUNDS) { waitFor { true } }

    private fun waitFor(condition: () -> Boolean) {
        val end = System.currentTimeMillis() + TimeUnit.SECONDS.toMillis(TIMEOUT_SECONDS)
        do {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(POLL_MILLIS)
            check(System.currentTimeMillis() < end) { "timed out; shown: $shown" }
        } while (!condition())
    }

    private fun conversation(threadId: Long, read: Boolean = true, archived: Boolean = false) = Conversation(
        threadId = threadId, snippet = "", date = 1_000, read = read, title = "", photoUri = "",
        isGroupConversation = false, phoneNumber = "08200000$threadId", isArchived = archived
    )

    private companion object {
        const val KEPT = 1L
        const val CHANGED = 2L
        const val TIMEOUT_SECONDS = 10L
        const val POLL_MILLIS = 20L
        const val SETTLE_ROUNDS = 10
    }
}
