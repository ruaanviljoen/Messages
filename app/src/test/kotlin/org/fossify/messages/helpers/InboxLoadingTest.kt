package org.fossify.messages.helpers

import android.app.Application
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import org.fossify.messages.extensions.conversationsDB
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
 * A load that started before a conversation was deleted or archived must not bring it back when it finishes late.
 * The message store is replaced by lists, so the test decides what each load reads from it and when.
 */
@RunWith(RobolectricTestRunner::class)
class InboxLoadingTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()

    // every list the inbox was given, as thread ids
    private val shown = Collections.synchronizedList(mutableListOf<List<Long>>())

    @Before
    fun setUp() {
        FakeTelephonyProvider.install()
    }

    @After
    fun tearDown() {
        resetDatabases()
    }

    @Test
    fun aDeletedConversationStaysGoneWhenAnOlderLoadFinishesLast() {
        background {
            context.cacheConversation(KEPT)
            context.cacheConversation(CHANGED, read = false)
        }
        // the older load read the store before the delete, when the conversation had just been read
        val loader = loaderReading(
            before = listOf(conversation(KEPT), conversation(CHANGED, read = true)),
            after = listOf(conversation(KEPT)),
        )

        startOlderLoad(loader)
        background { context.conversationsDB.deleteThreadId(CHANGED) }
        finishLoads(loader)

        assertNeverShownAfterTheChange(CHANGED)
        background { assertEquals(null, context.conversationsDB.getConversationWithThreadId(CHANGED)) }
    }

    @Test
    fun anArchivedConversationStaysArchivedWhenAnOlderLoadFinishesLast() {
        background {
            context.cacheConversation(KEPT)
            context.cacheConversation(CHANGED, read = false)
        }
        val loader = loaderReading(
            before = listOf(conversation(KEPT), conversation(CHANGED, read = true)),
            after = listOf(conversation(KEPT), conversation(CHANGED, read = true, archived = true)),
        )

        startOlderLoad(loader)
        background { context.conversationsDB.moveToArchive(CHANGED) }
        finishLoads(loader)

        assertNeverShownAfterTheChange(CHANGED)
        background { assertTrue(context.conversationsDB.getConversationWithThreadId(CHANGED)!!.isArchived) }
    }

    @Test
    fun aRemovedConversationLeavesAtOnceAndStaysOffUntilALaterLoadFinishes() {
        background {
            context.cacheConversation(KEPT)
            context.cacheConversation(CHANGED)
        }
        // the store and the saved copy still hold the conversation, as the older load read them
        val both = listOf(conversation(KEPT), conversation(CHANGED))
        val loader = loaderReading(before = both, after = both)

        startOlderLoad(loader)
        loader.hide(listOf(CHANGED))
        assertEquals(listOf(KEPT), shown.last())

        // the older load finishing does not bring it back
        releaseOlderLoad.countDown()
        waitFor { shown.size >= shownBeforeTheChange + 2 }
        assertNeverShownAfterTheChange(CHANGED)

        // a load asked for after the change has read it, so what it finds is shown
        loader.load()
        waitFor { shown.lastOrNull()?.toSet() == setOf(KEPT, CHANGED) }
    }

    @Test
    fun aFailedLoadKeepsRemovedConversationsOff() {
        background {
            context.cacheConversation(KEPT)
            context.cacheConversation(CHANGED)
        }
        val both = listOf(conversation(KEPT), conversation(CHANGED))
        val loader = loaderReading(before = both, after = both, failFirst = true)

        startOlderLoad(loader)
        loader.hide(listOf(CHANGED))
        releaseOlderLoad.countDown()
        repeat(SETTLE_ROUNDS) { waitFor { true } }
        // once when hidden, and once more when the failed load ends, which also ends the loading bar
        assertEquals(listOf(listOf(KEPT), listOf(KEPT)), shown.drop(shownBeforeTheChange))

        // the next load works and is asked for after the change
        loader.load()
        waitFor { shown.lastOrNull()?.toSet() == setOf(KEPT, CHANGED) }
    }

    @Test
    fun loadsAskedForDuringALoadRunOnceAfterItNeverAtTheSameTime() {
        background { context.cacheConversation(KEPT) }
        val loader = loaderReading(before = listOf(conversation(KEPT)), after = listOf(conversation(KEPT)))

        startOlderLoad(loader)
        repeat(3) { loader.load() }
        releaseOlderLoad.countDown()
        waitFor { synchronized(this) { reads } >= 2 }
        repeat(SETTLE_ROUNDS) { waitFor { true } }

        assertEquals(2, synchronized(this) { reads })
        assertEquals(1, synchronized(this) { mostReadingAtOnce })
        // only the first load shows the saved copy, so every list after it comes from a finished load
        assertEquals(1 + 2, shown.size)
    }

    private val olderLoadReading = CountDownLatch(1)
    private val releaseOlderLoad = CountDownLatch(1)
    private var shownBeforeTheChange = 0
    private var reads = 0
    private var readingNow = 0
    private var mostReadingAtOnce = 0

    // The first read of the store waits until the test releases it and returns what the store held before the
    // change. Every later read returns what it holds after.
    private fun loaderReading(
        before: List<Conversation>,
        after: List<Conversation>,
        failFirst: Boolean = false,
    ): InboxLoader {
        return InboxLoader(context, show = { list, _ -> shown += list.map { it.threadId } }) {
            val read = synchronized(this) {
                readingNow++
                mostReadingAtOnce = maxOf(mostReadingAtOnce, readingNow)
                reads++
            }
            if (read == 0) {
                olderLoadReading.countDown()
                assertTrue(releaseOlderLoad.await(TIMEOUT_SECONDS, TimeUnit.SECONDS))
                synchronized(this) { readingNow-- }
                check(!failFirst) { "the message store could not be read" }
                return@InboxLoader before
            }
            synchronized(this) { readingNow-- }
            after
        }
    }

    private fun startOlderLoad(loader: InboxLoader) {
        loader.load()
        waitFor { olderLoadReading.count == 0L }
        // the saved copy, if shown, was sent before the store was read
        shadowOf(Looper.getMainLooper()).idle()
        shownBeforeTheChange = shown.size
    }

    // A newer load is asked for after the change and given time to finish before the older one does, if the loader
    // lets it run at the same time. The fixed loader runs it later, so this waits the full time.
    private fun finishLoads(loader: InboxLoader) {
        loader.load()
        waitFor(failOnTimeout = false) { shown.size >= shownBeforeTheChange + 2 }
        releaseOlderLoad.countDown()
        waitFor { synchronized(this) { reads } >= 2 }
        // whatever is still on its way
        repeat(SETTLE_ROUNDS) { waitFor { true } }
    }

    private fun assertNeverShownAfterTheChange(threadId: Long) {
        val after = shown.drop(shownBeforeTheChange)
        assertFalse("shown again: $after", after.any { threadId in it })
        assertTrue(after.isNotEmpty())
    }

    private fun waitFor(failOnTimeout: Boolean = true, condition: () -> Boolean) {
        val seconds = if (failOnTimeout) TIMEOUT_SECONDS else NEWER_LOAD_SECONDS
        val end = System.currentTimeMillis() + TimeUnit.SECONDS.toMillis(seconds)
        do {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(POLL_MILLIS)
            if (System.currentTimeMillis() >= end) {
                check(!failOnTimeout) { "timed out; shown: $shown" }
                return
            }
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
        const val NEWER_LOAD_SECONDS = 1L
        const val POLL_MILLIS = 20L
        const val SETTLE_ROUNDS = 10
    }
}
