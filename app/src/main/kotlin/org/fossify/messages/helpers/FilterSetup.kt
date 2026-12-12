package org.fossify.messages.helpers

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.fossify.messages.databases.FilterDatabase
import org.fossify.messages.models.FilterFolder
import org.fossify.messages.models.FilterRule

// The filter rules saved to a file and read back, so that a reinstall or a new phone keeps them. Folders are saved by
// name; the messages in them are not, since message ids differ between phones. Running the filters files them again.

private const val FORMAT_VERSION = 1

/** A file of filter rules: the Spam rule and the user's rules, in the order they run. */
@Serializable
data class FilterSetup(val version: Int = FORMAT_VERSION, val rules: List<RuleSetup>)

/** One rule as it is saved. [folder] is the folder's name; the Spam rule's folder is always Spam. */
@Serializable
data class RuleSetup(
    val spam: Boolean = false,
    val folder: String = "",
    val sender: String = "",
    val keywords: List<String> = emptyList(),
    val neverApplyTo: List<String> = emptyList(),
    val ignoreSavedContacts: Boolean = true,
    val notify: Boolean = false,
    val deleteAfterDays: Int = 0,
    val archive: Boolean = false
)

private val json = Json {
    prettyPrint = true
    ignoreUnknownKeys = true
    encodeDefaults = true
}

/** The rules as a file's text. Run it off the main thread. */
fun Context.exportFilterSetup(): String {
    getSpamRule()
    val folders = getFolderNames()
    val rules = filterRulesDB.getRules().map { rule ->
        RuleSetup(
            spam = rule.isSpam,
            folder = if (rule.isSpam) "" else folders[rule.folderId].orEmpty(),
            sender = rule.sender,
            keywords = rule.keywordList(),
            neverApplyTo = rule.exemptList(),
            ignoreSavedContacts = !rule.applyToContacts,
            notify = rule.notify,
            deleteAfterDays = rule.deleteAfterDays,
            archive = rule.archives()
        )
    }
    return json.encodeToString(FilterSetup.serializer(), FilterSetup(rules = rules))
}

/** Reads a file's text, or returns null if it is not a filter rules file. */
fun parseFilterSetup(text: String): FilterSetup? =
    runCatching { json.decodeFromString(FilterSetup.serializer(), text) }.getOrNull()?.takeIf { setup ->
        setup.version <= FORMAT_VERSION && setup.rules.all { it.spam || it.folder.isNotBlank() }
    }

/**
 * Replaces the filter rules with [setup]'s: the Spam rule takes the file's Spam settings, and the user's rules are
 * replaced by the file's, in its order, each in the folder of its name, made if it is missing. Run it off the main
 * thread.
 */
fun Context.importFilterSetup(setup: FilterSetup) {
    // all or nothing: a failure part way must not leave half of the rules replaced
    val spam = getSpamRule()
    FilterDatabase.getInstance(this).runInTransaction { replaceRules(setup, spam) }
    filterRulesDB.deleteUnusedFolders()
    markFiltersChanged()
}

private fun Context.replaceRules(setup: FilterSetup, spam: FilterRule) {
    setup.rules.firstOrNull { it.spam }?.let { saved ->
        filterRulesDB.insertRule(saved.applyTo(spam))
    }

    filterRulesDB.getRules().filterNot { it.isSpam }.forEach { filterRulesDB.deleteRule(it) }
    val folders = filterRulesDB.getFolders().associateByTo(HashMap()) { it.name.lowercase() }
    setup.rules.filterNot { it.spam }.forEachIndexed { index, saved ->
        val name = saved.folder.trim()
        val folder = folders.getOrPut(name.lowercase()) {
            FilterFolder(name = name).let { it.copy(id = filterRulesDB.insertFolder(it)) }
        }
        val rule = FilterRule(position = index, folderId = folder.id, sender = "", keywords = "")
        filterRulesDB.insertRule(saved.applyTo(rule))
    }
}

// [rule] with this saved rule's settings; a "Delete after" that the app does not offer is read as never.
private fun RuleSetup.applyTo(rule: FilterRule) = rule.copy(
    sender = sender.trim(),
    keywords = keywords.map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n"),
    exemptSenders = neverApplyTo.map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n"),
    applyToContacts = !ignoreSavedContacts,
    notify = notify && !rule.isSpam,
    deleteAfterDays = deleteAfterDays.takeIf { days -> DELETE_AFTER_CHOICES.any { it.first == days } } ?: 0,
    action = if (rule.isSpam && archive) SPAM_ACTION_ARCHIVE else SPAM_ACTION_MOVE
)
