package com.passport.wubi86

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EnglishDictionaryTest {
    private val dictionary by lazy {
        File("src/main/assets/EnglishWords.txt").useLines { EnglishDictionary(it) }
    }

    @Test
    fun bundledWordsCompleteAndCorrectWithOriginalCase() {
        assertTrue("hello" in dictionary.suggest("hell"))
        assertTrue("Keyboard" in dictionary.suggest("Keybo"))
        assertEquals("the", dictionary.suggest("teh").first())
        assertEquals("RECEIVE", dictionary.suggest("RECIEVE").first())
        assertTrue("don’t" in dictionary.suggest("don’"))
        assertTrue(dictionary.suggest("OpenA").isEmpty())
    }

    @Test
    fun cursorWordAcceptsEnglishBesideChineseAndRejectsPartialOrIdentifierTokens() {
        assertEquals(EnglishWord("hell", 6, atTextEnd = true), EnglishWord.atCursor("你好hell", null, 6))
        assertEquals(EnglishWord("don’", 5, atTextEnd = false), EnglishWord.atCursor(" don’", ' ', 5))
        assertEquals(EnglishWord("hell", 4, atTextEnd = false), EnglishWord.atCursor("hell", ',', 4))
        assertNull(EnglishWord.atCursor("hell", 'o', 4))
        assertNull(EnglishWord.atCursor("abc_hell", null, 8))
        assertNull(EnglishWord.atCursor("word2", null, 5))
        assertNull(EnglishWord.atCursor("café", null, 4))
        assertNull(EnglishWord.atCursor("a".repeat(25), null, 25))
    }
    @Test
    fun autoCorrectionIsConservativeAndPreservesTitleCase() {
        assertEquals("the", dictionary.autoCorrection("teh"))
        assertEquals("Receive", dictionary.autoCorrection("Recieve"))
        assertNull(dictionary.autoCorrection("the"))
        assertNull(dictionary.autoCorrection("TEH"))
        assertNull(dictionary.autoCorrection("OpenAI"))
        assertNull(dictionary.autoCorrection("keybo"))
    }

    @Test
    fun sentenceAndWordContextsRespectCursorBoundaries() {
        assertTrue(EnglishCursor("", null, 0).startsSentence())
        assertTrue(EnglishCursor("Hello. ", null, 7).startsSentence())
        assertTrue(EnglishCursor("Hello!\n", null, 7).startsSentence())
        assertTrue(!EnglishCursor("Hello.abc", null, 9).startsSentence())
        assertTrue(!EnglishCursor("Hello ", null, 6).startsSentence())
        assertEquals("thank", EnglishCursor("Thank ", null, 6).previousWord())
        assertEquals("i", EnglishCursor("I ", null, 2).previousWord())
        assertNull(EnglishCursor("Thank ", 'y', 6).previousWord())
        assertTrue(EnglishCursor("Hello", null, 5).canStartQuickPeriod())
        assertTrue(!EnglishCursor("Hello. ", null, 7).canStartQuickPeriod())
    }
}
