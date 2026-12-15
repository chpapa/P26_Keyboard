package com.passport.wubi86

/** What to do with a slide on the touch-sensitive keyboard surface, which the P26 sends as arrow keys. */
enum class SurfaceGesture {
    /** Every arrow key from the surface goes to the app, as the device intends. */
    DEVICE,
    /** A graze does nothing; a deliberate slide still moves the cursor. */
    REDUCED,
    /** The surface never moves the cursor. */
    OFF,
}

/**
 * How readily [SurfaceGesture.REDUCED] lets a slide through: an arrow counts only [quietMs] or more
 * after a key was pressed or released, and a slide counts from its [confirmArrows]th arrow.
 */
enum class SurfaceSensitivity(val quietMs: Long, val confirmArrows: Int) {
    NORMAL(quietMs = 250, confirmArrows = 2),
    HIGH(quietMs = 150, confirmArrows = 2),
    /** A single arrow counts: a short slide works, and so does a graze outside the quiet time. */
    HIGHEST(quietMs = 100, confirmArrows = 1),
}

/** Part of a slide the gate let through: [steps] arrows of [keyCode]. [first] is true for the first part of a slide. */
data class SurfaceSlide(val keyCode: Int, val steps: Int, val first: Boolean)

/**
 * Groups the arrow keys from the keyboard surface into slides and decides which arrows count.
 *
 * A slide is a run of arrows in one direction with gaps of at most [RUN_GAP_MS]. On a P26
 * (2026-12-12) a slide sends 2–4 arrows, 17–125 ms apart; a brush while typing sends one.
 *
 * In [SurfaceGesture.REDUCED] an arrow does not count while a hardware key is held or within
 * [SurfaceSensitivity.quietMs] after one was pressed or released, because pressing a key brushes
 * the surface; such an arrow also starts the slide over. The first arrows of a slide are held back
 * until there are [SurfaceSensitivity.confirmArrows] of them, and all count then. So at the normal
 * sensitivity a lone arrow does nothing and a slide keeps its full length.
 */
class SurfaceGestureGate {
    private val heldKeys = HashSet<Int>()
    private var lastHardwareKeyTime = NEVER
    private var lastSurfaceTime = NEVER
    private var runKey = 0
    private var runLength = 0
    private var runStarted = false

    fun onHardwareKeyDown(keyCode: Int, eventTime: Long) {
        heldKeys += keyCode
        lastHardwareKeyTime = eventTime
    }

    fun onHardwareKeyUp(keyCode: Int, eventTime: Long) {
        heldKeys -= keyCode
        lastHardwareKeyTime = eventTime
    }

    /** An arrow key-down from the surface. Returns what of the slide counts now, or null for nothing. */
    fun onArrow(
        mode: SurfaceGesture,
        keyCode: Int,
        eventTime: Long,
        sensitivity: SurfaceSensitivity = SurfaceSensitivity.NORMAL,
    ): SurfaceSlide? {
        if (lastSurfaceTime == NEVER || eventTime - lastSurfaceTime > RUN_GAP_MS || keyCode != runKey) {
            runKey = keyCode
            runLength = 0
            runStarted = false
        }
        lastSurfaceTime = eventTime
        val steps = when (mode) {
            SurfaceGesture.OFF -> return null
            SurfaceGesture.DEVICE -> 1
            SurfaceGesture.REDUCED -> {
                if (heldKeys.isNotEmpty() ||
                    lastHardwareKeyTime != NEVER && eventTime - lastHardwareKeyTime < sensitivity.quietMs) {
                    runLength = 0
                    return null
                }
                runLength++
                when {
                    runLength < sensitivity.confirmArrows -> return null
                    runLength == sensitivity.confirmArrows -> runLength
                    else -> 1
                }
            }
        }
        val first = !runStarted
        runStarted = true
        return SurfaceSlide(keyCode, steps, first)
    }

    fun reset() {
        heldKeys.clear()
        runLength = 0
        runStarted = false
        lastHardwareKeyTime = NEVER
        lastSurfaceTime = NEVER
    }

    companion object {
        const val RUN_GAP_MS = 250L
        private const val NEVER = Long.MIN_VALUE
    }
}
