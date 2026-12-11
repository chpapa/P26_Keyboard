package com.passport.wubi86

/** Colours of the keyboard bar: the candidate row, the button row and the symbol panel. */
internal enum class BarPalette(
    /** Behind the keys and in the gaps between them. */
    val bar: Int,
    /** Behind the candidate row. */
    val surface: Int,
    val key: Int,
    /** Shift, @123 and the page toggle. */
    val keySpecial: Int,
    val keyPressed: Int,
    val text: Int,
    /** The hardware letter in the corner of a panel key. */
    val corner: Int,
    val hint: Int,
    val accent: Int,
    /** The active page dot and the engaged Shift. */
    val highlight: Int,
    val dotInactive: Int,
) {
    LIGHT(
        bar = 0xFFC9CDD2.toInt(), surface = 0xFFF2F3F5.toInt(), key = 0xFFFDFDFD.toInt(),
        keySpecial = 0xFFE1E4E8.toInt(), keyPressed = 0xFFB9D9EC.toInt(), text = 0xFF000000.toInt(),
        corner = 0xFF6B7178.toInt(), hint = 0xFF444444.toInt(), accent = 0xFF1967D2.toInt(),
        highlight = 0xFF1E9BD7.toInt(), dotInactive = 0xFF9AA0A6.toInt(),
    ),
    DARK(
        bar = 0xFF000000.toInt(), surface = 0xFF0D0D0D.toInt(), key = 0xFF2A2A2A.toInt(),
        keySpecial = 0xFF1A1A1A.toInt(), keyPressed = 0xFF14506E.toInt(), text = 0xFFFFFFFF.toInt(),
        corner = 0xFF8E8E8E.toInt(), hint = 0xFFBEC7D0.toInt(), accent = 0xFF91C1FF.toInt(),
        highlight = 0xFF1E9BD7.toInt(), dotInactive = 0xFF6A6A6A.toInt(),
    ),
}
