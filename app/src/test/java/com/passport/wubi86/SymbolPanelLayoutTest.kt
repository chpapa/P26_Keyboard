package com.passport.wubi86

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SymbolPanelLayoutTest {
    private fun rowText(page: Int, letters: String) =
        letters.map { SymbolPanelLayout.symbol(page, SessionHarness.keyOf(it)) }.joinToString(" ")

    @Test
    fun pageOneFollowsTheHardwareRows() {
        assertEquals("0 1 2 3 ( ) _ - + =", rowText(0, "qwertyuiop"))
        assertEquals("# 4 5 6 / : ; ' \"", rowText(0, "asdfghjkl"))
        assertEquals("* 7 8 9 @ & $", rowText(0, "zxcvbnm"))
    }

    @Test
    fun pageTwoFollowsTheHardwareRows() {
        assertEquals("~ ` [ ] { } < > ^ %", rowText(1, "qwertyuiop"))
        assertEquals("_ ÷ ± • \\ | ¤ « »", rowText(1, "asdfghjkl"))
        assertEquals("¥ € £ $ ¡ ¿ .", rowText(1, "zxcvbnm"))
    }

    @Test
    fun theLetterPageIsAPlainEnglishKeyboard() {
        assertEquals("q w e r t y u i o p", rowText(SymbolPanelLayout.LETTER_PAGE, "qwertyuiop"))
        assertEquals("a s d f g h j k l", rowText(SymbolPanelLayout.LETTER_PAGE, "asdfghjkl"))
        assertEquals("z x c v b n m", rowText(SymbolPanelLayout.LETTER_PAGE, "zxcvbnm"))
    }

    @Test
    fun everyLetterHasOneSymbolOnEveryPage() {
        for (page in 0 until SymbolPanelLayout.PAGE_COUNT) {
            val symbols = SymbolPanelLayout.symbols(page)
            assertEquals((KeyEvent.KEYCODE_A..KeyEvent.KEYCODE_Z).toSet(), symbols.keys)
            assertTrue(symbols.values.all { it.codePointCount(0, it.length) == 1 })
        }
    }

    @Test
    fun otherKeysAndPagesHaveNoSymbol() {
        assertNull(SymbolPanelLayout.symbol(0, KeyEvent.KEYCODE_SPACE))
        assertNull(SymbolPanelLayout.symbol(0, KeyEvent.KEYCODE_DEL))
        assertNull(SymbolPanelLayout.symbol(SymbolPanelLayout.PAGE_COUNT, KeyEvent.KEYCODE_Q))
        assertNull(SymbolPanelLayout.symbol(-1, KeyEvent.KEYCODE_Q))
    }

    @Test
    fun rowsMirrorTheKeyboardWithSpaceBetweenVAndB() {
        val rows = SymbolPanelLayout.rows
        assertEquals(3, rows.size)
        assertEquals(SymbolPanelLayout.COLUMNS, rows[0].sumOf { it.columns })
        // Rows 2 and 3 leave the last column to the page toggle.
        assertEquals(SymbolPanelLayout.COLUMNS - 1, rows[1].sumOf { it.columns })
        assertEquals(SymbolPanelLayout.COLUMNS - 1, rows[2].sumOf { it.columns })
        val space = rows[2].single { it.isSpace }
        assertEquals(2, space.columns)
        assertEquals(KeyEvent.KEYCODE_V, rows[2][rows[2].indexOf(space) - 1].keyCode)
        assertEquals(KeyEvent.KEYCODE_B, rows[2][rows[2].indexOf(space) + 1].keyCode)
        val letters = rows.flatten().filterNot { it.isSpace }.map { it.keyCode }
        assertEquals((KeyEvent.KEYCODE_A..KeyEvent.KEYCODE_Z).toSet(), letters.toSet())
        assertEquals(26, letters.size)
    }
}
