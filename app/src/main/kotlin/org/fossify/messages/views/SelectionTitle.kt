package org.fossify.messages.views

import android.content.Context
import android.text.TextPaint
import android.util.AttributeSet
import android.util.TypedValue
import androidx.appcompat.widget.AppCompatTextView

/**
 * The selection bar's title, such as "99/2999". Its text gets smaller when the icons leave too little room, and large
 * again when there is room. Android's own auto-sizing does not work here, because Fossify Commons gives the title
 * wrap_content width.
 */
class SelectionTitle(context: Context, attrs: AttributeSet) : AppCompatTextView(context, attrs) {
    private val fullSize = textSize

    // not scaled with the font setting, because a large font leaves the least room
    private val smallestSize = SMALLEST_SIZE_DP * resources.displayMetrics.density

    // Fossify Commons writes "99 / 2999"
    override fun setText(text: CharSequence?, type: BufferType?) {
        super.setText(text?.toString()?.replace(" / ", "/"), type)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val room = if (MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED) {
            Int.MAX_VALUE
        } else {
            MeasureSpec.getSize(widthMeasureSpec) - compoundPaddingLeft - compoundPaddingRight
        }
        setTextSize(TypedValue.COMPLEX_UNIT_PX, sizeFitting(room))
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    private fun sizeFitting(room: Int): Float {
        val measuring = TextPaint(paint).apply { textSize = fullSize }
        while (measuring.textSize > smallestSize && measuring.measureText(text.toString()) > room) {
            measuring.textSize = (measuring.textSize - 1).coerceAtLeast(smallestSize)
        }
        return measuring.textSize
    }

    private companion object {
        const val SMALLEST_SIZE_DP = 12f
    }
}
