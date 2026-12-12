package com.passport.wubi86

/**
 * The on-screen Shift key: one tap makes the next letter a capital, a second tap within
 * [DOUBLE_TAP_MS] locks capitals until Shift is tapped again. A one-shot Shift that selected text
 * stays for more selecting, but the next letter is not made a capital: it is typed over the selection.
 */
class ShiftLatch {
    enum class State { OFF, ONCE, LOCK }

    var state: State = State.OFF
        private set
    private var armedAt = 0L
    private var selected = false

    /** True while the next letter must be a capital. */
    val active: Boolean get() = state != State.OFF

    fun tap(timeMs: Long) {
        selected = false
        state = when (state) {
            State.OFF -> {
                armedAt = timeMs
                State.ONCE
            }
            State.ONCE -> if (timeMs - armedAt in 0..DOUBLE_TAP_MS) State.LOCK else State.OFF
            State.LOCK -> State.OFF
        }
    }

    /** A letter is being typed. Returns true if it must be a capital; a one-shot Shift is then used up. */
    fun consume(): Boolean {
        val shifted = state == State.LOCK || state == State.ONCE && !selected
        if (state == State.ONCE) state = State.OFF
        selected = false
        return shifted
    }

    /** Shift + arrow selected text: a one-shot Shift then no longer makes the next letter a capital. */
    fun usedForSelection() {
        if (state == State.ONCE) selected = true
    }

    /** The field is left: a one-shot Shift is dropped, a lock stays. */
    fun clearOneShot() {
        if (state == State.ONCE) state = State.OFF
        selected = false
    }

    companion object {
        const val DOUBLE_TAP_MS = 300L
    }
}
