package com.passport.wubi86

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WubiEngineTest {
    private val engine = WubiEngine { code ->
        mapOf(
            "bs" to listOf(WubiCandidate("阿", null)),
            "multi" to listOf(WubiCandidate("甲", null), WubiCandidate("乙", null)),
        )[code].orEmpty()
    }

    @Test
    fun wubiHasNoFourCodeLimitAndRawEnterClears() {
        "hello".forEach { assertNull(engine.lowerLetter(it)) }
        assertEquals("hello", engine.buffer)
        assertTrue(engine.candidates.isEmpty())
        assertNull(engine.space(null))
        assertEquals("hello", engine.rawBufferAndClear())
        assertEquals("", engine.buffer)
    }

    @Test
    fun spaceUsesVisiblePageFirst() {
        engine.lowerLetter('b')
        engine.lowerLetter('s')
        assertEquals("阿", engine.space("阿"))
        assertEquals("", engine.buffer)
    }

    @Test
    fun englishCommitsImmediatelyAndBackspaceOnlyUsesCompositionWhenPresent() {
        engine.toggleMode()
        assertEquals("a", engine.lowerLetter('a'))
        assertFalse(engine.backspaceComposition())
        engine.toggleMode()
        engine.lowerLetter('b')
        assertTrue(engine.backspaceComposition())
    }
}
