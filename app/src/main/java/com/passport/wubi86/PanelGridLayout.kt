package com.passport.wubi86

import android.content.Context
import android.view.View
import android.view.ViewGroup

/**
 * Lays its children on a fixed grid of [columns] × [rows] equal cells, so that every row's column
 * edges line up exactly; a weighted LinearLayout per row drifts when rows have different key
 * counts or spans. Each child gives its cell with [Cell] layout params; [gap] is the space kept
 * around every key.
 */
internal class PanelGridLayout(
    context: Context,
    private val columns: Int,
    private val rows: Int,
    private val rowHeight: Int,
    private val gap: Int,
) : ViewGroup(context) {

    class Cell(val row: Int, val column: Int, val rowSpan: Int = 1, val columnSpan: Int = 1) :
        LayoutParams(WRAP_CONTENT, WRAP_CONTENT)

    fun addCell(view: View, cell: Cell) = addView(view, cell)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        for (index in 0 until childCount) {
            val child = getChildAt(index)
            val (left, top, right, bottom) = bounds(child.layoutParams as Cell, width)
            child.measure(
                MeasureSpec.makeMeasureSpec(right - left, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(bottom - top, MeasureSpec.EXACTLY),
            )
        }
        setMeasuredDimension(width, rowHeight * rows)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val width = r - l
        for (index in 0 until childCount) {
            val child = getChildAt(index)
            val (left, top, right, bottom) = bounds(child.layoutParams as Cell, width)
            child.layout(left, top, right, bottom)
        }
    }

    /** Column edges are rounded from the exact fraction of the width, so the error never adds up. */
    private fun bounds(cell: Cell, width: Int): IntArray {
        fun edge(column: Int) = (column.toLong() * width / columns).toInt()
        return intArrayOf(
            edge(cell.column) + gap,
            cell.row * rowHeight + gap,
            edge(cell.column + cell.columnSpan) - gap,
            (cell.row + cell.rowSpan) * rowHeight - gap,
        )
    }
}
