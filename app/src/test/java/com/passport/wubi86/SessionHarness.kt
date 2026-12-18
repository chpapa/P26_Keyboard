package com.passport.wubi86

import android.text.InputType
import android.view.KeyEvent
import com.passport.quickcore.Candidate
import com.passport.quickcore.CompositionEngine

/**
 * A text field for tests: a string, a selection and a composing region. It follows what [EditorBridge] does to a
 * real editor closely enough to pin key semantics without a device.
 */
class FakeEditor(
    var inputType: Int = InputType.TYPE_CLASS_TEXT,
    /** True for a field with an editor action (search, send): Enter performs it. */
    var hasEditorAction: Boolean = false,
    /** False imitates editors that do not report absolute offsets (before Android 12). */
    var reportsOffsets: Boolean = true,
) : EditorPort {
    var text: String = ""
        private set
    var selectionStart: Int = 0
        private set
    var selectionEnd: Int = 0
        private set

    /** Start and end of the composing text, or -1 and -1 when there is none. */
    var composingStart: Int = -1
        private set
    var composingEnd: Int = -1
        private set

    /** Editor actions and edit commands, in order. */
    val events = mutableListOf<String>()

    /**
     * The text with `|` at the cursor, or `[` `]` around a selection, and `{` `}` around the
     * composing text.
     */
    val display: String
        get() {
            val marks = mutableListOf<Pair<Int, String>>()
            if (composingStart >= 0) {
                marks += composingStart to "{"
                marks += composingEnd to "}"
            }
            if (selectionStart == selectionEnd) {
                marks += selectionEnd to "|"
            } else {
                marks += selectionStart to "["
                marks += selectionEnd to "]"
            }
            val result = StringBuilder(text)
            // Insert from the back so earlier positions stay valid; "}" goes before "|" at one place.
            marks.withIndex().sortedWith(compareBy({ -it.value.first }, { -it.index })).forEach {
                result.insert(it.value.first, it.value.second)
            }
            return result.toString()
        }

    fun setText(value: String, cursor: Int = value.length) {
        text = value
        composingStart = -1
        composingEnd = -1
        select(cursor, cursor)
    }

    /** The fixed end of the selection; Shift + arrow moves the other end. */
    private var anchor = 0

    fun select(start: Int, end: Int) {
        selectionStart = start
        selectionEnd = end
        anchor = start
    }

    private fun replace(start: Int, end: Int, replacement: String) {
        text = text.substring(0, start) + replacement + text.substring(end)
        select(start + replacement.length, start + replacement.length)
    }

    override fun commit(text: String): Boolean {
        if (composingStart >= 0) replace(composingStart, composingEnd, text)
        else replace(selectionStart, selectionEnd, text)
        composingStart = -1
        composingEnd = -1
        return true
    }

    override fun setComposing(text: String): Boolean {
        val start = if (composingStart >= 0) composingStart else selectionStart
        replace(start, if (composingStart >= 0) composingEnd else selectionEnd, text)
        composingStart = if (text.isEmpty()) -1 else start
        composingEnd = if (text.isEmpty()) -1 else start + text.length
        return true
    }

    override fun finishComposing(): Boolean {
        composingStart = -1
        composingEnd = -1
        return true
    }

    override fun commitReplacingComposition(text: String, newComposing: String): Boolean {
        commit(text)
        if (newComposing.isNotEmpty()) setComposing(newComposing)
        return true
    }

    override fun undoCommit(committed: String, remainder: String, restore: String): Boolean {
        val expected = committed + remainder
        if (selectionStart != selectionEnd || textBeforeCursor(expected.length) != expected) return false
        if (remainder.isNotEmpty()) setComposing("") else finishComposing()
        replace(selectionEnd - committed.length, selectionEnd, "")
        return setComposing(restore)
    }

    override fun textBeforeCursor(length: Int): String? =
        text.substring((selectionEnd - length).coerceAtLeast(0), selectionEnd)

    override fun allowsEnglishTextFeatures(automatic: Boolean): Boolean =
        EditorBridge.allowsEnglishTextFeatures(inputType, automatic)

    override fun englishCursor(): EnglishCursor? {
        if (selectionStart != selectionEnd) return null
        val before = text.substring((selectionEnd - EnglishWord.READ_LENGTH).coerceAtLeast(0), selectionEnd)
        return EnglishCursor(before, text.getOrNull(selectionEnd), selectionEnd.takeIf { reportsOffsets })
    }

    override fun replaceEnglishWord(expected: EnglishWord, suggestion: String, addSpace: Boolean): Boolean {
        val cursor = englishCursor() ?: return false
        if (cursor.word != expected) return false
        val replacement = if (addSpace && expected.atTextEnd) "$suggestion " else suggestion
        replace(selectionEnd - expected.text.length, selectionEnd, replacement)
        return true
    }

    override fun replaceSpaceWithPeriod(expected: EnglishCursor): Boolean {
        if (!expected.before.endsWith(' ') || englishCursor() != expected) return false
        replace(selectionEnd - 1, selectionEnd, ". ")
        return true
    }

    override fun literalNewline(): Boolean = commit("\n")

    override fun normalEnter(): Boolean {
        if (hasEditorAction) events += "action" else commit("\n")
        return true
    }

    override fun normalBackspace(): Boolean {
        when {
            selectionStart != selectionEnd -> replace(selectionStart, selectionEnd, "")
            selectionEnd > 0 -> replace(selectionEnd - 1, selectionEnd, "")
        }
        return true
    }

    override fun performXCommand(command: XFnAction): Boolean {
        events += command.name
        when (command) {
            XFnAction.SELECT_ALL -> select(0, text.length)
            XFnAction.LEFT -> (selectionStart - 1).coerceAtLeast(0).let { select(it, it) }
            XFnAction.RIGHT -> (selectionEnd + 1).coerceAtMost(text.length).let { select(it, it) }
            else -> Unit
        }
        return true
    }

    override fun deleteWordBeforeCursor(): Boolean {
        events += "DELETE_WORD"
        if (selectionStart != selectionEnd) {
            replace(selectionStart, selectionEnd, "")
        } else {
            val before = text.substring((selectionEnd - WordDeletion.READ_LENGTH).coerceAtLeast(0), selectionEnd)
            replace(selectionEnd - WordDeletion.lengthBefore(before), selectionEnd, "")
        }
        return true
    }

    /** Left and right move by one character; up and down only leave a mark in [events], as on one line. */
    override fun moveCursor(keyCode: Int, select: Boolean): Boolean {
        val name = when (keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT -> "LEFT"
            KeyEvent.KEYCODE_DPAD_RIGHT -> "RIGHT"
            KeyEvent.KEYCODE_DPAD_UP -> "UP"
            else -> "DOWN"
        }
        events += if (select) "SHIFT+$name" else name
        if (!select && selectionStart != selectionEnd) {
            // As in a TextView: the first plain arrow drops the selection at its end on that side.
            val end = if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT || keyCode == KeyEvent.KEYCODE_DPAD_UP) selectionStart else selectionEnd
            select(end, end)
            return true
        }
        val focus = if (anchor == selectionStart) selectionEnd else selectionStart
        val moved = when (keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT -> (focus - 1).coerceAtLeast(0)
            KeyEvent.KEYCODE_DPAD_RIGHT -> (focus + 1).coerceAtMost(text.length)
            else -> focus
        }
        if (select) {
            selectionStart = minOf(anchor, moved)
            selectionEnd = maxOf(anchor, moved)
        } else {
            select(moved, moved)
        }
        return true
    }
}

class FakePreferences(override var profile: InputProfile = InputProfile.CHINESE) : SessionPreferences {
    override var deviceMode = DeviceMode.P26
    override var englishSuggestions = true
    override var englishSpaceAfterCandidate = false
    override var englishQuickPeriod = false
    override var englishAutoCapitalize = false
    override var englishNextWord = false
    override var englishAutoCorrect = false
    override var quickLearning = true
    override var surfaceGesture = SurfaceGesture.REDUCED
    override var surfaceSensitivity = SurfaceSensitivity.NORMAL
    override var quickAutoSpace = false
    override var quickFullwidthPunctuation = false
    var config = KeyInterpreter.Config()
    var zOutputs: Map<Int, String> = FnMap.characters

    override fun snapshot() = config
    override fun zCharacters() = zOutputs
}

class FakeDictionaries : SessionDictionaries {
    var wubi: ParsedDictionary = DictionaryParser.parse("")
    val language = mutableMapOf<DictionaryKind, ParsedDictionary>()

    override fun wubiCandidates(code: String): List<Candidate> = wubi.candidates(code)
    override fun languageDictionary(kind: DictionaryKind): ParsedDictionary? = language[kind]

    var quick: CompositionEngine? = null
    override fun quickEngine(): CompositionEngine? = quick
}

/**
 * The candidate row for tests. Like the real one, it only learns about new candidates when the
 * session renders, and it can sit on a later page.
 */
class FakeStrip : SessionView {
    var state = StripState("", "", emptyList())
        private set
    var fnHint: String? = null
        private set
    var xHint = false
        private set

    /** Index of the first candidate of the visible page. Reset when the candidates change. */
    var pageStart = 0

    /** How many candidates fit on one page. */
    var pageSize = 9

    override fun indexOnPage(position: Int): Int? =
        (pageStart + position).takeIf { position in 0 until pageSize && it in state.candidates.indices }

    override fun showNextPage() {
        pageStart = if (pageStart + pageSize < state.candidates.size) pageStart + pageSize else 0
    }

    override fun showPreviousPage() {
        val size = state.candidates.size
        pageStart = when {
            pageStart > 0 -> (pageStart - pageSize).coerceAtLeast(0)
            size == 0 -> 0
            else -> (size - 1) / pageSize * pageSize
        }
    }

    val texts: List<String> get() = state.candidates.map { it.text }

    override val currentPageFirst: String? get() = state.candidates.getOrNull(pageStart)?.text

    override fun update(state: StripState) {
        if (state.candidates != this.state.candidates) pageStart = 0
        this.state = state
    }

    override fun showFnHint(text: String?) { fnHint = text }
    override fun showXHint(visible: Boolean) { xHint = visible }

    var toolbar = ToolbarState()
        private set

    override fun updateToolbar(state: ToolbarState) { toolbar = state }
}

/** Builds a session over fakes and types on it. Time moves forward by itself. */
class SessionHarness(
    profile: InputProfile = InputProfile.CHINESE,
    val editor: FakeEditor = FakeEditor(),
    private val policy: FieldPolicy = FieldPolicy.TEXT,
    configure: SessionHarness.() -> Unit = {},
) {
    val preferences = FakePreferences(profile)
    val dictionaries = FakeDictionaries()
    val strip = FakeStrip()
    private val scheduled = mutableListOf<Pair<Long, () -> Unit>>()
    var now = 1_000L
        private set

    val session: InputSession

    init {
        configure()
        session = InputSession(
            editor, preferences, dictionaries,
            scheduler = { delayMs, task -> scheduled += (now + delayMs) to task },
            view = strip,
        )
        session.onStartInput(hasTextInput = true, policy = policy, cursor = editor.selectionEnd)
    }

    /** While true, selection reports are kept back, as when the app answers slower than the typing. */
    var holdReports = false
    private val heldReports = mutableListOf<() -> Unit>()

    /** Delivers the reports kept back, oldest first. */
    fun deliverReports() {
        holdReports = false
        heldReports.toList().also { heldReports.clear() }.forEach { it() }
    }

    /** Moves time forward and runs the delayed tasks that became due. */
    fun advance(ms: Long) {
        now += ms
        val due = scheduled.filter { it.first <= now }
        scheduled.removeAll(due)
        due.forEach { it.second() }
    }

    /** Runs [edit] and then reports a moved selection to the session, as the framework does. */
    private fun <T> reportingSelection(edit: () -> T): T {
        val start = editor.selectionStart
        val end = editor.selectionEnd
        val composing = editor.composingStart to editor.composingEnd
        return edit().also {
            if (start != editor.selectionStart || end != editor.selectionEnd ||
                composing != editor.composingStart to editor.composingEnd) {
                val newStart = editor.selectionStart
                val newEnd = editor.selectionEnd
                val composingStart = editor.composingStart
                val composingEnd = editor.composingEnd
                val report = { session.onSelectionChanged(start, end, newStart, newEnd, composingStart, composingEnd) }
                if (holdReports) heldReports += report else report()
            }
        }
    }

    fun down(keyCode: Int, shift: Boolean = false, unicodeChar: Int = 0, repeatCount: Int = 0): Boolean =
        reportingSelection {
            session.onKeyDown(KeyInput(keyCode, now, repeatCount = repeatCount, shift = shift, unicodeChar = unicodeChar))
        }

    fun up(keyCode: Int, downTime: Long = now, shift: Boolean = false): Boolean =
        reportingSelection { session.onKeyUp(KeyInput(keyCode, now, downTime, shift = shift)) }

    /** Presses and releases one key, held for [holdMs]. Returns true if the key-down was consumed. */
    fun tap(keyCode: Int, holdMs: Long = 40, shift: Boolean = false, unicodeChar: Int = 0): Boolean {
        val downTime = now
        val consumed = down(keyCode, shift, unicodeChar)
        advance(holdMs)
        up(keyCode, downTime, shift)
        advance(60)
        return consumed
    }

    /** Types lower-case letters one after another. */
    fun type(letters: String) = letters.forEach { tap(keyOf(it)) }

    /** Holds a letter past the long-press time. */
    fun longPress(letter: Char) = tap(keyOf(letter), holdMs = 600)

    fun space() = tap(KeyEvent.KEYCODE_SPACE)
    fun enter() = tap(KeyEvent.KEYCODE_ENTER)
    fun backspace() = tap(KeyEvent.KEYCODE_DEL)

    /** Holds Z, taps [keyCode], releases Z. */
    fun withZ(keyCode: Int) {
        val zDown = now
        down(KeyEvent.KEYCODE_Z)
        advance(30)
        tap(keyCode)
        up(KeyEvent.KEYCODE_Z, zDown)
        advance(60)
    }

    /** One arrow key from a slide on the keyboard surface. Returns true if it was swallowed. */
    fun surfaceKey(keyCode: Int): Boolean {
        val swallowed = reportingSelection { session.onKeyDown(KeyInput(keyCode, now, surface = true)) }
        advance(3)
        val upSwallowed = reportingSelection { session.onKeyUp(KeyInput(keyCode, now, downTime = now - 3, surface = true)) }
        check(swallowed == upSwallowed) { "key-up must be treated like its key-down" }
        return swallowed
    }

    fun pick(index: Int) = reportingSelection { session.onPick(index) }

    // ---- touches on the button row and the symbol panel ----

    /** A touch on Shift as the view reports it: press, release, then the tap. */
    fun shiftTap() {
        session.onShiftPress()
        session.onShiftRelease()
        session.onShiftTap(now)
    }

    /** Holds the on-screen Shift while [during] runs, then lifts it. */
    fun holdingShift(during: () -> Unit) {
        session.onShiftPress()
        during()
        session.onShiftRelease()
        session.onShiftTap(now)
    }
    fun punctuation(text: String) = reportingSelection { session.onToolbarText(text) }
    fun symbolsKey() = reportingSelection { session.onSymbolPanelToggle() }
    fun panelPage() = session.onSymbolPanelPage()
    fun panelTouch(keyCode: Int) = reportingSelection { session.onPanelKey(keyCode) }
    fun emojiKey() = session.onEmojiToggle()
    fun emoji(text: String) = reportingSelection { session.onEmoji(text) }

    /** Moves the cursor as a touch would, and reports it. */
    fun moveCursor(position: Int) = reportingSelection { editor.select(position, position) }

    companion object {
        fun keyOf(letter: Char): Int = KeyEvent.KEYCODE_A + (letter.lowercaseChar() - 'a')
    }
}
