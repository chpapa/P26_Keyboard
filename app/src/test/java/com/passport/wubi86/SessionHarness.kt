package com.passport.wubi86

import android.text.InputType
import android.view.KeyEvent
import com.passport.quickcore.Candidate

/**
 * A text field for tests: a string and a selection. It follows what [EditorBridge] does to a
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

    /** Editor actions and edit commands, in order. */
    val events = mutableListOf<String>()

    /** The text with `|` at the cursor, or `[` `]` around a selection. */
    val display: String
        get() = if (selectionStart == selectionEnd) {
            text.substring(0, selectionEnd) + "|" + text.substring(selectionEnd)
        } else {
            text.substring(0, selectionStart) + "[" + text.substring(selectionStart, selectionEnd) + "]" +
                text.substring(selectionEnd)
        }

    fun setText(value: String, cursor: Int = value.length) {
        text = value
        select(cursor, cursor)
    }

    fun select(start: Int, end: Int) {
        selectionStart = start
        selectionEnd = end
    }

    private fun replace(start: Int, end: Int, replacement: String) {
        text = text.substring(0, start) + replacement + text.substring(end)
        select(start + replacement.length, start + replacement.length)
    }

    override fun commit(text: String): Boolean {
        replace(selectionStart, selectionEnd, text)
        return true
    }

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
}

class FakePreferences(override var profile: InputProfile = InputProfile.CHINESE) : SessionPreferences {
    override var englishSuggestions = true
    override var englishSpaceAfterCandidate = false
    override var englishQuickPeriod = false
    override var englishAutoCapitalize = false
    override var englishNextWord = false
    override var englishAutoCorrect = false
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

    val texts: List<String> get() = state.candidates.map { it.text }

    override val currentPageFirst: String? get() = state.candidates.getOrNull(pageStart)?.text

    override fun update(state: StripState) {
        if (state.candidates != this.state.candidates) pageStart = 0
        this.state = state
    }

    override fun showFnHint(text: String?) { fnHint = text }
    override fun showXHint(visible: Boolean) { xHint = visible }
}

/** Builds a session over fakes and types on it. Time moves forward by itself. */
class SessionHarness(
    profile: InputProfile = InputProfile.CHINESE,
    val editor: FakeEditor = FakeEditor(),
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
        session.onStartInput(hasTextInput = true)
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
        return edit().also {
            if (start != editor.selectionStart || end != editor.selectionEnd) {
                session.onSelectionChanged(start, end, editor.selectionStart, editor.selectionEnd)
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

    fun pick(index: Int) = reportingSelection { session.onPick(index) }

    /** Moves the cursor as a touch would, and reports it. */
    fun moveCursor(position: Int) = reportingSelection { editor.select(position, position) }

    companion object {
        fun keyOf(letter: Char): Int = KeyEvent.KEYCODE_A + (letter.lowercaseChar() - 'a')
    }
}
