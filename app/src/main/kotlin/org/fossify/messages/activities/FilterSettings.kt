package org.fossify.messages.activities

import android.content.Intent
import android.net.Uri
import org.fossify.commons.dialogs.ConfirmationDialog
import org.fossify.commons.extensions.beGone
import org.fossify.commons.extensions.toast
import org.fossify.commons.helpers.ensureBackgroundThread
import org.fossify.messages.R
import org.fossify.messages.databinding.ActivitySettingsBinding
import org.fossify.messages.dialogs.FilterRunDialog
import org.fossify.messages.helpers.DELETE_AFTER_CHOICES
import org.fossify.messages.helpers.FilterSetup
import org.fossify.messages.helpers.exportFilterSetup
import org.fossify.messages.helpers.importFilterSetup
import org.fossify.messages.helpers.parseFilterSetup

// The "Filters" section of the settings: the rules, Spam among them, and running the filters.

// Only the latest run of the filters is offered; older ones were worked out with outdated settings.
private var latestFilterRun = 0

private fun SimpleActivity.offerFilterRun(showIfNoChanges: Boolean = false) {
    val runNumber = ++latestFilterRun
    FilterRunDialog(this, showIfNoChanges) { runNumber == latestFilterRun }
}

/** Sets up the rows. Saving and reading the rules file go through the screen's own file pickers. */
fun SimpleActivity.setupFilterSettings(
    binding: ActivitySettingsBinding,
    exportRules: () -> Unit,
    importRules: () -> Unit
) = binding.apply {
    settingsFilterRulesHolder.setOnClickListener {
        startActivity(Intent(this@setupFilterSettings, FilterRulesActivity::class.java))
    }

    settingsRunFiltersHolder.setOnClickListener { offerFilterRun(showIfNoChanges = true) }
    settingsExportRulesHolder.setOnClickListener { exportRules() }
    settingsImportRulesHolder.setOnClickListener { importRules() }

    // this fork has no recycle bin, see Config.useRecycleBin
    settingsRecycleBinLabel.beGone()
    settingsUseRecycleBinHolder.beGone()
    settingsEmptyRecycleBinHolder.beGone()
    settingsRecycleBinDivider.beGone()
}

/** Saves the rules to [uri], a file the user chose. */
fun SimpleActivity.saveFilterRules(uri: Uri) {
    ensureBackgroundThread {
        val written = runCatching {
            val stream = contentResolver.openOutputStream(uri, "wt") ?: error("no file to write to")
            stream.use { it.write(exportFilterSetup().toByteArray()) }
        }.isSuccess
        toast(if (written) R.string.filter_rules_exported else R.string.filter_rules_not_saved)
    }
}

/** Reads rules from [uri], a file the user chose, and once confirmed replaces the current rules with them. */
fun SimpleActivity.loadFilterRules(uri: Uri) {
    ensureBackgroundThread {
        val setup = runCatching {
            val stream = contentResolver.openInputStream(uri) ?: error("the file could not be opened")
            stream.use { it.reader().readText() }
        }.mapCatching { parseFilterSetup(it).getOrThrow() }
        runOnUiThread {
            setup.onSuccess { confirmImport(it) }.onFailure {
                // the parser's message can run over several lines; its first says what is wrong
                toast(getString(R.string.filter_rules_not_a_file, it.message?.lineSequence()?.first().orEmpty()))
            }
        }
    }
}

private fun SimpleActivity.confirmImport(setup: FilterSetup) {
    val count = setup.rules.count { !it.spam }
    val questionId = if (setup.rules.any { it.spam }) {
        R.plurals.filter_rules_import_question
    } else {
        R.plurals.filter_rules_import_question_no_spam
    }
    var question = resources.getQuantityString(questionId, count, count)
    val deletes = setup.rules.any { rule ->
        !(rule.spam && rule.archive) && DELETE_AFTER_CHOICES.any { it.first == rule.deleteAfterDays && it.first > 0 }
    }
    if (deletes) {
        question += " " + getString(R.string.filter_rules_import_deletes)
    }
    ConfirmationDialog(this, question) {
        ensureBackgroundThread {
            val imported = runCatching { importFilterSetup(setup) }.isSuccess
            runOnUiThread {
                toast(if (imported) R.string.filter_rules_imported else R.string.filter_rules_not_imported)
                if (imported) offerFilterRun()
            }
        }
    }
}

const val FILTER_RULES_MIME_TYPE = "application/json"
const val FILTER_RULES_FILE_NAME = "mzansi-messages-filter-rules.json"
