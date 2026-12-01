package org.fossify.messages.helpers

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import org.fossify.messages.models.FilterFolder
import org.fossify.messages.models.FilterRule
import org.fossify.messages.models.FilteredMessage
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

// Made-up senders only.
@RunWith(RobolectricTestRunner::class)
class FolderChipsTest {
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

    @Test
    fun foldersFollowTheirRulesAndShowWhichHoldUnreadMessages() = background {
        val payments = context.filterRulesDB.insertFolder(FilterFolder(name = "Payments"))
        val deliveries = context.filterRulesDB.insertFolder(FilterFolder(name = "Deliveries"))
        // the Deliveries rule runs first, so its folder comes first
        val deliveryRule = FilterRule(position = 0, folderId = deliveries, sender = "", keywords = "parcel")
        context.filterRulesDB.insertRule(deliveryRule)
        context.filterRulesDB.insertRule(FilterRule(position = 1, folderId = payments, sender = "BANK", keywords = ""))
        assertEquals(listOf(deliveries, payments), context.getFoldersInRuleOrder().map { it.id })

        val unread = store.addSms(1, "COURIER", "Your parcel is on its way", 1_000_000)
        val read = store.addSms(2, "BANK", "Payment received", 1_000_000)
        store.db.execSQL("UPDATE sms SET read = 1 WHERE _id = $read")
        context.filteredDB.insert(FilteredMessage(unread, false, 1, 1_000, folderId = deliveries))
        context.filteredDB.insert(FilteredMessage(read, false, 2, 1_000, folderId = payments))
        assertEquals(setOf(deliveries), context.getFoldersWithUnread())

        // an entry made for an older message whose id is now another unread message's
        val reused = store.addSms(3, "SHOP", "A newer message", 2_000_000)
        context.filteredDB.insert(FilteredMessage(reused, false, 3, 500, folderId = payments))
        assertEquals(setOf(deliveries), context.getFoldersWithUnread())
    }
}
