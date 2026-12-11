package com.passport.wubi86

import android.view.KeyEvent
import com.passport.quickcore.Candidate
import com.passport.quickcore.CompositionEngine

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
    private var leftContext: String? = null
    private val cursor = OwnCursor()

    val composing: Boolean get() = raw.isNotEmpty()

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
        val typed = if (uppercase) char.uppercaseChar() else char.lowercaseChar()
        if (!policy.compose) {
            commitDirect(typed.toString())
            return
        }
        if (raw.isEmpty()) leftContext = editor.textBeforeCursor(CONTEXT_LENGTH)
        setRaw(raw + typed)
    }

    fun space() {
        undo = null
        if (raw.isEmpty()) commitDirect(" ") else commitRaw(suffix = " ")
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
            if (editor.undoCommit(last.committed, raw, restored)) {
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
        if (raw.isNotEmpty()) commitRaw()
        commitDirect(text)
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
        if (!editor.commitReplacingComposition(picked.text, remainder)) return
        cursor.replaced(removed = raw.length, steps = listOf(picked.text.length, picked.text.length + remainder.length))
        if (learning) engine()?.onPicked(raw, picked, leftContext)
        undo = Undo(picked.text, consumed, leftContext)
        leftContext = (leftContext.orEmpty() + picked.text).takeLast(CONTEXT_LENGTH)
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
        editor.setComposing(next)
        cursor.replaced(removed = raw.length, steps = listOf(next.length))
        raw = next
        decode()
    }

    private fun commitRaw(suffix: String = "") {
        val text = raw + suffix
        editor.commitReplacingComposition(text, "")
        cursor.replaced(removed = raw.length, steps = listOf(text.length))
        if (learning) engine()?.onRawCommitted(raw)
        clear()
    }

    private fun commitDirect(text: String) {
        editor.commit(text)
        cursor.replaced(removed = 0, steps = listOf(text.length))
    }

    private fun clear() {
        raw = ""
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
        private const val CONTEXT_LENGTH = 8
        private const val REMEMBERED = 24
        private val PICK_KEYS = listOf(
            KeyEvent.KEYCODE_Q, KeyEvent.KEYCODE_W, KeyEvent.KEYCODE_E, KeyEvent.KEYCODE_R, KeyEvent.KEYCODE_T,
            KeyEvent.KEYCODE_Y, KeyEvent.KEYCODE_U, KeyEvent.KEYCODE_I, KeyEvent.KEYCODE_O,
        )
    }
}
