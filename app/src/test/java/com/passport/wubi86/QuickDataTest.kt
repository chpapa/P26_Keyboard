package com.passport.wubi86

import com.passport.quickcore.QuickEngine
import com.passport.quickcore.QuickVariant
import com.passport.quickcore.StaticModel
import java.io.File
import java.nio.ByteBuffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The decoder and the session together, on the data file that is packaged into the app. */
class QuickDataTest {
    private val model: StaticModel = run {
        val file = sequenceOf("../dictgen", "dictgen")
            .map { File(it, "build/generated/quickAssets/quick.bin") }
            .first { it.isFile }
        StaticModel.open(ByteBuffer.wrap(file.readBytes()))
    }
    private val cj3 = QuickEngine(model, QuickVariant.CJ3)

    private fun texts(raw: String, engine: QuickEngine = cj3) = engine.candidates(raw, null).map { it.text }

    @Test
    fun theWholeRunComesFirstThenShorterReadingsAndEveryCandidateFitsTheLetters() {
        val candidates = cj3.candidates("ofvdrf", null)
        assertEquals("你好嗎", candidates.first().text)
        assertEquals(6, candidates.first().consumed)
        assertEquals(listOf(4, 2), listOf("你好", "你").map { text -> candidates.first { it.text == text }.consumed })
        assertTrue(candidates.all { it.consumed in 1..6 })
    }

    @Test
    fun chineseAndEnglishInOneRunAreReadTogether() {
        assertEquals("你好嗎hello", texts("ofvdrfhello").first())
    }

    @Test
    fun everyCharacterOfACodeCanBeReached() {
        val of = texts("of")
        assertTrue(of.containsAll(listOf("係", "你", "煲")))
        assertEquals(of.size, of.distinct().size)
    }

    @Test
    fun theVariantChangesTheCodeOfSomeCharacters() {
        val cj5 = QuickEngine(model, QuickVariant.CJ5)
        assertTrue("靈" in texts("mm"))
        assertTrue("靈" !in texts("mm", cj5))
        assertTrue("靈" in texts("mo", cj5))
    }

    @Test
    fun theHeadlineSentenceTakesOnePick() {
        val h = SessionHarness(InputProfile.CHINESE_HK) { dictionaries.quick = cj3 }
        h.type("ofvdrfhello")
        h.withZ(android.view.KeyEvent.KEYCODE_Q)
        assertEquals("你好嗎hello|", h.editor.display)
        h.backspace()
        assertEquals("{ofvdrfhello}|", h.editor.display)
        h.pick(h.strip.texts.indexOf("你好嗎"))
        assertEquals("你好嗎{hello}|", h.editor.display)
        h.space()
        assertEquals("你好嗎hello |", h.editor.display)
    }

    @Test
    fun aLongRunStaysFastAndKeepsOfferingPrefixes() {
        val h = SessionHarness(InputProfile.CHINESE_HK) { dictionaries.quick = cj3 }
        h.type("ofvdrf".repeat(12))
        assertEquals(72, h.editor.composingEnd)
        assertTrue(h.strip.state.candidates.isNotEmpty())
        assertTrue(h.strip.state.candidates.all { it.consumed <= 48 })
    }
}
