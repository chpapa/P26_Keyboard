package com.passport.wubi86

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class LanguageInputTest {
    @Test
    fun romajiHandlesBlendsSokuonAndSyllabicN() {
        assertEquals("こんにちは", Romaji.hiragana("konnichiha"))
        assertEquals("がっこう", Romaji.hiragana("gakkou"))
        assertEquals("とうきょう", Romaji.hiragana("toukyou"))
        assertEquals("にほn", Romaji.hiragana("nihon"))
        assertEquals("にほん", Romaji.hiragana("nihon", finalize = true))
        assertEquals("トウキョウ", Romaji.katakana("とうきょう"))
        assertEquals("しんよう", Romaji.hiragana("shin'you"))
        assertEquals("こーひー", Romaji.hiragana("ko-hi-"))
    }

    @Test
    fun twoSetHangulCombinesVowelsAndResyllabifiesFinals() {
        assertEquals("안녕하세요", Hangul.compose("dkssudgktpdy"))
        assertEquals("한글", Hangul.compose("gksrmf"))
        assertEquals("과", Hangul.compose("rhk"))
        assertEquals("닭", Hangul.compose("ekfr"))
        assertEquals("달기", Hangul.compose("ekfrl"))
        assertEquals("까", Hangul.compose("Rk"))
    }

    @Test
    fun languageCompositionUsesTheProfileDictionaryAndStableCommitRules() {
        val engine = WubiEngine(lookup = { emptyList() }, languageLookup = { mode, reading ->
            when (mode to reading) {
                WubiEngine.Mode.JAPANESE to "にほん" -> listOf("日本", "二本")
                WubiEngine.Mode.KOREAN to "안녕" -> listOf("안녕하세요")
                else -> emptyList()
            }
        })
        engine.setMode(WubiEngine.Mode.JAPANESE)
        "nihon".forEach(engine::lowerLetter)
        assertEquals(listOf("日本", "二本", "にほん", "ニホン"), engine.candidates.map { it.text })
        assertEquals("日本", engine.space(engine.candidates.first().text))
        "nihon".forEach(engine::lowerLetter)
        assertEquals("にほん", engine.rawBufferAndClear())
        engine.setMode(WubiEngine.Mode.KOREAN)
        "dkssud".forEach(engine::lowerLetter)
        assertEquals(listOf("안녕", "안녕하세요"), engine.candidates.map { it.text })
        assertEquals("안녕 ", engine.space(engine.candidates.last().text))
        engine.setMode(WubiEngine.Mode.ENGLISH)
        assertEquals("a", engine.lowerLetter('a'))
        assertNull(engine.rawBufferAndClear())
        assertEquals(WubiEngine.Mode.ENGLISH, InputProfile.ENGLISH.nextMode(WubiEngine.Mode.ENGLISH))
    }

    @Test
    fun dictionaryFormatsAreCheckedBeforeUse() {
        assertEquals(listOf("日本", "二本"), DictionaryKind.JAPANESE.parse(
            "\uFEFF# sample\nにほん,日本\nにほん,日本,二本",
        ).entries["にほん"])
        assertEquals(listOf("안녕하세요"), DictionaryKind.KOREAN.parse("안녕,안녕하세요").entries["안녕"])
        assertEquals(listOf("hello", "don't"), DictionaryKind.ENGLISH.parse("hello\ndon't").entries.keys.toList())
        assertEquals(listOf("you", "the"), DictionaryKind.NEXT_WORD.parse("thank\tyou\tthe").entries["thank"])
        assertThrows(DictionaryFormatException::class.java) { DictionaryKind.JAPANESE.parse("nihon,日本") }
        assertThrows(DictionaryFormatException::class.java) { DictionaryKind.KOREAN.parse("안녕,") }
        assertThrows(DictionaryFormatException::class.java) { DictionaryKind.NEXT_WORD.parse("thank,you") }
        assertThrows(DictionaryFormatException::class.java) { DictionaryKind.ENGLISH.parse("English Word") }
    }
}
