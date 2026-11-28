package com.passport.wubi86

import android.text.InputType
import android.view.inputmethod.EditorInfo
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EditorBridgeTest {
    private val info = EditorInfo()
    private val editor = EditorBridge(connection = { null }, editorInfo = { info })

    @Test
    fun plainSearchFieldSupportsManualCandidatesOnly() {
        info.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_AUTO_CORRECT or
            InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        info.imeOptions = EditorInfo.IME_ACTION_SEARCH

        assertTrue(editor.allowsEnglishTextFeatures(automatic = false))
        assertFalse(editor.allowsEnglishTextFeatures(automatic = true))
    }

    @Test
    fun ordinaryTextFieldSupportsBothFeatures() {
        info.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE

        assertTrue(editor.allowsEnglishTextFeatures(automatic = false))
        assertTrue(editor.allowsEnglishTextFeatures(automatic = true))
    }

    @Test
    fun dedicatedFieldsDoNotOfferEnglishCandidates() {
        val types = listOf(
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS,
            InputType.TYPE_CLASS_NUMBER,
        )
        for (type in types) {
            info.inputType = type
            assertFalse(editor.allowsEnglishTextFeatures(automatic = false))
            assertFalse(editor.allowsEnglishTextFeatures(automatic = true))
        }
    }
}
