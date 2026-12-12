package com.passport.wubi86

/** What a slide left on the keyboard surface deletes: the word before the cursor. */
object WordDeletion {
    /** How much text before the cursor to read; a longer word is deleted only this far. */
    const val READ_LENGTH = 64

    /**
     * The number of UTF-16 units to delete from the end of [before]: spaces at the end, then
     * one word. A word is a run of letters and digits (with ' ’ _ inside it). Chinese and Japanese
     * have no spaces between words, so there it is one character, as it is for anything else
     * (punctuation, a line break, an emoji).
     */
    fun lengthBefore(before: CharSequence): Int {
        var i = before.length
        while (i > 0 && before[i - 1].let { it == ' ' || it == '\t' || it == '　' }) i--
        if (i == 0) return before.length
        val last = Character.codePointBefore(before, i)
        if (isWordPart(last)) {
            while (i > 0 && isWordPart(Character.codePointBefore(before, i))) {
                i -= Character.charCount(Character.codePointBefore(before, i))
            }
        } else {
            i -= Character.charCount(last)
        }
        return before.length - i
    }

    private fun isWordPart(codePoint: Int): Boolean {
        if (codePoint == '\''.code || codePoint == '’'.code || codePoint == '_'.code) return true
        if (!Character.isLetterOrDigit(codePoint)) return false
        return when (Character.UnicodeScript.of(codePoint)) {
            Character.UnicodeScript.HAN,
            Character.UnicodeScript.HIRAGANA,
            Character.UnicodeScript.KATAKANA -> false
            else -> true
        }
    }
}
