package com.passport.wubi86

import android.text.InputType
import android.view.inputmethod.EditorInfo
import org.junit.Assert.assertEquals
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
    fun enterPerformsTheFieldActionUnlessTheFieldOptsOut() {
        assertEquals(EditorInfo.IME_ACTION_SEARCH, enterAction(EditorInfo.IME_ACTION_SEARCH))
        assertEquals(null, enterAction(EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_ENTER_ACTION))
        assertEquals(null, enterAction(EditorInfo.IME_ACTION_SEND or EditorInfo.IME_FLAG_NO_ENTER_ACTION))
        assertEquals(null, enterAction(EditorInfo.IME_ACTION_NONE))
        assertEquals(null, enterAction(EditorInfo.IME_ACTION_UNSPECIFIED))
        assertEquals(null, enterAction(null))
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

    @Test
    fun quickComposesAndLearnsInOrdinaryTextOnly() {
        fun policy(type: Int, options: Int = 0) = EditorBridge.fieldPolicy(type, options)
        val text = InputType.TYPE_CLASS_TEXT

        assertEquals(FieldPolicy(compose = true, learn = true), policy(text or InputType.TYPE_TEXT_FLAG_MULTI_LINE))
        assertEquals(
            FieldPolicy(compose = true, learn = false),
            policy(text, EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING or EditorInfo.IME_ACTION_SEND),
        )
        assertEquals(FieldPolicy(compose = true, learn = false), policy(text or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS))
        val direct = listOf(
            text or InputType.TYPE_TEXT_VARIATION_PASSWORD,
            text or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
            text or InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD,
            text or InputType.TYPE_TEXT_VARIATION_URI,
            text or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
            text or InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS,
            InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD,
            InputType.TYPE_CLASS_NUMBER,
            InputType.TYPE_CLASS_PHONE,
            InputType.TYPE_CLASS_DATETIME,
            InputType.TYPE_NULL,
        )
        for (type in direct) assertEquals(FieldPolicy.DIRECT, policy(type))
        assertEquals(FieldPolicy.DIRECT, EditorBridge.fieldPolicy(null, 0))
    }
}
