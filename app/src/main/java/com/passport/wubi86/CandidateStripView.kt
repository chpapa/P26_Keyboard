package com.passport.wubi86

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView

class CandidateStripView(context: Context, darkMode: Boolean) : LinearLayout(context) {
    private val density = resources.displayMetrics.density
    private var palette = if (darkMode) Palette.DARK else Palette.LIGHT
    private val modeView = textView(44, bold = true)
    private val previousButton = navButton("‹")
    private val content = LinearLayout(context).apply {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }
    private val scroll = HorizontalScrollView(context).apply {
        isHorizontalScrollBarEnabled = false
        addView(content, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT))
    }
    private val nextButton = navButton("›")
    private val pager = CandidatePager()
    private val candidateWidthProbe = candidateTextView()
    private val bufferView = TextView(context).apply {
        layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT)
        textSize = 18f
        setTypeface(typeface, Typeface.BOLD)
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(8), 0, dp(8), 0)
        setSingleLine(true)
    }
    private var candidates: List<WubiCandidate> = emptyList()
    private var buffer = ""
    private var fnHint: String? = null
    private var xHint = false
    private var xHintText = ""
    private var numbered = false
    private var onCandidate: (Int) -> Unit = {}

    val currentPageFirst: String? get() = pager.currentFirst

    fun indexOnPage(position: Int): Int? = pager.indexOnPage(position)

    fun showNextPage() {
        pager.nextOrFirst()
        renderPage()
    }

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = dp(48)
        applyPalette()
        addView(modeView, LayoutParams(dp(44), LayoutParams.MATCH_PARENT))
        addView(previousButton, LayoutParams(dp(40), LayoutParams.MATCH_PARENT))
        addView(scroll, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
        addView(nextButton, LayoutParams(dp(40), LayoutParams.MATCH_PARENT))
        previousButton.setOnClickListener { if (pager.previous()) renderPage() }
        nextButton.setOnClickListener { if (pager.next()) renderPage() }
        scroll.addOnLayoutChangeListener { _, left, _, right, _, oldLeft, _, oldRight, _ ->
            if (right - left != oldRight - oldLeft) post { paginateAndRender() }
        }
        renderPage()
    }

    /** The listener receives the index of the picked candidate in the list last given to [update]. */
    fun setCandidateListener(listener: (Int) -> Unit) { onCandidate = listener }

    fun setDarkMode(dark: Boolean) {
        val newPalette = if (dark) Palette.DARK else Palette.LIGHT
        if (newPalette == palette) return
        palette = newPalette
        applyPalette()
        renderPage()
    }

    private fun applyPalette() {
        background = GradientDrawable().apply {
            setColor(palette.surface)
            setStroke(dp(1), palette.border)
        }
        modeView.setTextColor(palette.label)
        previousButton.setTextColor(palette.text)
        nextButton.setTextColor(palette.text)
        bufferView.setTextColor(palette.accent)
    }

    fun setInputMethodPicker(openPicker: (() -> Unit)?) {
        modeView.setOnClickListener(openPicker?.let { action -> View.OnClickListener { action() } })
        modeView.isClickable = openPicker != null
        modeView.isFocusable = openPicker != null
        updateModeDescription()
    }

    fun update(state: StripState) {
        modeView.text = state.modeLabel
        updateModeDescription()
        if (buffer == state.buffer && candidates == state.candidates && numbered == state.numbered) return
        buffer = state.buffer
        bufferView.text = buffer
        candidates = state.candidates
        numbered = state.numbered
        paginateAndRender()
    }

    private fun updateModeDescription() {
        modeView.contentDescription = if (modeView.isClickable) {
            context.getString(R.string.mode_open_input_method_picker, modeView.text)
        } else null
    }

    fun showFnHint(text: String?) {
        fnHint = text
        renderPage()
    }

    /** The text shown while the X layer is active, in the language of the input profile. */
    fun setXHintText(text: String) { xHintText = text }

    fun showXHint(show: Boolean) {
        xHint = show
        renderPage()
    }

    private fun paginateAndRender() {
        val viewportWidth = scroll.width - scroll.paddingLeft - scroll.paddingRight
        if (viewportWidth <= 0) return
        val bufferWidth = if (buffer.isEmpty()) 0 else measureWrapContentWidth(bufferView)
        pager.repaginate(candidates, viewportWidth - bufferWidth) { candidate ->
            candidateWidthProbe.text = candidateLabel(candidate, if (numbered) 1 else null)
            measureWrapContentWidth(candidateWidthProbe)
        }
        renderPage()
    }

    private fun measureWrapContentWidth(view: TextView): Int {
        val unconstrained = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        view.measure(unconstrained, unconstrained)
        return view.measuredWidth
    }

    private fun renderPage() {
        content.removeAllViews()
        val hintText = fnHint ?: xHintText.takeIf { xHint }
        if (hintText != null) {
            content.addView(TextView(context).apply {
                text = hintText
                textSize = 13f
                setTextColor(palette.hint)
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(8), 0, dp(8), 0)
                setSingleLine(true)
            })
        } else {
            if (buffer.isNotEmpty()) {
                content.addView(bufferView)
            }
            pager.currentItems.forEachIndexed { position, candidate ->
                val index = pager.indexOnPage(position) ?: return@forEachIndexed
                content.addView(candidateTextView().apply {
                    text = candidateLabel(candidate, (position + 1).takeIf { numbered && it <= 9 })
                    setOnClickListener { onCandidate(index) }
                })
            }
        }
        previousButton.isEnabled = hintText == null && pager.canPrevious
        nextButton.isEnabled = hintText == null && pager.canNext
        previousButton.alpha = if (previousButton.isEnabled) 1f else 0.22f
        nextButton.alpha = if (nextButton.isEnabled) 1f else 0.22f
        scroll.scrollTo(0, 0)
    }

    private fun candidateTextView() = TextView(context).apply {
        layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT)
        textSize = 19f
        setTextColor(palette.text)
        gravity = Gravity.CENTER
        setPadding(dp(4), 0, dp(4), 0)
        maxLines = 1
    }

    /** [number] is the 1–9 selection label drawn before the text, or null for none. */
    private fun candidateLabel(candidate: WubiCandidate, number: Int? = null): CharSequence {
        val nextKey = candidate.nextKey
        if (nextKey == null && number == null) return candidate.text
        val prefix = number?.let { "$it " }.orEmpty()
        val suffix = nextKey?.let { " $it" }.orEmpty()
        return SpannableString(prefix + candidate.text + suffix).apply {
            fun small(start: Int, end: Int) {
                setSpan(RelativeSizeSpan(0.6f), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                setSpan(ForegroundColorSpan(palette.accent), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            if (number != null) small(0, prefix.length - 1)
            if (nextKey != null) small(length - 1, length)
        }
    }

    private fun textView(widthDp: Int, bold: Boolean = false) = TextView(context).apply {
        gravity = Gravity.CENTER
        textSize = 15f
        if (bold) setTypeface(typeface, Typeface.BOLD)
        minimumWidth = dp(widthDp)
    }

    private fun navButton(label: String) = Button(context).apply {
        text = label
        textSize = 22f
        minWidth = 0
        minimumWidth = 0
        minHeight = 0
        minimumHeight = 0
        setPadding(0, 0, 0, 0)
        background = null
    }

    private fun dp(value: Int): Int = (value * density + 0.5f).toInt()

    private enum class Palette(
        val surface: Int,
        val border: Int,
        val text: Int,
        val label: Int,
        val hint: Int,
        val accent: Int,
    ) {
        LIGHT(0xFFFAFAFA.toInt(), 0xFFCFD8DC.toInt(), 0xFF000000.toInt(),
            0xFF263238.toInt(), 0xFF444444.toInt(), 0xFF1967D2.toInt()),
        DARK(0xFF202327.toInt(), 0xFF454A52.toInt(), 0xFFF4F6F8.toInt(),
            0xFFE1E5E9.toInt(), 0xFFBEC7D0.toInt(), 0xFF91C1FF.toInt()),
    }
}
