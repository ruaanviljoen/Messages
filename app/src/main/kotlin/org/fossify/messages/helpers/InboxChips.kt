package org.fossify.messages.helpers

import android.app.Activity
import android.content.res.ColorStateList
import android.view.LayoutInflater
import android.view.View
import androidx.core.content.ContextCompat
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import org.fossify.commons.extensions.adjustAlpha
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.getProperTextColor
import org.fossify.commons.helpers.ensureBackgroundThread
import org.fossify.messages.R
import org.fossify.messages.models.Conversation
import org.fossify.messages.models.FilterFolder

private const val CHECKED_ALPHA = 0.3f
private const val STROKE_ALPHA = 0.5f

/**
 * The filter chips above the inbox: All, Unread, then one chip for each folder, in the order of the rules that file
 * into them. One is selected at a time, All by default. A dot marks a folder with unread messages. [onChanged] runs
 * when the selection changes. Use it on the main thread.
 */
class InboxChips(private val group: ChipGroup, onChanged: () -> Unit) {
    // the folders' chips: view id to folder id
    private var folderChips = emptyMap<Int, Long>()
    private var shownFolders = emptyList<FilterFolder>()

    init {
        group.setOnCheckedStateChangeListener { _, _ -> onChanged() }
        updateColors()
    }

    /** The folder whose chip is selected, or null. */
    val folderId get() = folderChips[group.checkedChipId]

    /** The inbox's conversations that the selected chip shows. A folder's chip shows its folder instead. */
    fun apply(conversations: List<Conversation>) = when (group.checkedChipId) {
        R.id.read_filter_unread -> conversations.filter { !it.read }
        else -> conversations
    }

    /** Selects All; returns false if it was already selected. For the screen's Back handling. */
    fun selectAll(): Boolean {
        val changed = group.checkedChipId != R.id.read_filter_all
        if (changed) {
            group.check(R.id.read_filter_all)
        }
        return changed
    }

    /** Reads the folders and which hold unread messages, and shows them. */
    fun reload(activity: Activity) {
        ensureBackgroundThread {
            activity.filterRulesDB.deleteUnusedFolders()
            val folders = activity.getFoldersInRuleOrder()
            val unread = activity.getFoldersWithUnread()
            activity.runOnUiThread { show(folders, unread) }
        }
    }

    private fun show(folders: List<FilterFolder>, unread: Set<Long>) {
        if (folders != shownFolders) {
            replaceFolderChips(folders)
        }
        val dot = ContextCompat.getDrawable(group.context, R.drawable.ic_unread_dot)
        folderChips.forEach { (viewId, folder) ->
            group.findViewById<Chip>(viewId)?.apply {
                chipIcon = dot
                isChipIconVisible = folder in unread
            }
        }
        updateColors()
    }

    // A selected folder that is gone leaves All selected.
    private fun replaceFolderChips(folders: List<FilterFolder>) {
        val selected = folderId
        folderChips.keys.forEach { viewId -> group.findViewById<View>(viewId)?.let(group::removeView) }
        val inflater = LayoutInflater.from(group.context)
        folderChips = folders.associate { folder ->
            val chip = inflater.inflate(R.layout.item_folder_chip, group, false) as Chip
            chip.id = View.generateViewId()
            chip.text = folder.name
            group.addView(chip)
            chip.id to folder.id
        }
        shownFolders = folders
        if (selected != null) {
            group.check(folderChips.entries.firstOrNull { it.value == selected }?.key ?: R.id.read_filter_all)
        }
    }

    // Fossify's colours are chosen by the user, so the chips take them instead of the theme's.
    fun updateColors() {
        val context = group.context
        val textColor = context.getProperTextColor()
        val checked = intArrayOf(android.R.attr.state_checked)
        val background = ColorStateList(
            arrayOf(checked, intArrayOf()),
            intArrayOf(context.getProperPrimaryColor().adjustAlpha(CHECKED_ALPHA), android.graphics.Color.TRANSPARENT)
        )
        for (index in 0 until group.childCount) {
            (group.getChildAt(index) as Chip).apply {
                setTextColor(textColor)
                chipBackgroundColor = background
                chipStrokeColor = ColorStateList.valueOf(textColor.adjustAlpha(STROKE_ALPHA))
                checkedIconTint = ColorStateList.valueOf(textColor)
                chipIconTint = ColorStateList.valueOf(context.getProperPrimaryColor())
            }
        }
    }
}
