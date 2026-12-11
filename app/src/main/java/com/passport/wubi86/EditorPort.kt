package com.passport.wubi86

/** What the input session needs from the text field. [EditorBridge] is the real implementation. */
interface EditorPort {
    fun commit(text: String): Boolean
    fun allowsEnglishTextFeatures(automatic: Boolean): Boolean
    fun englishCursor(): EnglishCursor?
    fun replaceEnglishWord(expected: EnglishWord, suggestion: String, addSpace: Boolean): Boolean
    fun replaceSpaceWithPeriod(expected: EnglishCursor): Boolean
    fun literalNewline(): Boolean
    fun normalEnter(): Boolean
    fun normalBackspace(): Boolean
    fun performXCommand(command: XFnAction): Boolean
}
