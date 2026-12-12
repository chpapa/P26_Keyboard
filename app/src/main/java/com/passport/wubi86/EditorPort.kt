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

    /** Sends the arrow [keyCode] to the editor; with [select], as Shift + arrow, which extends the selection. */
    fun moveCursor(keyCode: Int, select: Boolean): Boolean

    /** Deletes the selection, or else the word before the cursor as [WordDeletion] measures it. */
    fun deleteWordBeforeCursor(): Boolean

    /** Shows [text] as the composing text at the cursor, replacing the current composing text. */
    fun setComposing(text: String): Boolean

    /** Keeps the composing text in the field as ordinary text. */
    fun finishComposing(): Boolean

    /** Replaces the composing text with [text], then starts composing [newComposing] after it. */
    fun commitReplacingComposition(text: String, newComposing: String): Boolean

    /**
     * Takes back a commit: if the text before the cursor is [committed] followed by the composing
     * text [remainder], replaces both with the composing text [restore]. Otherwise changes
     * nothing and returns false.
     */
    fun undoCommit(committed: String, remainder: String, restore: String): Boolean

    /** Up to [length] characters before the cursor, or null if the editor does not say. */
    fun textBeforeCursor(length: Int): String?
}

/** What a text field allows, decided once when input starts. */
data class FieldPolicy(
    /** Compose inline and offer candidates. When false, letters are typed directly. */
    val compose: Boolean,
    /** Learn from what the user picks and types. */
    val learn: Boolean,
) {
    companion object {
        val TEXT = FieldPolicy(compose = true, learn = true)
        val DIRECT = FieldPolicy(compose = false, learn = false)
    }
}
