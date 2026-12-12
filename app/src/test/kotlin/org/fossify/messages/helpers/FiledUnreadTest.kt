package org.fossify.messages.helpers

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import org.fossify.messages.models.Conversation
import org.fossify.messages.models.FilteredMessage
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

// Made-up senders only.
@RunWith(RobolectricTestRunner::class)
class FiledUnreadTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private lateinit var store: FakeTelephonyProvider

    @Before
    fun setUp() {
        store = FakeTelephonyProvider.install()
    }

    @After
    fun tearDown() {
        resetDatabases()
    }

    private fun conversation(threadId: Long, unread: Int) = Conversation(
        threadId = threadId, snippet = "", date = 1_000, read = unread == 0, title = "", photoUri = "",
        isGroupConversation = false, phoneNumber = "", unreadCount = unread
    )

    @Test
    fun unreadMessagesInFoldersDoNotCountInTheInbox() = background {
        // thread 1: one unread message in a folder and one in the inbox; thread 2: only an unread filed message;
        // thread 3: unread, with nothing filed
        val filedInMixed = store.addSms(1, "BANK", "Payment received", 1_000_000)
        store.addSms(1, "BANK", "Call us back", 1_000_000)
        val filedOnly = store.addSms(2, "COURIER", "Your parcel is on its way", 1_000_000)
        store.addSms(3, "0820000001", "Hello", 1_000_000)
        context.filteredDB.insert(FilteredMessage(filedInMixed, false, 1, 1_000, folderId = 5))
        context.filteredDB.insert(FilteredMessage(filedOnly, false, 2, 1_000, folderId = 6))

        val counts = context.getUnreadCounts()
        assertEquals(mapOf(1L to 2, 2L to 1, 3L to 1), counts.all)
        assertEquals(mapOf(1L to 1, 3L to 1), counts.outsideFolders)
        assertEquals(setOf(5L, 6L), context.getFoldersWithUnread())

        // the stored counts are stale on purpose: the fresh counts decide
        val (mixed, onlyFiled, untouched) = listOf(conversation(1, 0), conversation(2, 3), conversation(3, 0))
            .map { it.copy(read = false) }
            .withoutFiledUnread(counts)
        assertFalse("an unread inbox message keeps it unread", mixed.read)
        assertEquals(1, mixed.unreadCount)
        assertTrue("only filed messages were unread", onlyFiled.read)
        assertEquals(0, onlyFiled.unreadCount)
        assertFalse("nothing filed leaves it as it was", untouched.read)
    }

    @Test
    fun aFolderShowsItsConversationsUnreadOnlyForItsOwnMessages() = background {
        // thread 1: an unread inbox message, and a folder message already read
        val filed = store.addSms(1, "BANK", "Payment received", 1_000_000)
        store.addSms(1, "BANK", "Call us back", 2_000_000)
        store.db.execSQL("UPDATE sms SET read = 1 WHERE _id = $filed")
        context.filteredDB.insert(FilteredMessage(filed, false, 1, 1_000, folderId = 5))
        context.cacheConversation(1)

        val shown = context.getFolderConversations(5).single()
        assertTrue("the folder's message is read", shown.read)
        assertEquals(emptyMap<Long, Int>(), context.getUnreadInFolder(5))

        store.db.execSQL("UPDATE sms SET read = 0 WHERE _id = $filed")
        assertFalse(context.getFolderConversations(5).single().read)
    }
}
