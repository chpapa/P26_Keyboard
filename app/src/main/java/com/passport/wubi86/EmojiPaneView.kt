package com.passport.wubi86

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.LinearLayout
import android.widget.ScrollView
import kotlin.math.abs

/**
 * The emoji pane of [KeyboardBarView]: a grid that scrolls up and down, over a row of tabs. The
 * first tab is the recently used emoji; the others are the Unicode groups. Emoji that the device
 * font cannot draw are left out.
 */
internal class EmojiPaneView(
    context: Context,
    palette: BarPalette,
    /** The recently used emoji, newest first. Read each time the pane opens. */
    private val recents: () -> List<String>,
    onPick: (String) -> Unit,
) : LinearLayout(context) {
    private val density = resources.displayMetrics.density
    private val glyphPaint = Paint()
    private val grid = EmojiGridView(context, palette, onPick).apply {
        emptyText = context.getString(R.string.emoji_no_recent)
    }
    private val scroll = ScrollView(context).apply {
        isVerticalScrollBarEnabled = true
        overScrollMode = View.OVER_SCROLL_NEVER
        addView(grid, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }
    private val tabs = ArrayList<BarKeyView>()

    /** The groups of the asset, read at the first opening. */
    private var groups: List<EmojiGroup>? = null

    /** What each tab shows, already without the emoji the font lacks. Index 0 is the recent tab. */
    private val shown = HashMap<Int, List<String>>()

    var palette: BarPalette = palette
        set(value) {
            field = value
            grid.palette = value
            tabs.forEach { it.palette = value }
        }

    init {
        orientation = VERTICAL
        addView(scroll, LayoutParams(LayoutParams.MATCH_PARENT, dp(GRID_DP)))
    }

    /** Shows the recent tab, or the first group while nothing has been used yet. */
    fun open() {
        if (groups == null) load()
        shown[RECENT_TAB] = recents().filter(glyphPaint::hasGlyph)
        select(if (shown[RECENT_TAB].isNullOrEmpty() && tabs.size > 1) RECENT_TAB + 1 else RECENT_TAB)
    }

    private fun load() {
        val loaded = runCatching {
            context.assets.open(EmojiCatalog.ASSET).bufferedReader().useLines { EmojiCatalog.parse(it) }
        }.getOrDefault(emptyList())
        groups = loaded
        val row = PanelGridLayout(context, columns = loaded.size + 1, rows = 1, rowHeight = dp(TAB_ROW_DP), gap = dp(1))
        val labels = listOf(RECENT_ICON to context.getString(R.string.emoji_recent)) + loaded.map { it.icon to it.name }
        labels.forEachIndexed { index, (icon, name) ->
            val tab = BarKeyView(context, palette, special = true, textSp = 19f, bold = false).apply {
                tab = true
                label = icon
                contentDescription = name
                setOnClickListener { select(index) }
            }
            tabs += tab
            row.addCell(tab, PanelGridLayout.Cell(row = 0, column = index))
        }
        addView(row, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }

    private fun select(index: Int) {
        tabs.forEachIndexed { tabIndex, tab -> tab.isSelected = tabIndex == index }
        grid.items = shown.getOrPut(index) {
            groups.orEmpty().getOrNull(index - 1)?.emoji.orEmpty().filter(glyphPaint::hasGlyph)
        }
        scroll.scrollTo(0, 0)
    }

    private fun dp(value: Int): Int = (value * density + 0.5f).toInt()

    private companion object {
        const val RECENT_TAB = 0
        const val RECENT_ICON = "🕒"
        /** Three and a half rows, so the cut row shows that the grid scrolls. */
        const val GRID_DP = 154
        const val TAB_ROW_DP = 40
    }
}

/** The emoji of one tab, drawn on a fixed grid. Only the rows on screen are drawn. */
internal class EmojiGridView(
    context: Context,
    palette: BarPalette,
    private val onPick: (String) -> Unit,
) : View(context) {
    private val density = resources.displayMetrics.density
    private val cellHeight = (CELL_DP * density + 0.5f).toInt()
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        // In dp, not sp: a larger system font must not push emoji out of their cells.
        textSize = EMOJI_DP * density
    }
    private val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = 15f * density
    }
    private val pressedPaint = Paint()
    private val clip = Rect()
    private var pressed = -1
    private var downX = 0f
    private var downY = 0f

    var palette: BarPalette = palette
        set(value) { field = value; invalidate() }

    /** Shown in place of the grid while [items] is empty. */
    var emptyText: String = ""

    var items: List<String> = emptyList()
        set(value) {
            field = value
            pressed = -1
            requestLayout()
            invalidate()
        }

    private val rowCount: Int get() = (items.size + COLUMNS - 1) / COLUMNS

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), maxOf(rowCount, 1) * cellHeight)
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(palette.surface)
        if (items.isEmpty()) {
            hintPaint.color = palette.hint
            canvas.drawText(emptyText, width / 2f, cellHeight / 2f - (hintPaint.descent() + hintPaint.ascent()) / 2f, hintPaint)
            return
        }
        if (!canvas.getClipBounds(clip)) return
        val firstRow = (clip.top / cellHeight).coerceAtLeast(0)
        val lastRow = ((clip.bottom - 1) / cellHeight).coerceAtMost(rowCount - 1)
        val baselineOffset = cellHeight / 2f - (paint.descent() + paint.ascent()) / 2f
        for (row in firstRow..lastRow) {
            for (column in 0 until COLUMNS) {
                val index = row * COLUMNS + column
                if (index >= items.size) break
                val left = edge(column)
                val right = edge(column + 1)
                if (index == pressed) {
                    pressedPaint.color = palette.keyPressed
                    canvas.drawRect(left.toFloat(), (row * cellHeight).toFloat(), right.toFloat(), ((row + 1) * cellHeight).toFloat(), pressedPaint)
                }
                canvas.drawText(items[index], (left + right) / 2f, row * cellHeight + baselineOffset, paint)
            }
        }
    }

    /** A tap picks an emoji. A drag is a scroll: the ScrollView takes it over and cancels the press. */
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                press(indexAt(event.x, event.y))
            }
            MotionEvent.ACTION_MOVE ->
                if (abs(event.x - downX) > touchSlop || abs(event.y - downY) > touchSlop) press(-1)
            MotionEvent.ACTION_UP -> {
                val picked = items.getOrNull(pressed)
                press(-1)
                if (picked != null) {
                    performClick()
                    onPick(picked)
                }
            }
            MotionEvent.ACTION_CANCEL -> press(-1)
        }
        return true
    }

    private fun press(index: Int) {
        if (pressed == index) return
        pressed = index
        invalidate()
    }

    private fun indexAt(x: Float, y: Float): Int {
        if (width == 0 || x < 0 || y < 0) return -1
        val column = (x.toLong() * COLUMNS / width).toInt().coerceAtMost(COLUMNS - 1)
        val index = (y / cellHeight).toInt() * COLUMNS + column
        return if (index < items.size) index else -1
    }

    private fun edge(column: Int): Int = (column.toLong() * width / COLUMNS).toInt()

    private companion object {
        const val COLUMNS = 10
        const val CELL_DP = 44
        const val EMOJI_DP = 27f
    }
}
