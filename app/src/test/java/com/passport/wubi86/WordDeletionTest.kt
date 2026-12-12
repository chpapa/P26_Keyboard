package com.passport.wubi86

import org.junit.Assert.assertEquals
import org.junit.Test

class WordDeletionTest {
    private fun afterDelete(before: String) = before.dropLast(WordDeletion.lengthBefore(before))

    @Test
    fun deletesTheLastWordAndTheSpacesAfterIt() {
        assertEquals("hello ", afterDelete("hello world"))
        assertEquals("hello ", afterDelete("hello world  "))
        assertEquals("", afterDelete("don’t"))
        assertEquals("a, ", afterDelete("a, snake_case2"))
        assertEquals("", afterDelete("   "))
        assertEquals("", afterDelete(""))
    }

    @Test
    fun deletesOneCharacterOfChineseOrJapaneseOrPunctuation() {
        assertEquals("你好", afterDelete("你好嗎"))
        assertEquals("你好嗎", afterDelete("你好嗎。"))
        assertEquals("abc ", afterDelete("abc 𠀀"))
        assertEquals("こんに", afterDelete("こんにち"))
        assertEquals("line", afterDelete("line\n"))
        assertEquals("中", afterDelete("中文\u3000"))
    }

    @Test
    fun keepsChineseBeforeAnEnglishWord() {
        assertEquals("今日", afterDelete("今日iPhone"))
        assertEquals("iPhone", afterDelete("iPhone今"))
    }

    @Test
    fun deletesKoreanByWord() {
        assertEquals("안녕 ", afterDelete("안녕 하세요"))
    }
}
