package org.fossify.messages.activities

import android.content.Context
import android.content.Intent
import android.os.Bundle
import org.fossify.commons.extensions.updateTextColors
import org.fossify.commons.extensions.viewBinding
import org.fossify.messages.R
import org.fossify.messages.databinding.ActivityFolderBinding
import org.fossify.messages.helpers.FOLDER_ID
import org.fossify.messages.helpers.FOLDER_NAME
import org.fossify.messages.models.Events
import org.fossify.messages.models.SPAM_FOLDER_ID
import org.greenrobot.eventbus.EventBus
import org.greenrobot.eventbus.Subscribe
import org.greenrobot.eventbus.ThreadMode

/**
 * A folder on its own screen, which Spam uses: its conversations ([FolderList]), with the inbox's search bar and
 * results ([MessageSearchPanel]) limited to the folder.
 */
class FolderActivity : SimpleActivity() {
    override var isSearchBarEnabled = true

    private val binding by viewBinding(ActivityFolderBinding::inflate)
    private val folderId by lazy { intent.getLongExtra(FOLDER_ID, SPAM_FOLDER_ID) }
    private val searchPanel by lazy { MessageSearchPanel(this, binding.folderMenu, binding.searchHolder, folderId) }
    private val folderList by lazy { FolderList(this, binding.folderView) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(binding.root)
        val name = intent.getStringExtra(FOLDER_NAME) ?: getString(R.string.spam)
        title = name
        binding.folderMenu.apply {
            updateHintText(getString(R.string.search_in_folder, name))
            toggleForceArrowBackIcon(true)
            onNavigateBackClickListener = { onBackPressedDispatcher.onBackPressed() }
            setupMenu()
        }
        searchPanel.setup()
        val list = binding.folderView.folderConversationsList
        setupEdgeToEdge(padBottomImeAndSystem = listOf(list))
        setupMaterialScrollListener(scrollingView = list, topAppBar = binding.folderMenu)
        EventBus.getDefault().register(this)
    }

    override fun onResume() {
        super.onResume()
        binding.folderMenu.updateColors()
        updateTextColors(binding.folderCoordinator)
        searchPanel.updateColors()
        folderList.updateColors()
        folderList.show(folderId)
    }

    override fun onDestroy() {
        super.onDestroy()
        EventBus.getDefault().unregister(this)
    }

    override fun onRestoreInstanceState(savedInstanceState: Bundle) {
        super.onRestoreInstanceState(savedInstanceState)
        searchPanel.restore()
    }

    override fun onBackPressedCompat(): Boolean {
        return if (binding.folderMenu.isSearchOpen) {
            binding.folderMenu.closeSearch()
            true
        } else {
            false
        }
    }

    companion object {
        fun intent(context: Context, folderId: Long, name: String) = Intent(context, FolderActivity::class.java).apply {
            putExtra(FOLDER_ID, folderId)
            putExtra(FOLDER_NAME, name)
        }
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    fun refreshConversations(@Suppress("unused") event: Events.RefreshConversations) {
        folderList.load()
    }
}
