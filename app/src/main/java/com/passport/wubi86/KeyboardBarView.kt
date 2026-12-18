package com.passport.wubi86

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.os.Build
import android.view.KeyEvent
import android.view.RoundedCorner
import android.view.MotionEvent
import android.view.View
import android.widget.LinearLayout

/**
 * The whole input view, top to bottom: the candidate row (only while there is something to show),
 * the symbol panel or the emoji pane (only while open) and the button row (always). It draws what [InputSession]
 * tells it and reports touches through [Listener]; it decides nothing about what a key types.
 */
class KeyboardBarView(context: Context, darkMode: Boolean) : LinearLayout(context) {
    interface Listener {
        fun onShift()
        /** A finger went down on Shift; [onShiftRelease] when it lifts or leaves. A tap also calls [onShift]. */
        fun onShiftPress()
        fun onShiftRelease()
        /** One of the punctuation keys of the button row. */
        fun onPunctuation(text: String)
        /** Long press on the comma key. */
        fun onModeSwitch()
        /** The @123 key, or the down arrow that replaces it while the panel is open. */
        fun onSymbolsKey()
        fun onPanelPage()
        /** A panel key, named by the hardware key it mirrors; Space is [KeyEvent.KEYCODE_SPACE]. */
        fun onPanelKey(keyCode: Int)
        /** The emoji key, or the down arrow that replaces it while the emoji pane is open. */
        fun onEmojiKey()
        /** An emoji of the pane was tapped. */
        fun onEmoji(text: String)
        /** The recently used emoji, newest first. */
        fun emojiRecents(): List<String>
    }

    private val density = resources.displayMetrics.density
    private var palette = if (darkMode) BarPalette.DARK else BarPalette.LIGHT
    private var listener: Listener? = null
    private var toolbar = ToolbarState()
    private var modeLabel = ""
    private var openPicker: (() -> Unit)? = null

    private val strip = CandidateStripView(context, darkMode)
    private val panel = LinearLayout(context).apply { orientation = VERTICAL }
    private val buttonRow = LinearLayout(context).apply {
        orientation = HORIZONTAL
        isBaselineAligned = false
    }

    // Declared before the keys below: key() adds to allKeys during construction.
    private val panelKeys = HashMap<Int, BarKeyView>()
    /** The panel's Space, and the letter page's keys that take its place. */
    private var panelSpaceKey: BarKeyView? = null
    private val letterPageKeys = ArrayList<BarKeyView>()
    private val allKeys = ArrayList<BarKeyView>()

    private val shiftKey = key(special = true) { listener?.onShift() }.apply {
        // Returns false so the view still shows the press and reports the tap.
        setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> listener?.onShiftPress()
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> listener?.onShiftRelease()
            }
            false
        }
    }
    /** Shows the mode label in its corner. A long press opens the input method picker. */
    private val emojiKey = key { listener?.onEmojiKey() }
    private val emojiPane = EmojiPaneView(
        context, palette, recents = { listener?.emojiRecents().orEmpty() }, onPick = { listener?.onEmoji(it) },
    )
    private val symbolsKey = key(special = true, textSp = 15f, bold = true) { listener?.onSymbolsKey() }
    private val pageKey = key(special = true) { listener?.onPanelPage() }

    val currentPageFirst: String? get() = strip.currentPageFirst
    fun indexOnPage(position: Int): Int? = strip.indexOnPage(position)
    fun showNextPage() = strip.showNextPage()
    fun showPreviousPage() = strip.showPreviousPage()
    fun setCandidateListener(listener: (Int) -> Unit) = strip.setCandidateListener(listener)
    fun showFnHint(text: String?) = strip.showFnHint(text)
    fun setXHintText(text: String) = strip.setXHintText(text)
    fun showXHint(show: Boolean) = strip.showXHint(show)
    fun resetCandidateRow() = strip.resetForNewField()

    init {
        orientation = VERTICAL
        addView(strip, LayoutParams(LayoutParams.MATCH_PARENT, dp(CANDIDATE_ROW_DP)))
        addView(panel, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(emojiPane, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(buttonRow, LayoutParams(LayoutParams.MATCH_PARENT, dp(BUTTON_ROW_DP)))
        buildButtonRow()
        buildPanel()
        setPadding(0, dp(1), 0, dp(1))
        applyPalette()
        renderToolbar()
    }

    fun setListener(listener: Listener) { this.listener = listener }

    fun setDarkMode(dark: Boolean) {
        strip.setDarkMode(dark)
        val next = if (dark) BarPalette.DARK else BarPalette.LIGHT
        if (next == palette) return
        palette = next
        applyPalette()
    }

    /** [openPicker] is null when the system shows its own input method switcher. */
    fun setInputMethodPicker(openPicker: (() -> Unit)?) {
        this.openPicker = openPicker
        if (openPicker == null) {
            emojiKey.setOnLongClickListener(null)
            emojiKey.isLongClickable = false
        } else {
            emojiKey.setOnLongClickListener {
                openPicker()
                true
            }
        }
    }

    fun update(state: StripState) {
        if (modeLabel != state.modeLabel) {
            modeLabel = state.modeLabel
            emojiKey.corner = modeLabel
        }
        strip.update(state)
    }

    fun updateToolbar(state: ToolbarState) {
        if (state == toolbar) return
        val emojiOpened = state.emojiOpen && !toolbar.emojiOpen
        toolbar = state
        if (emojiOpened) emojiPane.open()
        renderToolbar()
    }

    private fun buildButtonRow() {
        buttonRow.addView(shiftKey, weighted(WIDE_KEY_WEIGHT))
        buttonRow.addView(emojiKey, weighted(1f))
        PUNCTUATION.forEach { text ->
            val view = key(textSp = 22f) { listener?.onPunctuation(text) }
            view.label = text
            view.contentDescription = text
            if (text == MODE_SWITCH_KEY) {
                view.setOnLongClickListener {
                    listener?.onModeSwitch()
                    true
                }
            }
            buttonRow.addView(view, weighted(1f))
        }
        buttonRow.addView(symbolsKey, weighted(WIDE_KEY_WEIGHT))
    }

    /**
     * Row 1 is ten keys wide; rows 2 and 3 are nine wide and share the page toggle in column 10.
     * All keys sit on one fixed grid so the columns line up from row to row.
     */
    private fun buildPanel() {
        val rows = SymbolPanelLayout.rows
        val grid = PanelGridLayout(
            context,
            columns = SymbolPanelLayout.COLUMNS,
            rows = rows.size,
            rowHeight = dp(PANEL_ROW_DP),
            gap = dp(1),
        )
        rows.forEachIndexed { rowIndex, cells ->
            var column = 0
            cells.forEach { cell ->
                val view = key(textSp = 22f) { listener?.onPanelKey(cell.keyCode) }
                if (cell.isSpace) {
                    view.icon = BarKeyView.Icon.SPACE
                    view.contentDescription = context.getString(R.string.toolbar_space)
                    panelSpaceKey = view
                    SymbolPanelLayout.letterPageSpaceKeys.forEachIndexed { index, keyCode ->
                        val extra = key(special = true) { listener?.onPanelKey(keyCode) }
                        if (keyCode == KeyEvent.KEYCODE_DEL) {
                            extra.icon = BarKeyView.Icon.BACKSPACE
                            extra.contentDescription = context.getString(R.string.toolbar_backspace)
                        } else {
                            extra.icon = BarKeyView.Icon.ENTER
                            extra.contentDescription = context.getString(R.string.toolbar_enter)
                        }
                        extra.visibility = View.GONE
                        letterPageKeys += extra
                        grid.addCell(extra, PanelGridLayout.Cell(rowIndex, column + index))
                    }
                } else {
                    view.corner = SymbolPanelLayout.keyLabel(cell.keyCode).toString()
                    panelKeys[cell.keyCode] = view
                }
                grid.addCell(view, PanelGridLayout.Cell(rowIndex, column, columnSpan = cell.columns))
                column += cell.columns
            }
        }
        grid.addCell(
            pageKey,
            PanelGridLayout.Cell(row = 1, column = SymbolPanelLayout.COLUMNS - 1, rowSpan = rows.size - 1),
        )
        panel.addView(grid, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }

    private fun renderToolbar() {
        shiftKey.icon = when (toolbar.shift) {
            ShiftLatch.State.OFF -> BarKeyView.Icon.SHIFT_OFF
            ShiftLatch.State.ONCE -> BarKeyView.Icon.SHIFT_ONCE
            ShiftLatch.State.LOCK -> BarKeyView.Icon.SHIFT_LOCK
        }
        shiftKey.contentDescription = context.getString(
            when (toolbar.shift) {
                ShiftLatch.State.OFF -> R.string.toolbar_shift_off
                ShiftLatch.State.ONCE -> R.string.toolbar_shift_once
                ShiftLatch.State.LOCK -> R.string.toolbar_shift_lock
            },
        )
        if (toolbar.panelOpen) {
            symbolsKey.label = ""
            symbolsKey.icon = BarKeyView.Icon.CHEVRON_DOWN
            symbolsKey.contentDescription = context.getString(R.string.toolbar_symbols_close)
        } else {
            symbolsKey.icon = null
            symbolsKey.label = SYMBOLS_LABEL
            symbolsKey.contentDescription = context.getString(R.string.toolbar_symbols_open)
        }
        emojiKey.icon = if (toolbar.emojiOpen) BarKeyView.Icon.CHEVRON_DOWN else BarKeyView.Icon.EMOJI
        emojiKey.contentDescription = context.getString(
            if (toolbar.emojiOpen) R.string.toolbar_emoji_close else R.string.toolbar_emoji_open,
        )
        emojiPane.visibility = if (toolbar.emojiOpen) View.VISIBLE else View.GONE
        panel.visibility = if (toolbar.panelOpen) View.VISIBLE else View.GONE
        buttonRow.visibility = if (toolbar.deviceMode == DeviceMode.TITAN) View.GONE else View.VISIBLE
        applyCornerInset()
        val pageCount = SymbolPanelLayout.pageCount(toolbar.deviceMode)
        val symbols = SymbolPanelLayout.symbols(toolbar.panelPage)
        val letterPage = toolbar.panelPage == SymbolPanelLayout.LETTER_PAGE
        val capitals = letterPage && toolbar.shift != ShiftLatch.State.OFF
        panelKeys.forEach { (keyCode, view) ->
            val symbol = symbols[keyCode].orEmpty().let { if (capitals) it.uppercase() else it }
            view.label = symbol
            view.contentDescription = symbol
            // The letter page shows the letters themselves: the hardware letter in the corner would repeat it.
            view.corner = if (letterPage) "" else SymbolPanelLayout.keyLabel(keyCode).toString()
        }
        panelSpaceKey?.visibility = if (letterPage) View.GONE else View.VISIBLE
        letterPageKeys.forEach { it.visibility = if (letterPage) View.VISIBLE else View.GONE }
        pageKey.icon = BarKeyView.Icon.PAGE_DOTS
        pageKey.activeDot = toolbar.panelPage
        pageKey.dotCount = pageCount
        pageKey.contentDescription = context.getString(
            R.string.toolbar_symbols_page, toolbar.panelPage + 1, pageCount,
        )
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        applyCornerInset()
    }

    /**
     * The Titan's screen has rounded bottom corners that cut into the lowest row of the bar, so
     * that row is inset from both sides by half the corner radius. The P26 is left as it is.
     */
    private fun applyCornerInset() {
        // The display's own corners: an IME window's insets do not always carry them.
        val display = if (toolbar.deviceMode == DeviceMode.TITAN && Build.VERSION.SDK_INT >= 31) context.display else null
        val left = display?.getRoundedCorner(RoundedCorner.POSITION_BOTTOM_LEFT)?.radius?.div(2) ?: 0
        val right = display?.getRoundedCorner(RoundedCorner.POSITION_BOTTOM_RIGHT)?.radius?.div(2) ?: 0
        val lowest = when {
            toolbar.emojiOpen -> emojiPane
            toolbar.panelOpen -> panel
            else -> strip
        }
        // Padding, not margins: the row's own background reaches into the corners.
        listOf(strip, panel, emojiPane).forEach { view ->
            val start = if (view === lowest) left else 0
            val end = if (view === lowest) right else 0
            if (view.paddingLeft != start || view.paddingRight != end) {
                view.setPadding(start, view.paddingTop, end, view.paddingBottom)
            }
        }
    }

    private fun applyPalette() {
        setBackgroundColor(palette.bar)
        allKeys.forEach { it.palette = palette }
        emojiPane.palette = palette
    }

    private fun key(
        special: Boolean = false,
        textSp: Float = 20f,
        bold: Boolean = false,
        onClick: () -> Unit,
    ) = BarKeyView(context, palette, special, textSp, bold).also { view ->
        view.setOnClickListener { onClick() }
        allKeys += view
    }

    private fun weighted(weight: Float) = LayoutParams(0, LayoutParams.MATCH_PARENT, weight).apply {
        setMargins(dp(1), dp(1), dp(1), dp(1))
    }

    private fun dp(value: Int): Int = (value * density + 0.5f).toInt()

    private companion object {
        const val CANDIDATE_ROW_DP = 48
        const val BUTTON_ROW_DP = 46
        const val PANEL_ROW_DP = 48
        const val WIDE_KEY_WEIGHT = 2f
        const val SYMBOLS_LABEL = "@123"
        const val MODE_SWITCH_KEY = ","
        val PUNCTUATION = listOf(",", "'", ":", "!", "?", ".")
    }
}

/** One key of the button row, the symbol panel or the emoji tabs: a flat rectangle with a label or a drawn icon. */
internal class BarKeyView(
    context: Context,
    palette: BarPalette,
    private val special: Boolean,
    textSp: Float,
    bold: Boolean,
) : View(context) {
    enum class Icon { SHIFT_OFF, SHIFT_ONCE, SHIFT_LOCK, CHEVRON_DOWN, SPACE, PAGE_DOTS, EMOJI, BACKSPACE, ENTER }

    private val density = resources.displayMetrics.density
    private val scaledDensity = density * resources.configuration.fontScale
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = textSp * scaledDensity
        if (bold) typeface = Typeface.DEFAULT_BOLD
    }
    private val cornerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.RIGHT
        textSize = 10f * scaledDensity
    }
    private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeWidth = 1.6f * density
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }
    private val path = Path()

    var palette: BarPalette = palette
        set(value) { field = value; invalidate() }
    var label: String = ""
        set(value) { if (field != value) { field = value; invalidate() } }
    /** The hardware letter, drawn small in the top right corner. */
    var corner: String = ""
        set(value) { if (field != value) { field = value; invalidate() } }
    var icon: Icon? = null
        set(value) { if (field != value) { field = value; invalidate() } }
    /** A tab: its label is dimmed unless the view is selected, and a selected tab is underlined. */
    var tab: Boolean = false

    /** For [Icon.PAGE_DOTS]: which dot is the current page, from 0. */
    var activeDot: Int = 0
        set(value) { if (field != value) { field = value; invalidate() } }
    var dotCount: Int = SymbolPanelLayout.PAGE_COUNT
        set(value) { if (field != value) { field = value; invalidate() } }

    init {
        isClickable = true
        isFocusable = true
    }

    override fun drawableStateChanged() {
        super.drawableStateChanged()
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(
            when {
                isPressed && isClickable -> palette.keyPressed
                special -> palette.keySpecial
                else -> palette.key
            },
        )
        val centerX = width / 2f
        val centerY = height / 2f
        when (icon) {
            Icon.SHIFT_OFF, Icon.SHIFT_ONCE, Icon.SHIFT_LOCK -> drawShift(canvas, centerX, centerY)
            Icon.CHEVRON_DOWN -> drawChevron(canvas, centerX, centerY)
            Icon.SPACE -> drawSpace(canvas, centerX, centerY)
            Icon.PAGE_DOTS -> drawDots(canvas, centerX, centerY)
            Icon.EMOJI -> drawFace(canvas, centerX, centerY)
            Icon.BACKSPACE -> drawBackspace(canvas, centerX, centerY)
            Icon.ENTER -> drawEnter(canvas, centerX, centerY)
            null -> if (label.isNotEmpty()) {
                textPaint.color = palette.text
                if (tab && !isSelected) textPaint.alpha = TAB_DIMMED_ALPHA
                val baseline = centerY - (textPaint.descent() + textPaint.ascent()) / 2f
                canvas.drawText(label, centerX, baseline, textPaint)
            }
        }
        if (tab && isSelected) {
            iconPaint.color = palette.highlight
            iconPaint.style = Paint.Style.FILL
            canvas.drawRect(0f, height - 3f * density, width.toFloat(), height.toFloat(), iconPaint)
        }
        if (corner.isNotEmpty()) {
            cornerPaint.color = palette.corner
            canvas.drawText(corner, width - 4f * density, 4f * density - cornerPaint.ascent(), cornerPaint)
        }
    }

    /** An upward arrow: outlined when off, filled when on, filled with a bar under it when locked. */
    private fun drawShift(canvas: Canvas, centerX: Float, centerY: Float) {
        val unit = density
        val locked = icon == Icon.SHIFT_LOCK
        val top = centerY - 10f * unit - if (locked) 2f * unit else 0f
        path.rewind()
        path.moveTo(centerX, top)
        path.lineTo(centerX + 10f * unit, top + 10f * unit)
        path.lineTo(centerX + 4.5f * unit, top + 10f * unit)
        path.lineTo(centerX + 4.5f * unit, top + 18f * unit)
        path.lineTo(centerX - 4.5f * unit, top + 18f * unit)
        path.lineTo(centerX - 4.5f * unit, top + 10f * unit)
        path.lineTo(centerX - 10f * unit, top + 10f * unit)
        path.close()
        val engaged = icon != Icon.SHIFT_OFF
        iconPaint.color = if (engaged) palette.highlight else palette.text
        iconPaint.style = if (engaged) Paint.Style.FILL_AND_STROKE else Paint.Style.STROKE
        canvas.drawPath(path, iconPaint)
        if (locked) {
            iconPaint.style = Paint.Style.FILL
            canvas.drawRect(
                centerX - 6f * unit, top + 21f * unit, centerX + 6f * unit, top + 23.5f * unit, iconPaint,
            )
        }
    }

    private fun drawChevron(canvas: Canvas, centerX: Float, centerY: Float) {
        val unit = density
        path.rewind()
        path.moveTo(centerX - 9f * unit, centerY - 4f * unit)
        path.lineTo(centerX, centerY + 5f * unit)
        path.lineTo(centerX + 9f * unit, centerY - 4f * unit)
        iconPaint.color = palette.text
        iconPaint.style = Paint.Style.STROKE
        canvas.drawPath(path, iconPaint)
    }

    /** A round face with two eyes and a smile. */
    private fun drawFace(canvas: Canvas, centerX: Float, centerY: Float) {
        val unit = density
        iconPaint.color = palette.text
        iconPaint.style = Paint.Style.STROKE
        canvas.drawCircle(centerX, centerY, 10.5f * unit, iconPaint)
        canvas.drawArc(
            centerX - 6f * unit, centerY - 6.5f * unit, centerX + 6f * unit, centerY + 6f * unit,
            25f, 130f, false, iconPaint,
        )
        iconPaint.style = Paint.Style.FILL
        canvas.drawCircle(centerX - 3.8f * unit, centerY - 3.2f * unit, 1.4f * unit, iconPaint)
        canvas.drawCircle(centerX + 3.8f * unit, centerY - 3.2f * unit, 1.4f * unit, iconPaint)
    }

    private fun drawSpace(canvas: Canvas, centerX: Float, centerY: Float) {
        val unit = density
        val half = minOf(width / 2f - 10f * unit, 26f * unit)
        path.rewind()
        path.moveTo(centerX - half, centerY + 1f * unit)
        path.lineTo(centerX - half, centerY + 7f * unit)
        path.lineTo(centerX + half, centerY + 7f * unit)
        path.lineTo(centerX + half, centerY + 1f * unit)
        iconPaint.color = palette.text
        iconPaint.style = Paint.Style.STROKE
        canvas.drawPath(path, iconPaint)
    }

    /** One dot per page, in a column: the page key is one column wide and two rows tall. */
    private fun drawDots(canvas: Canvas, centerX: Float, centerY: Float) {
        val unit = density
        iconPaint.style = Paint.Style.FILL
        for (dot in 0 until dotCount) {
            iconPaint.color = if (dot == activeDot) palette.highlight else palette.dotInactive
            val offset = (dot - (dotCount - 1) / 2f) * 12f * unit
            canvas.drawCircle(centerX, centerY + offset, 3.5f * unit, iconPaint)
        }
    }

    /** A key cap pointing left with a cross in it. */
    private fun drawBackspace(canvas: Canvas, centerX: Float, centerY: Float) {
        val unit = density
        val left = centerX - 11f * unit
        val right = centerX + 10f * unit
        val half = 7f * unit
        path.rewind()
        path.moveTo(left, centerY)
        path.lineTo(left + 6f * unit, centerY - half)
        path.lineTo(right, centerY - half)
        path.lineTo(right, centerY + half)
        path.lineTo(left + 6f * unit, centerY + half)
        path.close()
        val crossX = centerX + 2f * unit
        val cross = 3f * unit
        path.moveTo(crossX - cross, centerY - cross)
        path.lineTo(crossX + cross, centerY + cross)
        path.moveTo(crossX + cross, centerY - cross)
        path.lineTo(crossX - cross, centerY + cross)
        iconPaint.color = palette.text
        iconPaint.style = Paint.Style.STROKE
        canvas.drawPath(path, iconPaint)
    }

    /** A return arrow: down from the top right, then left to an arrowhead. */
    private fun drawEnter(canvas: Canvas, centerX: Float, centerY: Float) {
        val unit = density
        val right = centerX + 9f * unit
        val left = centerX - 9f * unit
        val baseline = centerY + 4f * unit
        path.rewind()
        path.moveTo(right, centerY - 8f * unit)
        path.lineTo(right, baseline)
        path.lineTo(left, baseline)
        path.moveTo(left + 5f * unit, baseline - 5f * unit)
        path.lineTo(left, baseline)
        path.lineTo(left + 5f * unit, baseline + 5f * unit)
        iconPaint.color = palette.text
        iconPaint.style = Paint.Style.STROKE
        canvas.drawPath(path, iconPaint)
    }

    private companion object {
        const val TAB_DIMMED_ALPHA = 115
    }
}
