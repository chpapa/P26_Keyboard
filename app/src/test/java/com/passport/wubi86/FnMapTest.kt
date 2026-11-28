package com.passport.wubi86

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FnMapTest {
    @Test
    fun frozenMappingMatchesHandoff() {
        val rows = listOf(
            KeyEvent.KEYCODE_Q to '1', KeyEvent.KEYCODE_W to '2', KeyEvent.KEYCODE_E to '3',
            KeyEvent.KEYCODE_R to '4', KeyEvent.KEYCODE_T to '5', KeyEvent.KEYCODE_Y to '6',
            KeyEvent.KEYCODE_U to '7', KeyEvent.KEYCODE_I to '8', KeyEvent.KEYCODE_O to '9',
            KeyEvent.KEYCODE_P to '0',
            KeyEvent.KEYCODE_A to '@', KeyEvent.KEYCODE_S to '#', KeyEvent.KEYCODE_D to '$',
            KeyEvent.KEYCODE_F to '%', KeyEvent.KEYCODE_G to '=', KeyEvent.KEYCODE_H to ':',
            KeyEvent.KEYCODE_J to ';', KeyEvent.KEYCODE_K to '\'', KeyEvent.KEYCODE_L to '"',
            KeyEvent.KEYCODE_X to '(', KeyEvent.KEYCODE_C to ')', KeyEvent.KEYCODE_V to '?',
            KeyEvent.KEYCODE_B to '!', KeyEvent.KEYCODE_N to ',', KeyEvent.KEYCODE_M to '.',
        )
        assertEquals(rows.map { (key, char) -> key to char.toString() }.toMap(), FnMap.characters)
    }

    @Test
    fun customOutputsAllowUnicodeAndRejectBlankMultilineOrOverlongText() {
        assertTrue(FnMap.isValidOutput("→"))
        assertTrue(FnMap.isValidOutput("👩‍💻"))
        assertTrue(FnMap.isValidOutput("🙂".repeat(16)))
        assertFalse(FnMap.isValidOutput(" "))
        assertFalse(FnMap.isValidOutput("a\nb"))
        assertFalse(FnMap.isValidOutput("a\u2028b"))
        assertFalse(FnMap.isValidOutput("🙂".repeat(17)))
    }

    @Test
    fun xLayerMappingMatchesSpecification() {
        assertEquals(
            mapOf(
                KeyEvent.KEYCODE_A to XFnAction.SELECT_ALL,
                KeyEvent.KEYCODE_C to XFnAction.COPY,
                KeyEvent.KEYCODE_V to XFnAction.PASTE,
                KeyEvent.KEYCODE_J to XFnAction.LEFT,
                KeyEvent.KEYCODE_L to XFnAction.RIGHT,
                KeyEvent.KEYCODE_K to XFnAction.DOWN,
                KeyEvent.KEYCODE_I to XFnAction.UP,
            ),
            XFnMap.actions,
        )
    }
}
