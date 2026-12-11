package com.passport.wubi86

import com.passport.quickcore.LookupEngine
import com.passport.quickcore.QuickVariant
import com.passport.quickcore.StaticModel
import java.io.File
import java.nio.ByteBuffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The lookup engine and the session, on the data file that is packaged into the app. */
class QuickDataTest {
    private val model: StaticModel = run {
        val file = sequenceOf("../dictgen", "dictgen")
            .map { File(it, "build/generated/quickAssets/quick.bin") }
            .first { it.isFile }
        StaticModel.open(ByteBuffer.wrap(file.readBytes()))
    }
    private val cj3 = LookupEngine(model, QuickVariant.CJ3)

    private fun texts(raw: String, engine: LookupEngine = cj3) = engine.candidates(raw, null).map { it.text }

    @Test
    fun aWholeRunPhraseComesFirstThenItsPrefixesThenCharacters() {
        val candidates = cj3.candidates("ofvdrf", null)
        assertEquals("你好嗎", candidates.first().text)
        assertEquals(6, candidates.first().consumed)
        val order = listOf("你好嗎", "你好", "你").map { text -> candidates.indexOfFirst { it.text == text } }
        assertTrue("$order", order.all { it >= 0 } && order == order.sorted())
        assertEquals(listOf(6, 4, 2), listOf("你好嗎", "你好", "你").map { text -> candidates.first { it.text == text }.consumed })
        assertTrue(candidates.zipWithNext().all { (a, b) -> a.consumed >= b.consumed })
    }

    @Test
    fun everyCharacterOfACodeIsOfferedMostFrequentFirst() {
        val of = texts("of")
        assertEquals(listOf("係", "你"), of.take(2))
        assertTrue("煲" in of)
        assertEquals(of.size, of.distinct().size)
    }

    @Test
    fun aCapitalOrZEndsTheChinesePart() {
        assertEquals(texts("of"), texts("ofHello"))
        assertEquals(texts("of"), texts("ofz"))
        assertEquals(emptyList<String>(), texts("Hello"))
    }

    @Test
    fun theVariantChangesTheCodeOfSomeCharacters() {
        val cj5 = LookupEngine(model, QuickVariant.CJ5)
        assertTrue("靈" in texts("mm"))
        assertTrue("靈" !in texts("mm", cj5))
        assertTrue("靈" in texts("mo", cj5))
    }

    @Test
    fun aSentenceCanBeTypedByPickingPrefixes() {
        val h = SessionHarness(InputProfile.CHINESE_HK) { dictionaries.quick = cj3 }
        h.type("ofvdrfhello")
        h.pick(h.strip.texts.indexOf("你好嗎"))
        assertEquals("你好嗎{hello}|", h.editor.display)
        h.space()
        assertEquals("你好嗎hello |", h.editor.display)
    }
}
