package org.fossify.messages.helpers

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import org.fossify.messages.extensions.config
import org.fossify.messages.models.FilterFolder
import org.fossify.messages.models.FilterRule
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

// Made-up senders and numbers only.
@RunWith(RobolectricTestRunner::class)
class FilterSetupTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()

    @Before
    fun setUp() {
        FakeTelephonyProvider.install()
        context.config.blockedKeywords = setOf("opt out")
    }

    @After
    fun tearDown() {
        resetDatabases()
    }

    // The rules as plain values, without ids, which differ after an import.
    private fun snapshot() = context.filterRulesDB.getRules().let { rules ->
        val folders = context.getFolderNames()
        rules.map { listOf(it.isSpam, folders[it.folderId], it.sender, it.keywords, it.exemptSenders,
            it.applyToContacts, it.notify, it.deleteAfterDays, it.action) }
    }

    @Test
    fun exportedRulesImportBackUnchanged() = background {
        context.filterRulesDB.insertRule(context.getSpamRule().copy(exemptSenders = "0820000001"))
        val bank = context.filterRulesDB.insertFolder(FilterFolder(name = "Bank"))
        val parcels = context.filterRulesDB.insertFolder(FilterFolder(name = "Parcels"))
        context.filterRulesDB.insertRule(
            FilterRule(position = 0, folderId = bank, sender = "BANK", keywords = "payment", deleteAfterDays = 7)
        )
        context.filterRulesDB.insertRule(
            FilterRule(position = 1, folderId = parcels, sender = "", keywords = "parcel\ncourier", notify = true)
        )
        val before = snapshot()
        val file = context.exportFilterSetup()

        // a fresh install: only the Spam rule, made from the old settings
        resetDatabases()
        context.deleteDatabase("spam.db")
        context.getSpamRule()
        assertEquals("the reinstalled app starts without the rules", 1, context.filterRulesDB.getRules().size)

        context.importFilterSetup(parseFilterSetup(file)!!)
        assertEquals(before, snapshot())
    }

    @Test
    fun otherFilesAreRefused() {
        assertNull(parseFilterSetup("not json"))
        assertNull(parseFilterSetup("""{"rules": [{"folder": ""}]}"""))
    }
}
