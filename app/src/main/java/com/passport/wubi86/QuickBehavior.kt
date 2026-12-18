package com.passport.wubi86

import android.view.KeyEvent
import com.passport.quickcore.Candidate
import com.passport.quickcore.CompositionEngine
import com.passport.quickcore.Segment
import com.passport.quickcore.TextPolicies

/**
 * Key rules of the Hong Kong 速成 profile: letters compose inline as typed, Space and Enter
 * commit them as they are, and Chinese is committed only by picking a candidate.
 */
internal class QuickBehavior(
    private val editor: EditorPort,
    private val preferences: SessionPreferences,
    private val engine: () -> CompositionEngine?,
    private val view: SessionView,
) {
    /** The last pick, kept only until the next action so Backspace can take it back. */
    private data class Undo(val committed: String, val consumedLetters: String, val leftContext: String?)

    /** The letters being composed, with the case they were typed in. */
    var raw: String = ""
        private set
    var candidates: List<Candidate> = emptyList()
        private set

    private var policy = FieldPolicy.DIRECT
    private var undo: Undo? = null

    /**
     * The letter shown on key-down whose key is still held: its index in [raw], valid only while
     * [raw] is still exactly [Held.raw]. Any other change to the letters (a pick, the composition
     * ending) leaves the letter as it is and ends this.
     */
    private data class Held(val index: Int, val raw: String)
    private var held: Held? = null
    private var leftContext: String? = null
    private val cursor = OwnCursor()

    val composing: Boolean get() = raw.isNotEmpty()

    /** True when letters are shown on key-down: this field composes inline. */
    val previewsLetters: Boolean get() = policy.compose

    fun onStartInput(policy: FieldPolicy, cursorPosition: Int?) {
        finish()
        this.policy = policy
        cursor.reset(cursorPosition)
    }

    /** Leaves the composing letters in the field as plain text and forgets the composition. */
    fun finish() {
        if (raw.isNotEmpty()) editor.finishComposing()
        clear()
        undo = null
    }

    /** The model finished loading or a setting that changes candidates was switched. */
    fun refreshCandidates() = decode()

    fun letter(char: Char, uppercase: Boolean) {
        undo = null
        held = null
        val typed = if (uppercase) char.uppercaseChar() else char.lowercaseChar()
        if (!policy.compose) {
            commitDirect(typed.toString())
            return
        }
        if (raw.isEmpty()) leftContext = editor.textBeforeCursor(CONTEXT_LENGTH)
        setRaw(raw + typed)
    }

    /** A letter key went down: the letter is shown at once, in lower case, and counts as the next action. */
    fun letterDown(char: Char) {
        letter(char, uppercase = false)
        if (policy.compose) held = Held(raw.lastIndex, raw)
    }

    /** The held letter reached the long-press time: it becomes a capital in place. */
    fun heldLetterLong() = setHeldCase(uppercase = true)

    /** The held letter's key was released, or another key went down: it gets its final case. */
    fun heldLetterSettled(uppercase: Boolean) {
        setHeldCase(uppercase)
        held = null
    }

    /** The held letter's key-up was cancelled: the letter is taken away again. */
    fun heldLetterCancelled() {
        val current = currentHeld() ?: return
        held = null
        setRaw(raw.removeRange(current.index, current.index + 1))
    }

    private fun currentHeld(): Held? = held?.takeIf { it.raw == raw }

    private fun setHeldCase(uppercase: Boolean) {
        val current = currentHeld() ?: return
        val letter = raw[current.index]
        val cased = if (uppercase) letter.uppercaseChar() else letter.lowercaseChar()
        if (cased == letter) return
        setRaw(raw.substring(0, current.index) + cased + raw.substring(current.index + 1))
        held = current.copy(raw = raw)
    }

    /**
     * Space picks the first candidate once [SPACE_PICKS_FROM] letters are composing; shorter runs
     * are mostly one Chinese character or a short English word, and are committed as typed. So
     * are letters whose first candidate is just the letters, or that have none. A pick of the
     * whole run that ends in English gets a space.
     */
    fun space() {
        undo = null
        val first = candidates.firstOrNull()
        when {
            raw.isEmpty() -> commitDirect(" ")
            raw.length < SPACE_PICKS_FROM || first == null || first.consumed == raw.length && first.text == raw ->
                commitRaw(suffix = " ")
            else -> {
                pick(0)
                val committed = undo?.committed
                if (raw.isEmpty() && committed != null && committed.last().let { it in 'a'..'z' || it in 'A'..'Z' }) {
                    undo = null
                    commitDirect(" ")
                }
            }
        }
    }

    fun enter() {
        undo = null
        if (raw.isEmpty()) {
            editor.normalEnter()
            cursor.unknown()
        } else {
            commitRaw()
        }
    }

    fun backspace() {
        val last = undo
        undo = null
        if (last != null) {
            val restored = last.consumedLetters + raw
            if (editor.undoCommit(last.committed, shown(raw, leftContext), shown(restored, last.leftContext))) {
                cursor.replaced(
                    removed = last.committed.length + raw.length,
                    steps = listOf(last.committed.length, 0, restored.length),
                )
                raw = restored
                leftContext = last.leftContext
                if (learning) engine()?.onUndo()
                decode()
                return
            }
        }
        if (raw.isNotEmpty()) {
            setRaw(raw.dropLast(1))
        } else {
            editor.normalBackspace()
            cursor.unknown()
        }
    }

    /** Z+Backspace: the previous page while candidates show, otherwise exactly [backspace]. */
    fun fnBackspace() {
        if (raw.isNotEmpty() && candidates.isNotEmpty()) view.showPreviousPage() else backspace()
    }

    /** Drops the letters composing, as if they were never typed. */
    fun discard() {
        if (raw.isEmpty()) return
        undo = null
        held = null
        setRaw("")
        leftContext = null
    }

    /** A Z-layer key: Q…O pick candidates 1–9 and P turns the page while composing. */
    fun fnCharacter(text: String, keyCode: Int) {
        if (raw.isNotEmpty() && candidates.isNotEmpty()) {
            val position = PICK_KEYS.indexOf(keyCode)
            if (position >= 0) {
                view.indexOnPage(position)?.let(::pick)
                return
            }
            if (keyCode == KeyEvent.KEYCODE_P) {
                view.showNextPage()
                return
            }
        }
        undo = null
        val default = text == FnMap.characters[keyCode]
        if (raw.isNotEmpty()) commitRaw()
        commitDirect(text, punctuation = default)
    }

    /**
     * A key of the button row or the symbol panel: the letters are committed as typed, then
     * [text] exactly as it is, never full-width and with no space added.
     */
    fun literal(text: String) {
        commitPending()
        editor.commit(text)
        cursor.replaced(removed = 0, steps = listOf(text.length))
    }

    /** Before Z+Space and Z+Enter: the letters stay as typed. */
    fun commitPending() {
        undo = null
        if (raw.isNotEmpty()) commitRaw()
    }

    fun newline() {
        commitPending()
        commitDirect("\n")
    }

    /** An edit the session did not make through this class, such as an X-layer command. */
    fun onForeignEdit() {
        undo = null
        cursor.unknown()
    }

    fun pick(index: Int) {
        val picked = candidates.getOrNull(index) ?: return
        val consumed = raw.take(picked.consumed)
        val remainder = raw.drop(picked.consumed)
        val text = pickedText(picked)
        val nextContext = (leftContext.orEmpty() + text).takeLast(CONTEXT_LENGTH)
        if (!editor.commitReplacingComposition(text, shown(remainder, nextContext))) return
        cursor.replaced(removed = raw.length, steps = listOf(text.length, text.length + remainder.length))
        if (learning) engine()?.onPicked(raw, picked, leftContext)
        undo = Undo(text, consumed, leftContext)
        leftContext = nextContext
        raw = remainder
        decode()
    }

    /**
     * The editor reported a selection. Our own edits arrive here too, sometimes late, so only a
     * cursor that is somewhere we did not put it ends the composition.
     */
    fun onSelectionChanged(selStart: Int, selEnd: Int, composingStart: Int, composingEnd: Int) {
        val collapsed = selStart == selEnd
        val hasRegion = composingStart in 0 until composingEnd
        if (raw.isNotEmpty() && hasRegion) {
            if (collapsed && selEnd == composingEnd) {
                // The cursor is at the end of the composing text, where we leave it.
                if (!cursor.isOwn(selEnd) && composingEnd - composingStart == raw.length) cursor.reset(selEnd)
                return
            }
        } else {
            if (collapsed && cursor.isOwn(selEnd)) return
            if (raw.isEmpty()) {
                undo = null
                cursor.reset(selEnd.takeIf { collapsed })
                return
            }
            // Without a known position, a report with no composing text may just be an old one.
            if (!cursor.known) return
        }
        editor.finishComposing()
        clear()
        undo = null
        cursor.reset(selEnd.takeIf { collapsed })
    }

    private val learning: Boolean get() = policy.learn && preferences.quickLearning

    private fun setRaw(next: String) {
        editor.setComposing(shown(next, leftContext))
        cursor.replaced(removed = raw.length, steps = listOf(next.length))
        raw = next
        decode()
    }

    private fun commitRaw(suffix: String = "") {
        var word = raw
        if (autoCapitalise) word = TextPolicies.capitalise(word, leftContext)
        if (preferences.quickAutoSpace) word = TextPolicies.spaced(word, leftContext)
        val text = word + suffix
        editor.commitReplacingComposition(text, "")
        cursor.replaced(removed = raw.length, steps = listOf(text.length))
        if (learning) engine()?.onRawCommitted(raw)
        clear()
    }

    /** Commits [text] with nothing composing. [punctuation]: a Z-layer default that may turn full-width. */
    private fun commitDirect(text: String, punctuation: Boolean = false) {
        var output = text
        val fullWidth = punctuation && preferences.quickFullwidthPunctuation
        val autoSpace = preferences.quickAutoSpace && policy.compose && text.isNotBlank()
        if (fullWidth || autoSpace) {
            val before = editor.textBeforeCursor(2)
            if (fullWidth) output = TextPolicies.fullWidth(output, before)
            if (autoSpace) output = TextPolicies.spaced(output, before)
        }
        editor.commit(output)
        cursor.replaced(removed = 0, steps = listOf(output.length))
    }

    private val autoCapitalise: Boolean
        get() = preferences.englishAutoCapitalize && editor.allowsEnglishTextFeatures(automatic = true)

    /**
     * The composing [letters] as the field shows them: with the capital that committing them as
     * typed would give, so it appears as the letter is typed. Candidates are still decoded from
     * the letters as typed, since a typed capital can only be read as English.
     */
    private fun shown(letters: String, context: String?): String =
        if (autoCapitalise) TextPolicies.capitalise(letters, context) else letters

    /** The text to commit for [picked], after the optional capital and spaces. */
    private fun pickedText(picked: Candidate): String {
        val parts = picked.segments.map { it.text }
        val described = parts.isNotEmpty() && parts.joinToString("") == picked.text
        var text = picked.text
        if (described) {
            val first = picked.segments.first()
            val head = if (autoCapitalise && first.lang == Segment.Lang.EN) {
                TextPolicies.capitalise(first.text, leftContext)
            } else first.text
            val cased = listOf(head) + parts.drop(1)
            text = if (preferences.quickAutoSpace) TextPolicies.joinSpaced(cased) else cased.joinToString("")
        }
        return if (preferences.quickAutoSpace) TextPolicies.spaced(text, leftContext) else text
    }

    private fun clear() {
        raw = ""
        held = null
        candidates = emptyList()
        leftContext = null
    }

    private fun decode() {
        val current = raw
        candidates = if (current.isEmpty()) emptyList() else {
            engine()?.candidates(current, leftContext).orEmpty().filter { it.consumed in 1..current.length }
        }
    }

    /**
     * Where the cursor should be after our own edits. Selection reports come back from the app
     * with a delay but in order, so the positions of recent edits are remembered and a report is
     * ours when it matches one that has not been passed yet.
     */
    private class OwnCursor {
        private var position: Int? = null
        private val recent = ArrayList<Int>()

        /** Index in [recent] of the newest position a report has matched. */
        private var acknowledged = 0

        val known: Boolean get() = position != null

        fun reset(to: Int?) {
            recent.clear()
            acknowledged = 0
            position = to?.takeIf { it >= 0 }
            position?.let(recent::add)
        }

        fun unknown() = reset(null)

        fun isOwn(reported: Int): Boolean {
            for (index in acknowledged until recent.size) {
                if (recent[index] == reported) {
                    acknowledged = index
                    return true
                }
            }
            return false
        }

        /**
         * We removed [removed] characters before the cursor and then the cursor stood, in turn,
         * at each of [steps] characters after that point.
         */
        fun replaced(removed: Int, steps: List<Int>) {
            val base = (position ?: return) - removed
            if (base < 0) return unknown()
            steps.forEach { recent.add(base + it) }
            while (recent.size > REMEMBERED) {
                recent.removeAt(0)
                acknowledged = (acknowledged - 1).coerceAtLeast(0)
            }
            position = base + steps.last()
        }
    }

    companion object {
        private const val CONTEXT_LENGTH = 16
        /** Fewest composing letters for which Space picks the first candidate. */
        private const val SPACE_PICKS_FROM = 4
        private const val REMEMBERED = 24
        private val PICK_KEYS = listOf(
            KeyEvent.KEYCODE_Q, KeyEvent.KEYCODE_W, KeyEvent.KEYCODE_E, KeyEvent.KEYCODE_R, KeyEvent.KEYCODE_T,
            KeyEvent.KEYCODE_Y, KeyEvent.KEYCODE_U, KeyEvent.KEYCODE_I, KeyEvent.KEYCODE_O,
        )
    }
}
