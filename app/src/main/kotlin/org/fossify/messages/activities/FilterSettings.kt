package org.fossify.messages.activities

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import org.fossify.commons.dialogs.ConfirmationDialog
import org.fossify.commons.extensions.beGone
import org.fossify.commons.extensions.toast
import org.fossify.commons.helpers.ensureBackgroundThread
import org.fossify.messages.R
import org.fossify.messages.databinding.ActivitySettingsBinding
import org.fossify.messages.dialogs.FilterRunDialog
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

fun SimpleActivity.setupFilterSettings(binding: ActivitySettingsBinding) = binding.apply {
    settingsFilterRulesHolder.setOnClickListener {
        startActivity(Intent(this@setupFilterSettings, FilterRulesActivity::class.java))
    }

    settingsRunFiltersHolder.setOnClickListener { offerFilterRun(showIfNoChanges = true) }
    settingsExportRulesHolder.setOnClickListener { exportFilterRules() }
    settingsImportRulesHolder.setOnClickListener { importFilterRules() }

    // this fork has no recycle bin, see Config.useRecycleBin
    settingsRecycleBinLabel.beGone()
    settingsUseRecycleBinHolder.beGone()
    settingsEmptyRecycleBinHolder.beGone()
    settingsRecycleBinDivider.beGone()
}

// Saves the rules to a file the user chooses.
private fun SimpleActivity.exportFilterRules() {
    pickDocument(ActivityResultContracts.CreateDocument(FILTER_RULES_MIME_TYPE), FILTER_RULES_FILE_NAME) { uri ->
        ensureBackgroundThread {
            val written = runCatching {
                contentResolver.openOutputStream(uri, "wt")!!.use { it.write(exportFilterSetup().toByteArray()) }
            }.isSuccess
            toast(if (written) R.string.filter_rules_exported else R.string.filter_rules_not_saved)
        }
    }
}

// Reads rules from a file the user chooses and, once confirmed, replaces the current rules with them.
private fun SimpleActivity.importFilterRules() {
    pickDocument(ActivityResultContracts.OpenDocument(), arrayOf(FILTER_RULES_MIME_TYPE, "*/*")) { uri ->
        ensureBackgroundThread {
            val text = runCatching { contentResolver.openInputStream(uri)!!.use { it.reader().readText() } }.getOrNull()
            val setup = text?.let { parseFilterSetup(it) }
            runOnUiThread {
                if (setup == null) {
                    toast(R.string.filter_rules_not_a_file)
                } else {
                    confirmImport(setup)
                }
            }
        }
    }
}

private fun SimpleActivity.confirmImport(setup: FilterSetup) {
    val count = setup.rules.count { !it.spam }
    val question = resources.getQuantityString(R.plurals.filter_rules_import_question, count, count)
    ConfirmationDialog(this, question) {
        ensureBackgroundThread {
            importFilterSetup(setup)
            runOnUiThread {
                toast(R.string.filter_rules_imported)
                offerFilterRun()
            }
        }
    }
}

// Opens the system's file picker once and hands the chosen file to [onPicked].
private fun <I> SimpleActivity.pickDocument(
    contract: ActivityResultContract<I, Uri?>,
    input: I,
    onPicked: (Uri) -> Unit
) {
    var launcher: ActivityResultLauncher<I>? = null
    launcher = activityResultRegistry.register("filter_rules_file", contract) { uri ->
        launcher?.unregister()
        uri?.let(onPicked)
    }
    try {
        launcher.launch(input)
    } catch (_: ActivityNotFoundException) {
        launcher.unregister()
        toast(org.fossify.commons.R.string.no_app_found)
    }
}

private const val FILTER_RULES_MIME_TYPE = "application/json"
private const val FILTER_RULES_FILE_NAME = "mzansi-messages-filter-rules.json"

