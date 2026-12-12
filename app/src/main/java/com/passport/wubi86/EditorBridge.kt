package com.passport.wubi86

import android.os.Build
import android.os.SystemClock
import android.text.InputType
import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection

class EditorBridge(
    private val connection: () -> InputConnection?,
    private val editorInfo: () -> EditorInfo?,
) : EditorPort {
    override fun commit(text: String): Boolean = connection()?.commitText(text, 1) == true

    override fun allowsEnglishTextFeatures(automatic: Boolean): Boolean =
        allowsEnglishTextFeatures(editorInfo()?.inputType, automatic)

    override fun englishCursor(): EnglishCursor? = connection()?.let(::englishCursor)

    private fun englishCursor(ic: InputConnection): EnglishCursor? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ic.getSurroundingText(EnglishWord.READ_LENGTH, 1, 0)?.let { surrounding ->
                val end = surrounding.selectionEnd
                if (surrounding.selectionStart != end || end !in 0..surrounding.text.length) return null
                val offset = if (surrounding.offset >= 0) surrounding.offset + end else null
                val before = surrounding.text.subSequence(0, end)
                return EnglishCursor(before.toString(), surrounding.text.getOrNull(end), offset)
            }
        }
        if (!ic.getSelectedText(0).isNullOrEmpty()) return null
        val before = ic.getTextBeforeCursor(EnglishWord.READ_LENGTH, 0) ?: return null
        val after = ic.getTextAfterCursor(1, 0) ?: return null
        return EnglishCursor(before.toString(), after.firstOrNull(), null)
    }

    override fun replaceEnglishWord(expected: EnglishWord, suggestion: String, addSpace: Boolean): Boolean {
        val ic = connection() ?: return false
        val cursor = englishCursor(ic) ?: return false
        if (cursor.word != expected) return false
        val replacement = if (addSpace && expected.atTextEnd) "$suggestion " else suggestion
        return replaceSuffix(ic, cursor, expected.text, replacement)
    }

    override fun replaceSpaceWithPeriod(expected: EnglishCursor): Boolean {
        val ic = connection() ?: return false
        if (!expected.before.endsWith(' ') || englishCursor(ic) != expected) return false
        return replaceSuffix(ic, expected, " ", ". ")
    }

    private fun replaceSuffix(
        ic: InputConnection, cursor: EnglishCursor, suffix: String, replacement: String,
    ): Boolean {
        val end = cursor.endOffset ?: extractedWordEnd(ic, suffix) ?: return false
        val start = end - suffix.length
        if (start < 0) return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            return ic.replaceText(start, end, replacement, 1, null)
        }
        ic.beginBatchEdit()
        return try {
            if (!ic.setSelection(start, end)) return false
            ic.commitText(replacement, 1).also { if (!it) ic.setSelection(end, end) }
        } finally {
            ic.endBatchEdit()
        }
    }

    private fun extractedWordEnd(ic: InputConnection, expected: String): Int? {
        val request = ExtractedTextRequest().apply {
            hintMaxChars = EnglishWord.READ_LENGTH * 2
            hintMaxLines = 1
        }
        val extracted = ic.getExtractedText(request, 0) ?: return null
        val text = extracted.text ?: return null
        val end = extracted.selectionEnd
        if (extracted.selectionStart != end || end !in expected.length..text.length ||
            extracted.startOffset < 0) return null
        if (text.subSequence(end - expected.length, end).toString() != expected) return null
        return extracted.startOffset + end
    }

    override fun literalNewline(): Boolean = commit("\n")

    override fun normalEnter(): Boolean {
        val action = enterAction(editorInfo()?.imeOptions)
        if (action != null && connection()?.performEditorAction(action) == true) return true
        return sendKey(KeyEvent.KEYCODE_ENTER)
    }

    override fun normalBackspace(): Boolean {
        val ic = connection() ?: return false
        val selected = ic.getSelectedText(0)
        if (!selected.isNullOrEmpty()) return ic.commitText("", 1)
        if (ic.deleteSurroundingText(1, 0)) return true
        return sendKey(KeyEvent.KEYCODE_DEL)
    }

    override fun performXCommand(command: XFnAction): Boolean = when (command) {
        XFnAction.SELECT_ALL -> connection()?.performContextMenuAction(android.R.id.selectAll) == true
        XFnAction.COPY -> connection()?.performContextMenuAction(android.R.id.copy) == true
        XFnAction.PASTE -> connection()?.performContextMenuAction(android.R.id.paste) == true
        XFnAction.LEFT -> sendKey(KeyEvent.KEYCODE_DPAD_LEFT)
        XFnAction.RIGHT -> sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        XFnAction.DOWN -> sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        XFnAction.UP -> sendKey(KeyEvent.KEYCODE_DPAD_UP)
    }

    override fun deleteWordBeforeCursor(): Boolean {
        val ic = connection() ?: return false
        if (!ic.getSelectedText(0).isNullOrEmpty()) return ic.commitText("", 1)
        val before = ic.getTextBeforeCursor(WordDeletion.READ_LENGTH, 0) ?: return false
        val length = WordDeletion.lengthBefore(before)
        return length > 0 && ic.deleteSurroundingText(length, 0)
    }

    override fun moveCursor(keyCode: Int, select: Boolean): Boolean {
        if (!select) return sendKey(keyCode)
        // A TextView selects only while its text holds a pressed Shift, which a Shift key-down
        // sets; web editors read the meta state of the arrow. So send both, as a keyboard does.
        val ic = connection() ?: return false
        val shift = KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON
        val time = SystemClock.uptimeMillis()
        ic.beginBatchEdit()
        return try {
            ic.sendKeyEvent(KeyEvent(time, time, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SHIFT_LEFT, 0, shift))
            sendKey(keyCode, shift).also {
                ic.sendKeyEvent(KeyEvent(time, time, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_SHIFT_LEFT, 0, 0))
            }
        } finally {
            ic.endBatchEdit()
        }
    }

    private fun sendKey(keyCode: Int, metaState: Int = 0): Boolean {
        val ic = connection() ?: return false
        val time = SystemClock.uptimeMillis()
        val down = ic.sendKeyEvent(KeyEvent(time, time, KeyEvent.ACTION_DOWN, keyCode, 0, metaState))
        val up = ic.sendKeyEvent(KeyEvent(time, time, KeyEvent.ACTION_UP, keyCode, 0, metaState))
        return down || up
    }

    override fun setComposing(text: String): Boolean = connection()?.setComposingText(text, 1) == true

    override fun finishComposing(): Boolean = connection()?.finishComposingText() == true

    override fun commitReplacingComposition(text: String, newComposing: String): Boolean {
        val ic = connection() ?: return false
        ic.beginBatchEdit()
        return try {
            ic.commitText(text, 1) && (newComposing.isEmpty() || ic.setComposingText(newComposing, 1))
        } finally {
            ic.endBatchEdit()
        }
    }

    override fun undoCommit(committed: String, remainder: String, restore: String): Boolean {
        val ic = connection() ?: return false
        val expected = committed + remainder
        if (!ic.getSelectedText(0).isNullOrEmpty()) return false
        if (ic.getTextBeforeCursor(expected.length, 0)?.toString() != expected) return false
        ic.beginBatchEdit()
        return try {
            if (remainder.isNotEmpty()) ic.setComposingText("", 1) else ic.finishComposingText()
            ic.deleteSurroundingText(committed.length, 0)
            ic.setComposingText(restore, 1)
        } finally {
            ic.endBatchEdit()
        }
    }

    override fun textBeforeCursor(length: Int): String? =
        connection()?.getTextBeforeCursor(length, 0)?.toString()

    fun fieldPolicy(): FieldPolicy = editorInfo().let { fieldPolicy(it?.inputType, it?.imeOptions ?: 0) }

    companion object {
        /** Where the Quick profile composes and learns. Null [inputType] means no editor. */
        fun fieldPolicy(inputType: Int?, imeOptions: Int): FieldPolicy {
            val type = inputType ?: return FieldPolicy.DIRECT
            if (type and InputType.TYPE_MASK_CLASS != InputType.TYPE_CLASS_TEXT) return FieldPolicy.DIRECT
            when (type and InputType.TYPE_MASK_VARIATION) {
                InputType.TYPE_TEXT_VARIATION_URI,
                InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
                InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS,
                InputType.TYPE_TEXT_VARIATION_PASSWORD,
                InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
                InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD -> return FieldPolicy.DIRECT
            }
            val private = imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING != 0 ||
                type and InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS != 0
            return FieldPolicy(compose = true, learn = !private)
        }

        /** [inputType] is `EditorInfo.inputType`, or null when there is no editor. */
        fun allowsEnglishTextFeatures(inputType: Int?, automatic: Boolean): Boolean {
            val type = inputType ?: return false
            if (type and InputType.TYPE_MASK_CLASS != InputType.TYPE_CLASS_TEXT) return false
            // Search fields can offer tap-to-select candidates without changing the user's query.
            if (automatic && type and InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS != 0) return false
            return when (type and InputType.TYPE_MASK_VARIATION) {
                InputType.TYPE_TEXT_VARIATION_URI,
                InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
                InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS,
                InputType.TYPE_TEXT_VARIATION_PASSWORD,
                InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
                InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD -> false
                else -> true
            }
        }
    }
}

/**
 * The editor action Enter should perform, or null when Enter should reach the app as a key.
 * A multi-line box reports an action (usually Done) together with IME_FLAG_NO_ENTER_ACTION;
 * performing it there would close the keyboard instead of breaking the line or sending.
 */
internal fun enterAction(imeOptions: Int?): Int? {
    if (imeOptions == null || imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION != 0) return null
    return (imeOptions and EditorInfo.IME_MASK_ACTION)
        .takeUnless { it == EditorInfo.IME_ACTION_NONE || it == EditorInfo.IME_ACTION_UNSPECIFIED }
}
