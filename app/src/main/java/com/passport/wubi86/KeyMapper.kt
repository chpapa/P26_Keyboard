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
        // The Titan 2 Elite's right Shift (scan 54) reaches Android as Ctrl.
        if (event.keyCode == KeyEvent.KEYCODE_CTRL_LEFT && event.scanCode == TITAN_RIGHT_SHIFT_SCAN &&
            event.device?.name == TITAN_KEYBOARD_NAME) return KeyEvent.KEYCODE_SHIFT_RIGHT
        // Its Fn key (scan 251) sends a vendor key code; the keyboard uses it as the emoji key.
        if (event.scanCode == TITAN_FN_SCAN && event.device?.name == TITAN_KEYBOARD_NAME) return KeyEvent.KEYCODE_PICTSYMBOLS
        return event.keyCode
    }

    private const val TITAN_KEYBOARD_NAME = "TitanKey"
    private const val TITAN_RIGHT_SHIFT_SCAN = 54
    private const val TITAN_FN_SCAN = 251
}
