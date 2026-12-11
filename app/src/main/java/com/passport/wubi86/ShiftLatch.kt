package com.passport.wubi86

/**
 * The on-screen Shift key: one tap makes the next letter a capital, a second tap within
 * [DOUBLE_TAP_MS] locks capitals until Shift is tapped again.
 */
class ShiftLatch {
    enum class State { OFF, ONCE, LOCK }

    var state: State = State.OFF
        private set
    private var armedAt = 0L

    /** True while the next letter must be a capital. */
    val active: Boolean get() = state != State.OFF

    fun tap(timeMs: Long) {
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
        val shifted = active
        if (state == State.ONCE) state = State.OFF
        return shifted
    }

    /** The field is left: a one-shot Shift is dropped, a lock stays. */
    fun clearOneShot() {
        if (state == State.ONCE) state = State.OFF
    }

    companion object {
        const val DOUBLE_TAP_MS = 300L
    }
}
