package com.holyvideo.app.ui

import android.content.Context
import android.util.AttributeSet
import android.widget.FrameLayout

/** One media-grid tile. Height follows the column width. */
class SquareCell(context: Context, attrs: AttributeSet? = null) : FrameLayout(context, attrs) {
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(widthMeasureSpec, widthMeasureSpec)
    }
}
