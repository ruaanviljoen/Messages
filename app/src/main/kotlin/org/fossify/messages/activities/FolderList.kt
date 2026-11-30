package org.fossify.messages.activities

import android.annotation.SuppressLint
import android.content.Intent
import org.fossify.commons.extensions.beGoneIf
import org.fossify.commons.extensions.beVisibleIf
import org.fossify.commons.extensions.getProperBackgroundColor
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.getProperTextColor
import org.fossify.commons.helpers.ensureBackgroundThread
import org.fossify.messages.adapters.FolderConversationsAdapter
import org.fossify.messages.databinding.FolderListBinding
import org.fossify.messages.helpers.FOLDER_ID
import org.fossify.messages.helpers.THREAD_ID
import org.fossify.messages.helpers.THREAD_TITLE
import org.fossify.messages.helpers.getFolderConversations
import org.fossify.messages.models.Conversation

/**
 * A folder's conversations in a list. The folder screen shows one, and the inbox shows one over its own list while a
 * folder's chip is selected. Tapping a conversation opens its messages in the folder; selecting conversations offers
 * the folder's actions. Use it on the main thread.
 */
class FolderList(private val activity: SimpleActivity, private val views: FolderListBinding) {
    var folderId: Long? = null
        private set

    /** Shows the conversations of [folder], or hides the list when it is null. */
    fun show(folder: Long?) {
        if (folder != folderId) {
            folderId = folder
            // an adapter belongs to one folder; a selection in the old folder must not act on the new one
            (views.folderConversationsList.adapter as? FolderConversationsAdapter)?.finishActMode()
            views.folderConversationsList.adapter = null
        }
        views.root.beVisibleIf(folder != null)
        load()
    }

    /** Reads the folder's conversations again, for example after its messages changed. */
    fun load() {
        val folder = folderId ?: return
        ensureBackgroundThread {
            val conversations = activity.getFolderConversations(folder).sortedByDescending { it.date }
            activity.runOnUiThread {
                if (folder == folderId) {
                    views.folderPlaceholder.beVisibleIf(conversations.isEmpty())
                    views.folderFastscroller.beGoneIf(conversations.isEmpty())
                    adapter(folder).updateConversations(ArrayList(conversations))
                }
            }
        }
    }

    fun updateColors() {
        views.root.setBackgroundColor(activity.getProperBackgroundColor())
        views.folderPlaceholder.setTextColor(activity.getProperTextColor())
        views.folderFastscroller.updateColors(activity.getProperPrimaryColor())
    }

    @SuppressLint("NotifyDataSetChanged")
    private fun adapter(folder: Long): FolderConversationsAdapter {
        return views.folderConversationsList.adapter as? FolderConversationsAdapter
            ?: FolderConversationsAdapter(
                activity = activity,
                folderId = folder,
                recyclerView = views.folderConversationsList,
                onRefresh = { adapter(folder).notifyDataSetChanged() },
                itemClick = { open(it as Conversation, folder) }
            ).also { views.folderConversationsList.adapter = it }
    }

    private fun open(conversation: Conversation, folder: Long) {
        Intent(activity, ThreadActivity::class.java).apply {
            putExtra(THREAD_ID, conversation.threadId)
            putExtra(THREAD_TITLE, conversation.title)
            putExtra(FOLDER_ID, folder)
            activity.startActivity(this)
        }
    }
}
