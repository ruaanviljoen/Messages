package org.fossify.messages.helpers

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import org.fossify.messages.extensions.config
import org.fossify.messages.models.FilterFolder
import org.fossify.messages.models.FilterRule
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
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
        rules.map {
            listOf(
                it.isSpam, folders[it.folderId], it.sender, it.keywords, it.exemptSenders,
                it.applyToContacts, it.notify, it.deleteAfterDays, it.action
            )
        }
    }

    private fun addRule(folder: String, rule: FilterRule) {
        val folderId = context.filterRulesDB.getFolders().firstOrNull { it.name == folder }?.id
            ?: context.filterRulesDB.insertFolder(FilterFolder(name = folder))
        context.filterRulesDB.insertRule(rule.copy(folderId = folderId))
    }

    // A reinstalled app: no rules but a fresh Spam rule, and default settings.
    private fun reinstall() {
        resetDatabases()
        context.deleteDatabase("spam.db")
        context.config.blockedKeywords = emptySet()
        context.config.filterSavedContacts = true
        context.getSpamRule()
    }

    @Test
    fun exportedRulesImportBackUnchanged() = background {
        context.filterRulesDB.insertRule(
            context.getSpamRule().copy(exemptSenders = "0820000001", action = SPAM_ACTION_ARCHIVE)
        )
        addRule(
            "Bank",
            FilterRule(position = 0, folderId = 0, sender = "BANK", keywords = "payment", deleteAfterDays = 7)
        )
        addRule(
            "Parcels",
            FilterRule(position = 1, folderId = 0, sender = "", keywords = "parcel\ncourier", notify = true)
        )
        val before = snapshot()
        val file = context.exportFilterSetup()

        reinstall()
        assertEquals("the reinstalled app starts without the rules", 1, context.filterRulesDB.getRules().size)
        context.importFilterSetup(parseFilterSetup(file).getOrThrow())
        assertEquals(before, snapshot())
    }

    @Test
    fun aHandWrittenFileReplacesTheRulesAndReusesFolders() = background {
        addRule("Bank", FilterRule(position = 0, folderId = 0, sender = "OLD", keywords = ""))
        val file = "\uFEFF" + """
            {"rules": [
                {"spam": true, "keywords": ["opt out"], "neverApplyTo": ["0820000002"]},
                {"folder": "bank", "keywords": ["purchase"], "deleteAfterDays": 3},
                {"folder": "Ignore", "sender": "0820000003"}
            ]}
        """.trimIndent()

        context.importFilterSetup(parseFilterSetup(file).getOrThrow())
        val rules = context.filterRulesDB.getRules()
        assertEquals(listOf("opt out", "purchase", ""), rules.map { it.keywords })
        assertEquals("0820000002", rules.first().exemptSenders)
        assertEquals("an unsupported Delete after is never", 0, rules[1].deleteAfterDays)
        val folders = context.filterRulesDB.getFolders().map { it.name }
        assertEquals("the existing folder is reused", listOf("Bank", "Ignore"), folders)
    }

    @Test
    fun filesTheAppCannotUseAreRefused() {
        assertTrue(parseFilterSetup("not json").isFailure)
        val misspelt = """{"rules": [{"folder": "Bank", "keyword": ["x"]}]}"""
        assertTrue("a misspelt key", parseFilterSetup(misspelt).isFailure)
        assertTrue("a rule that matches nothing", parseFilterSetup("""{"rules": [{"folder": "Bank"}]}""").isFailure)
        assertTrue("two Spam rules", parseFilterSetup("""{"rules": [{"spam": true}, {"spam": true}]}""").isFailure)
    }
}
