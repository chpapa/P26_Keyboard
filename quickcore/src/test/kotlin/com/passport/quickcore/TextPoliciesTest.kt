package com.passport.quickcore

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TextPoliciesTest {
    @Test
    fun aSentenceStartsAtTheBeginningOnANewLineOrAfterATerminator() {
        for (before in listOf("", "  ", "Hi.\n", "Hi. ", "Hi! ", "Really? ", "He said \"no.\" ", "你好。", "你好！", "係咪？", "佢話「好。」", "好。 ")) {
            assertTrue(before, TextPolicies.startsSentence(before))
        }
        for (before in listOf("Hi.", "Hi", "Hi ", "你好嗎 ", "你好嗎", "你好，", "a, ", "3.5", "e.g")) {
            assertFalse(before, TextPolicies.startsSentence(before))
        }
    }

    @Test
    fun onlyAnAllLowerCaseTokenAtASentenceStartIsCapitalised() {
        assertEquals("Hello", TextPolicies.capitalise("hello", ""))
        assertEquals("Don't", TextPolicies.capitalise("don't", "Ok. "))
        assertEquals("hello", TextPolicies.capitalise("hello", "你好嗎 "))
        assertEquals("Hello", TextPolicies.capitalise("hello", "你好。"))
        assertEquals("iPhone", TextPolicies.capitalise("iPhone", ""))
        assertEquals("hELLO", TextPolicies.capitalise("hELLO", ""))
        assertEquals("hello", TextPolicies.capitalise("hello", null))
        assertEquals("", TextPolicies.capitalise("", ""))
    }

    @Test
    fun aSpaceBelongsBetweenChineseAndLatinLettersOrDigits() {
        assertEquals(" hello", TextPolicies.spaced("hello", "你好"))
        assertEquals(" 你好", TextPolicies.spaced("你好", "hello"))
        assertEquals(" 個", TextPolicies.spaced("個", "3"))
        assertEquals(" 3", TextPolicies.spaced("3", "有"))
        assertEquals(" hi", TextPolicies.spaced("hi", "𠝹"))
        assertEquals("hello", TextPolicies.spaced("hello", "你好 "))
        assertEquals("好", TextPolicies.spaced("好", "你"))
        assertEquals("world", TextPolicies.spaced("world", "hello"))
        assertEquals("！", TextPolicies.spaced("！", "hello"))
        assertEquals("!", TextPolicies.spaced("!", "你好"))
        assertEquals("hello", TextPolicies.spaced("hello", "你好。"))
        assertEquals("hello", TextPolicies.spaced("hello", ""))
        assertEquals("hello", TextPolicies.spaced("hello", null))
    }

    @Test
    fun segmentsOfAMixedCandidateAreSpacedOnlyWhereTheLanguageChanges() {
        assertEquals("你好嗎 hello", TextPolicies.joinSpaced(listOf("你好嗎", "hello")))
        assertEquals("我喺 MTR 等你", TextPolicies.joinSpaced(listOf("我", "喺", "MTR", "等", "你")))
        assertEquals("你好嗎", TextPolicies.joinSpaced(listOf("你", "好", "嗎")))
        assertEquals("helloworld", TextPolicies.joinSpaced(listOf("hello", "world")))
    }

    @Test
    fun punctuationTurnsFullWidthOnlyAfterChineseText() {
        val pairs = ",.?!:;()".zip("，。？！：；（）")
        for ((ascii, wide) in pairs) {
            assertEquals(wide.toString(), TextPolicies.fullWidth(ascii.toString(), "你好"))
            assertEquals(ascii.toString(), TextPolicies.fullWidth(ascii.toString(), "hello"))
        }
        assertEquals("！", TextPolicies.fullWidth("!", "好。"))
        assertEquals("）", TextPolicies.fullWidth(")", "（好"))
        assertEquals("。", TextPolicies.fullWidth(".", "𠝹"))
        assertEquals("!", TextPolicies.fullWidth("!", "你好 "))
        assertEquals("!", TextPolicies.fullWidth("!", ""))
        assertEquals("!", TextPolicies.fullWidth("!", null))
        assertEquals("@", TextPolicies.fullWidth("@", "你好"))
        assertEquals("...", TextPolicies.fullWidth("...", "你好"))
        assertEquals("1", TextPolicies.fullWidth("1", "你好"))
    }
}
