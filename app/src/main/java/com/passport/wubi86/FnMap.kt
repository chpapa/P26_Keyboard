package com.passport.wubi86

import android.view.KeyEvent

object FnMap {
    val characters: Map<Int, String> = mapOf(
        KeyEvent.KEYCODE_Q to "1", KeyEvent.KEYCODE_W to "2", KeyEvent.KEYCODE_E to "3",
        KeyEvent.KEYCODE_R to "4", KeyEvent.KEYCODE_T to "5", KeyEvent.KEYCODE_Y to "6",
        KeyEvent.KEYCODE_U to "7", KeyEvent.KEYCODE_I to "8", KeyEvent.KEYCODE_O to "9",
        KeyEvent.KEYCODE_P to "0",
        KeyEvent.KEYCODE_A to "@", KeyEvent.KEYCODE_S to "#", KeyEvent.KEYCODE_D to "$",
        KeyEvent.KEYCODE_F to "%", KeyEvent.KEYCODE_G to "=", KeyEvent.KEYCODE_H to ":",
        KeyEvent.KEYCODE_J to ";", KeyEvent.KEYCODE_K to "'", KeyEvent.KEYCODE_L to "\"",
        KeyEvent.KEYCODE_X to "(", KeyEvent.KEYCODE_C to ")", KeyEvent.KEYCODE_V to "?",
        KeyEvent.KEYCODE_B to "!", KeyEvent.KEYCODE_N to ",", KeyEvent.KEYCODE_M to ".",
    )

    const val MAX_OUTPUT_CODE_POINTS = 16

    fun keyLabel(keyCode: Int): Char = ('A'.code + keyCode - KeyEvent.KEYCODE_A).toChar()

    fun hint(outputs: Map<Int, String>): String = outputs.entries.joinToString(" ") { (key, output) ->
        val rowPadding = if (key == KeyEvent.KEYCODE_A || key == KeyEvent.KEYCODE_X) "  " else ""
        "$rowPadding${keyLabel(key)}$output"
    }

    fun isValidOutput(value: String): Boolean =
        value.isNotBlank() && value.codePointCount(0, value.length) <= MAX_OUTPUT_CODE_POINTS &&
            value.none { it.isISOControl() || it == '\u2028' || it == '\u2029' }
}

enum class XFnAction { SELECT_ALL, COPY, PASTE, LEFT, RIGHT, DOWN, UP }

object XFnMap {
    val actions: Map<Int, XFnAction> = mapOf(
        KeyEvent.KEYCODE_A to XFnAction.SELECT_ALL,
        KeyEvent.KEYCODE_C to XFnAction.COPY,
        KeyEvent.KEYCODE_V to XFnAction.PASTE,
        KeyEvent.KEYCODE_J to XFnAction.LEFT,
        KeyEvent.KEYCODE_L to XFnAction.RIGHT,
        KeyEvent.KEYCODE_K to XFnAction.DOWN,
        KeyEvent.KEYCODE_I to XFnAction.UP,
    )

    const val HINT = "X层   A全选 C复制 V粘贴   J← I↑ K↓ L→"
}
