package org.fossify.messages.views

import android.os.Bundle
import android.os.Looper
import android.view.ActionMode
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.TextView
import androidx.appcompat.app.ActionBar
import androidx.appcompat.app.AppCompatActivity
import org.fossify.messages.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.GraphicsMode

/** Lays out the inbox's selection bar at phone widths, with the title set up as Fossify Commons does. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SelectionTitleTest {
    @Test
    fun countsUpToThousandsAreNeverCutOff() {
        for (width in listOf(320, 360, 384, 411)) {
            for (fontScale in listOf(1f, 1.3f, 2f)) {
                val title = showSelectionBar(width, fontScale)
                for (count in listOf("1 / 42", "1 / 2999", "99 / 2999")) {
                    title.show(count)
                    assertEquals(count.replace(" ", ""), title.text.toString())
                    assertEquals("$count at ${width}dp, font $fontScale", 0, title.layout.getEllipsisCount(0))
                }
            }
        }
    }

    @Test
    fun textIsFullSizeWhereItFitsAndGrowsBackAfterShrinking() {
        val title = showSelectionBar(width = 360, fontScale = 1f)
        val fullSize = title.resources.getDimension(org.fossify.commons.R.dimen.actionbar_text_size)
        title.show("99 / 2999")
        assertEquals(fullSize, title.textSize)
        title.show("2999 / 2999")
        assertTrue(title.textSize < fullSize)
        assertEquals(0, title.layout.getEllipsisCount(0))
        title.show("1 / 42")
        assertEquals(fullSize, title.textSize)
    }

    private fun showSelectionBar(width: Int, fontScale: Float): TextView {
        RuntimeEnvironment.setQualifiers("w${width}dp-h800dp-xxhdpi")
        RuntimeEnvironment.setFontScale(fontScale)
        val activity = Robolectric.buildActivity(SelectionBarActivity::class.java).setup().get()
        val title = LayoutInflater.from(activity).inflate(R.layout.actionbar_title, null) as TextView
        title.layoutParams = ActionBar.LayoutParams(WRAP_CONTENT, MATCH_PARENT)
        activity.startActionMode(object : ActionMode.Callback {
            override fun onCreateActionMode(mode: ActionMode, menu: Menu): Boolean {
                mode.customView = title
                activity.menuInflater.inflate(R.menu.cab_conversations, menu)
                // a conversation can be either pinned or unpinned, so only one of the two shows
                menu.findItem(R.id.cab_unpin_conversation).isVisible = false
                return true
            }

            override fun onPrepareActionMode(mode: ActionMode, menu: Menu) = false
            override fun onActionItemClicked(mode: ActionMode, item: MenuItem) = false
            override fun onDestroyActionMode(mode: ActionMode) = Unit
        })
        return title
    }

    private fun TextView.show(count: String) {
        text = count
        shadowOf(Looper.getMainLooper()).idle()
    }

    class SelectionBarActivity : AppCompatActivity() {
        override fun onCreate(savedInstanceState: Bundle?) {
            setTheme(R.style.AppTheme)
            super.onCreate(savedInstanceState)
            setContentView(View(this))
        }
    }
}
