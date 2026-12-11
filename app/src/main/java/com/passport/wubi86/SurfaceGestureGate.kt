package com.passport.wubi86

/** What to do with a slide on the touch-sensitive keyboard surface, which the P26 sends as arrow keys. */
enum class SurfaceGesture {
    /** Every arrow key from the surface goes to the app, as the device intends. */
    DEVICE,
    /** A graze does nothing; a deliberate slide with nothing composing still moves the cursor. */
    REDUCED,
    /** The surface never moves the cursor. */
    OFF,
}

/**
 * Decides which arrow keys from the keyboard surface are swallowed. In [SurfaceGesture.REDUCED]:
 * - never while letters are composing;
 * - not while a hardware key is held or within [QUIET_MS] after one was pressed or released,
 *   because pressing a key brushes the surface;
 * - not the first [SKIPPED_PER_RUN] arrows of a slide, so a touch that is not a slide does nothing.
 */
class SurfaceGestureGate {
    private val heldKeys = HashSet<Int>()
    private var lastHardwareKeyTime = NEVER
    private var lastSurfaceTime = NEVER
    private var runLength = 0
    private val swallowedDowns = HashSet<Int>()

    fun onHardwareKeyDown(keyCode: Int, eventTime: Long) {
        heldKeys += keyCode
        lastHardwareKeyTime = eventTime
    }

    fun onHardwareKeyUp(keyCode: Int, eventTime: Long) {
        heldKeys -= keyCode
        lastHardwareKeyTime = eventTime
    }

    /** Returns true when this arrow key-down from the surface must not reach the app. */
    fun swallowDown(mode: SurfaceGesture, keyCode: Int, eventTime: Long, composing: Boolean): Boolean {
        if (lastSurfaceTime == NEVER || eventTime - lastSurfaceTime > RUN_GAP_MS) runLength = 0
        lastSurfaceTime = eventTime
        runLength++
        val swallow = when (mode) {
            SurfaceGesture.DEVICE -> false
            SurfaceGesture.OFF -> true
            SurfaceGesture.REDUCED -> composing || heldKeys.isNotEmpty() ||
                lastHardwareKeyTime != NEVER && eventTime - lastHardwareKeyTime < QUIET_MS ||
                runLength <= SKIPPED_PER_RUN
        }
        if (swallow) swallowedDowns += keyCode else swallowedDowns -= keyCode
        return swallow
    }

    /** Returns true when the matching key-down was swallowed, so the key-up must be too. */
    fun swallowUp(keyCode: Int): Boolean = swallowedDowns.remove(keyCode)

    fun reset() {
        heldKeys.clear()
        swallowedDowns.clear()
        runLength = 0
        lastHardwareKeyTime = NEVER
        lastSurfaceTime = NEVER
    }

    companion object {
        const val QUIET_MS = 400L
        const val RUN_GAP_MS = 250L
        const val SKIPPED_PER_RUN = 2
        private const val NEVER = Long.MIN_VALUE
    }
}
