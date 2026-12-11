package com.passport.wubi86

import android.view.KeyEvent

object KeyMapper {
    /**
     * True for an arrow key made by sliding on the keyboard surface. Recorded on the device: the
     * surface is its own input device, "touch_kbd", and sends DPAD_UP/DOWN/LEFT/RIGHT presses.
     */
    fun isSurfaceGesture(event: KeyEvent): Boolean =
        event.keyCode in KeyEvent.KEYCODE_DPAD_UP..KeyEvent.KEYCODE_DPAD_RIGHT &&
            event.device?.name == SURFACE_DEVICE_NAME

    private const val SURFACE_DEVICE_NAME = "touch_kbd"

    fun logicalKey(event: KeyEvent): Int {
        // Keep device-specific corrections here after recording Passport evidence.
        return event.keyCode
    }
}
