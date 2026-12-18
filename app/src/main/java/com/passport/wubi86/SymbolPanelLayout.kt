package com.passport.wubi86

import android.view.KeyEvent

/**
 * The on-screen symbol panel: two symbol pages and a letter page, laid out like the hardware
 * letter rows. A hardware letter types the symbol shown on its key while the panel is open.
 *
 * The letter page is a plain English keyboard for when the hardware keys stop typing: it types
 * a–z (capitals with the on-screen Shift) and puts Backspace and Enter where Space is, so a
 * password can be typed and sent from the lock screen.
 */
object SymbolPanelLayout {
    const val PAGE_COUNT = 3
    const val LETTER_PAGE = 2

    /** The Titan's keys do not stop typing as the P26's do, so it has no letter page. */
    fun pageCount(mode: DeviceMode): Int = if (mode == DeviceMode.TITAN) LETTER_PAGE else PAGE_COUNT

    /** One cell of the panel. [keyCode] is the hardware key it mirrors; [columns] is its width. */
    data class Cell(val keyCode: Int, val columns: Int = 1) {
        val isSpace: Boolean get() = keyCode == KeyEvent.KEYCODE_SPACE
    }

    private const val ROW_1 = "QWERTYUIOP"
    private const val ROW_2 = "ASDFGHJKL"
    private const val ROW_3_LEFT = "ZXCV"
    private const val ROW_3_RIGHT = "BNM"

    /** The three rows, top to bottom. Rows 2 and 3 leave the last column to the page toggle. */
    val rows: List<List<Cell>> = listOf(
        ROW_1.map { Cell(keyOf(it)) },
        ROW_2.map { Cell(keyOf(it)) },
        ROW_3_LEFT.map { Cell(keyOf(it)) } + Cell(KeyEvent.KEYCODE_SPACE, columns = 2) + ROW_3_RIGHT.map { Cell(keyOf(it)) },
    )

    const val COLUMNS = 10

    private val pages: List<Map<Int, String>> = listOf(
        page(
            "Q0", "W1", "E2", "R3", "T(", "Y)", "U_", "I-", "O+", "P=",
            "A#", "S4", "D5", "F6", "G/", "H:", "J;", "K'", "L\"",
            "Z*", "X7", "C8", "V9", "B@", "N&", "M$",
        ),
        page(
            "Q~", "W`", "E[", "R]", "T{", "Y}", "U<", "I>", "O^", "P%",
            "A_", "S÷", "D±", "F•", "G\\", "H|", "J¤", "K«", "L»",
            "Z¥", "X€", "C£", "V$", "B¡", "N¿", "M.",
        ),
        ('A'..'Z').associate { keyOf(it) to it.lowercase() },
    )

    /**
     * The keys that take the place of Space on the letter page, each one column wide, in order.
     * They are not on the other pages.
     */
    val letterPageSpaceKeys: List<Int> = listOf(KeyEvent.KEYCODE_DEL, KeyEvent.KEYCODE_ENTER)

    /** The symbol of the hardware letter [keyCode] on [page] (from 0), or null for any other key. */
    fun symbol(page: Int, keyCode: Int): String? = pages.getOrNull(page)?.get(keyCode)

    /** Every letter key of [page] with its symbol. */
    fun symbols(page: Int): Map<Int, String> = pages.getOrNull(page).orEmpty()

    fun keyLabel(keyCode: Int): Char = ('A'.code + keyCode - KeyEvent.KEYCODE_A).toChar()

    private fun keyOf(letter: Char): Int = KeyEvent.KEYCODE_A + (letter - 'A')

    private fun page(vararg entries: String): Map<Int, String> =
        entries.associate { keyOf(it[0]) to it.substring(1) }
}
