package com.passport.quickcore

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The lattice, the search and the candidate list, on a model small enough to do the sums by hand.
 * Costs are in stored units (nats x 8). The fixture uses backoff 7, zh→en 24, en→zh 12 and the
 * decoder's default shape costs.
 */
class QuickDecoderTest {
    private val model: StaticModel = FixtureModel()
        .char("係", "of", 28).char("你", "of", 30)
        .char("好", "vd", 31)
        .char("喺", "rf", 38).char("嗎", "rf", 40)
        .char("我", "hi", 26).char("的", "hi", 36).char("等", "hi", 50)
        .char("嚟", "re", 44)
        .char("咁", "rm", 36).char("咗", "rm", 38)
        .char("怎", "hp", 50, cj5 = "op").char("樣", "de", 55)
        .char("明", "ab", 60)
        .char("日", "a", 45).char("月", "b", 55).char("木", "d", 61).char("水", "e", 52).char("火", "f", 60)
        .char("竹", "h", 70).char("戈", "i", 72).char("一", "m", 30).char("人", "o", 48).char("口", "r", 58)
        .char("女", "v", 62)
        .word("你好", 48).word("你好嗎", 70).word("好嗎", 60).word("我嚟", 80).word("怎樣", 60)
        .english("a", 20).english("i", 25, surface = "I")
        .english("hi", 40, hk = true).english("ok", 30, surface = "OK", hk = true)
        .english("iphone", 50, surface = "iPhone", hk = true)
        .english("he", 30).english("on", 30).english("bra", 60)
        .english("hello", 60).english("book", 50).english("hire", 60).english("zoo", 60)
        .english("dont", 50, surface = "don't")
        .bigram("你好", "嗎", 5)
        .particle("咗").particle("嗎")
        .build()

    private fun engine(variant: QuickVariant = QuickVariant.CJ3, learning: QuickLearning = QuickLearning.None) =
        QuickEngine(model, variant, learning)

    private fun decoder() = QuickDecoder(model, QuickVariant.CJ3)

    private fun List<Candidate>.labels() = map { "${it.text}/${it.consumed}" }

    /** What every list must satisfy, whatever the letters. */
    private fun assertWellFormed(raw: String, list: List<Candidate>) {
        val seen = HashSet<String>()
        var group = 0
        var lastPrefix = Int.MAX_VALUE
        for (c in list) {
            assertTrue("$raw: consumed of ${c.text}", c.consumed in 1..raw.length)
            assertTrue("$raw: duplicate ${c.text}/${c.consumed}", seen.add("${c.text}/${c.consumed}"))
            assertTrue("$raw: ${c.text} has no segments", c.segments.isNotEmpty())
            assertEquals("$raw: segments of ${c.text} start at 0", 0, c.segments.first().start)
            assertEquals("$raw: segments of ${c.text} end at consumed", c.consumed, c.segments.last().end)
            for (i in 1 until c.segments.size) assertEquals(c.segments[i - 1].end, c.segments[i].start)
            assertEquals(c.text, c.segments.joinToString("") { it.text })
            for (s in c.segments) {
                if (s.lang == Segment.Lang.ZH) {
                    val letters = raw.substring(s.start, s.end)
                    assertTrue("$raw: Chinese ${s.text} over '$letters'", letters.all { it in 'a'..'y' })
                }
            }
            val g = when (c.kind) {
                Candidate.Kind.WHOLE_RUN -> if (group <= 0) 0 else 1 // a whole-run word or English word may follow prefixes of the same length only
                Candidate.Kind.PREFIX -> 1
                Candidate.Kind.CHAR -> 2
            }
            assertTrue("$raw: ${c.text}/${c.consumed} (${c.kind}) is out of group order", g >= group)
            group = g
            if (c.kind == Candidate.Kind.CHAR) {
                assertEquals(1, c.segments.size)
                assertTrue(c.consumed <= 2)
            } else {
                assertEquals(c.kind == Candidate.Kind.WHOLE_RUN, c.consumed == raw.length)
            }
            if (c.kind == Candidate.Kind.PREFIX) {
                assertTrue("$raw: prefixes are longest first", c.consumed <= lastPrefix)
                lastPrefix = c.consumed
            }
        }
    }

    // ---- lattice constraints ----

    @Test
    fun aCapitalIsOnlyCoveredByEnglish() {
        val e = engine()
        val hi = e.candidates("Hi", null)
        assertWellFormed("Hi", hi)
        assertEquals("Hi", hi[0].text)
        assertEquals(Segment.Lang.EN, hi[0].segments.single().lang)
        assertTrue("no Chinese reading of Hi", hi.none { c -> c.segments.any { it.lang == Segment.Lang.ZH && it.start == 0 } })

        // Lower case, the same letters are 我 first.
        assertEquals("我", e.candidates("hi", null)[0].text)

        for (raw in listOf("hI", "ofVd", "OFVD", "ofvdHello", "Ofvd", "oF", "aB", "hiRf")) assertWellFormed(raw, e.candidates(raw, null))

        val mixed = e.candidates("ofvdHello", null)[0]
        assertEquals("你好Hello", mixed.text)
        assertEquals(listOf(Segment(0, 4, "你好", Segment.Lang.ZH), Segment(4, 9, "Hello", Segment.Lang.EN)), mixed.segments)
    }

    @Test
    fun aCapitalStartsALiteralThatKeepsTheTypedLetters() {
        val e = engine()
        // "Xyq" is no word: the letters pass through.
        val first = e.candidates("ofvdXyq", null)[0]
        assertEquals("你好Xyq", first.text)
        assertEquals(Segment(4, 7, "Xyq", Segment.Lang.EN), first.segments.last())

        // literalBase 64 + 3 x 28 after BOS; nothing else covers these letters.
        val d = decoder()
        d.update("Xyq", null)
        assertEquals(64 + 3 * 28, d.best(3)!!.cost)
        // Without a capital there is no literal: q has no code and "xyq" is no word.
        d.update("xyq", null)
        assertNull(d.best(3))
    }

    @Test
    fun zIsOnlyCoveredByEnglish() {
        val e = engine()
        assertEquals(listOf("zoo/3"), e.candidates("zoo", null).labels())
        val mixed = e.candidates("ofzoovd", null)
        assertWellFormed("ofzoovd", mixed)
        assertEquals("係zoo好", mixed[0].text)

        // No word covers this z: there is no whole-run reading, the prefix before it is still offered.
        val stuck = e.candidates("ofzvd", null)
        assertWellFormed("ofzvd", stuck)
        assertTrue(stuck.isNotEmpty())
        assertTrue(stuck.all { it.consumed <= 2 })
        assertEquals("係/2", stuck.labels()[0])
        assertEquals(Candidate.Kind.PREFIX, stuck[0].kind)

        assertEquals(emptyList<Candidate>(), e.candidates("zzz", null))
        assertEquals(emptyList<Candidate>(), e.candidates("", null))
    }

    @Test
    fun englishWordsUseTheLexiconFormUnlessCapitalsWereTyped() {
        val e = engine()
        assertEquals("OK", e.candidates("ok", null)[0].text)
        assertEquals("Ok", e.candidates("Ok", null)[0].text)
        assertEquals("iPhone", e.candidates("iphone", null)[0].text)
        assertEquals("IPHONE", e.candidates("IPHONE", null)[0].text)
        assertEquals("don't", e.candidates("dont", null)[0].text)
        assertEquals("Don't", e.candidates("Dont", null)[0].text)
        // One letter is a word only for a and i.
        assertTrue(e.candidates("i", null).any { it.text == "I" })
        assertTrue(e.candidates("a", null).any { it.text == "a" })
        assertTrue(e.candidates("b", null).none { c -> c.segments.any { it.lang == Segment.Lang.EN } })
    }

    // ---- scoring ----

    @Test
    fun costsAreBackoffPlusUnigramWithSwitchAndShape() {
        val d = decoder()
        fun cost(raw: String, text: String): Int {
            d.update(raw, null)
            return d.nBest(raw.length, 50, 100_000).first { it.text == text }.cost
        }
        assertEquals(7 + 26, cost("hi", "我"))
        // English words of two and three letters carry a shape cost; longer ones do not.
        assertEquals(7 + 40 + 8, cost("hi", "hi"))
        assertEquals(7 + 60 + 8, cost("bra", "bra"))
        assertEquals(7 + 60, cost("hello", "hello"))
        // One letter is a word only for a and i, at a higher cost.
        assertEquals(7 + 25 + 48, cost("i", "I"))
        // A word is one arc; its characters are two.
        assertEquals(7 + 48, cost("ofvd", "你好"))
        assertEquals((7 + 28) + (7 + 31), cost("ofvd", "係好"))
        // Chinese → English, English → Chinese, English → English.
        assertEquals((7 + 28) + (7 + 50) + 24, cost("ofbook", "係book"))
        assertEquals((7 + 50) + (7 + 36) + 12, cost("bookrm", "book咁"))
        assertEquals((7 + 60) + (7 + 50) + 64, cost("hellobook", "hellobook"))
        // No switch cost before an aspect marker or particle: 咗 beats the cheaper 咁.
        assertEquals((7 + 50) + (7 + 38), cost("bookrm", "book咗"))
        d.update("bookrm", null)
        assertEquals("book咗", d.best(6)!!.text)
        // Two one-letter codes that are also one two-letter code.
        assertEquals((7 + 45) + (7 + 55) + 6, cost("ab", "日月"))
        assertEquals((7 + 45) + (7 + 60), cost("af", "日火"))
        assertEquals(7 + 60, cost("ab", "明"))
        // A capital after a lower-case letter inside a word, unless the lexicon writes it so.
        assertEquals(7 + 60 + 8 + 48, cost("brA", "brA"))
        assertEquals(7 + 50, cost("iPhone", "iPhone"))
    }

    @Test
    fun nBestIsOrderedDistinctAndStartsWithBest() {
        val d = decoder()
        d.update("ofvdrf", null)
        val list = d.nBest(6, 5, 100_000)
        assertEquals(5, list.size)
        assertEquals(d.best(6)!!.text, list[0].text)
        assertEquals(d.best(6)!!.cost, list[0].cost)
        assertEquals(list.map { it.text }.distinct(), list.map { it.text })
        assertEquals(list.map { it.cost }.sorted(), list.map { it.cost })
        for (r in list) assertEquals(6, r.end)
        // The margin cuts the list.
        assertEquals(1, d.nBest(6, 5, 0).size)
    }

    // ---- candidate list ----

    @Test
    fun candidatesAreGroupedWholeRunPrefixesEnglishCharacters() {
        val e = engine()
        val raw = "ofvdrfhello"
        val list = e.candidates(raw, null)
        assertWellFormed(raw, list)
        val labels = list.labels()
        assertEquals("你好嗎hello/11", labels[0])
        assertEquals(Candidate.Kind.WHOLE_RUN, list[0].kind)
        // Up to Tuning.wholeRunReadings whole-run readings, all different.
        val whole = list.filter { it.kind == Candidate.Kind.WHOLE_RUN }
        assertTrue(whole.size in 1..e.decoder.tuning.wholeRunReadings)
        // Prefixes at the word boundaries of the best reading, longest first, then dictionary words.
        val prefixes = list.filter { it.kind == Candidate.Kind.PREFIX }.labels()
        assertEquals(listOf("你好嗎/6", "你好/4"), prefixes)
        // The tail: every character of the first two-letter code, then of the first one-letter code.
        val tail = list.filter { it.kind == Candidate.Kind.CHAR }.labels()
        assertEquals(listOf("係/2", "你/2", "人/1"), tail)
        assertEquals(whole.size + prefixes.size + tail.size, list.size)
    }

    @Test
    fun dictionaryWordsAndAnEnglishWordAtTheFirstLetterAreOffered() {
        val e = engine()
        // 好嗎 is a word for the whole run.
        val vdrf = e.candidates("vdrf", null)
        assertWellFormed("vdrf", vdrf)
        assertTrue("好嗎/4" in vdrf.labels())
        assertEquals(Candidate.Kind.WHOLE_RUN, vdrf.first { it.text == "好嗎" }.kind)

        // "hi" is not on the best reading 我喺; it comes after the prefix readings and before the characters.
        val hirf = e.candidates("hirf", null)
        assertWellFormed("hirf", hirf)
        val labels = hirf.labels()
        assertEquals("我喺/4", labels[0])
        assertTrue(labels.indexOf("我/2") in 1 until labels.indexOf("hi/2"))
        assertEquals(Candidate.Kind.PREFIX, hirf[labels.indexOf("hi/2")].kind)
        assertEquals(Segment.Lang.EN, hirf[labels.indexOf("hi/2")].segments.single().lang)
        assertTrue(labels.indexOf("hi/2") < labels.indexOf("的/2"))
        assertEquals(Candidate.Kind.CHAR, hirf[labels.indexOf("的/2")].kind)
        // The longest English word wins the slot.
        assertTrue("hello/5" in e.candidates("hellovd", null).labels())
    }

    @Test
    fun aReadingThatOnlyRepeatsTheLettersRanksBelowACloseChineseReading() {
        // hire costs 67, 我+嚟 84: within the raw-echo charge of 32, when hire is not favoured as a known word.
        val unknown = QuickEngine(model, QuickVariant.CJ3, QuickLearning.None, QuickDecoder.Tuning.of(model).copy(knownEnglishLetters = 5))
        val list = unknown.candidates("hire", null)
        assertWellFormed("hire", list)
        assertEquals("我嚟", list[0].text)
        assertTrue(list.labels().indexOf("hire/4") in 1..2)
        // Without the charge the cheaper English reading leads.
        val plain = QuickEngine(model, QuickVariant.CJ3, QuickLearning.None, QuickDecoder.Tuning.of(model).copy(rawEcho = 0, knownEnglishLetters = 5))
        assertEquals("hire", plain.candidates("hire", null)[0].text)
        // A capital rules the Chinese reading out; a mixed reading is not an echo.
        assertEquals("Hire", engine().candidates("Hire", null)[0].text)
        assertEquals("你好hello", engine().candidates("ofvdhello", null)[0].text)
        // "hello" has no Chinese reading near it.
        assertEquals("hello", engine().candidates("hello", null)[0].text)
    }

    @Test
    fun aShippedEnglishWordOfThreeLettersOrMoreIsNotChargedAsAnEcho() {
        val list = engine().candidates("hire", null)
        assertWellFormed("hire", list)
        assertEquals("hire", list[0].text)
        assertEquals("我嚟", list[1].text)
    }

    @Test
    fun anEnglishWordTheUserUsedBeforeLeadsAShortChineseReading() {
        assertTrue(engine().candidates("hi", null)[0].text != "hi")
        val used = object : QuickLearning {
            override fun usedEnglish(code: String) = code == "hi"
        }
        assertEquals("hi", engine(learning = used).candidates("hi", null)[0].text)
    }

    @Test
    fun theVariantSelectsTheCodes() {
        assertEquals("怎樣", engine(QuickVariant.CJ3).candidates("hpde", null)[0].text)
        assertEquals("怎樣", engine(QuickVariant.CJ5).candidates("opde", null)[0].text)
        assertTrue(engine(QuickVariant.CJ3).candidates("opde", null).none { "怎" in it.text })
        assertTrue(engine(QuickVariant.CJ5).candidates("hpde", null).none { "怎" in it.text })
    }

    // ---- incremental decoding ----

    private val runs = listOf("ofvdrfhello", "hirfmofbookrm", "helloofvd", "ofVdXyqhi", "abafhire", "ofzoovdz", "Hihiokrm")

    @Test
    fun appendingComputesOneColumnAndEqualsAFullDecode() {
        for (raw in runs) {
            val typed = engine()
            for (len in 1..raw.length) {
                val prefix = raw.substring(0, len)
                val before = typed.decoder.columnsComputed
                val incremental = typed.candidates(prefix, null)
                assertEquals("$prefix: one new column", before + 1, typed.decoder.columnsComputed)
                assertEquals(prefix, engine().candidates(prefix, null), incremental)
                assertWellFormed(prefix, incremental)
            }
        }
    }

    @Test
    fun backspaceDropsAColumnAndAnEditRecomputesFromTheChange() {
        for (raw in runs) {
            val e = engine()
            e.candidates(raw, null)
            val computed = e.decoder.columnsComputed
            for (len in raw.length - 1 downTo 1) {
                val prefix = raw.substring(0, len)
                assertEquals(prefix, engine().candidates(prefix, null), e.candidates(prefix, null))
            }
            assertEquals("$raw: Backspace computes nothing", computed, e.decoder.columnsComputed)
        }
        val e = engine()
        e.candidates("ofvdrf", null)
        val computed = e.decoder.columnsComputed
        // The third letter changes: columns 3..6 are computed again, 1..2 are kept.
        assertEquals(engine().candidates("ofhirf", null), e.candidates("ofhirf", null))
        assertEquals(computed + 4, e.decoder.columnsComputed)
        // The same letters again: nothing to do.
        e.candidates("ofhirf", null)
        assertEquals(computed + 4, e.decoder.columnsComputed)
    }

    @Test
    fun lettersAfterTheCapAreNotDecoded() {
        val cap = QuickDecoder.Tuning.of(model).maxLetters
        assertEquals(48, cap)
        val long = "ofvd".repeat(15) // 60 letters
        val e = engine()
        val list = e.candidates(long, null)
        assertWellFormed(long, list)
        assertEquals(cap, e.decoder.decodedLength)
        assertEquals(cap, list[0].consumed)
        assertEquals(Candidate.Kind.PREFIX, list[0].kind)
        assertEquals("你好".repeat(12), list[0].text)
        assertTrue(list.all { it.consumed <= cap })
        assertTrue(list.none { it.kind == Candidate.Kind.WHOLE_RUN })
        assertTrue("characters stay reachable", "你/2" in list.labels())

        // Exactly at the cap it is a whole-run reading, and the readings are the same.
        val exact = engine().candidates(long.substring(0, cap), null)
        assertEquals(Candidate.Kind.WHOLE_RUN, exact[0].kind)
        assertEquals(exact.labels(), list.labels())

        // More letters beyond the cap cost nothing.
        val computed = e.decoder.columnsComputed
        e.candidates(long + "hi", null)
        assertEquals(computed, e.decoder.columnsComputed)
    }

    // ---- left context ----

    @Test
    fun theLeftContextIsThePreviousWord() {
        val e = engine()
        // Alone, 喺 (38) is ahead of 嗎 (40).
        assertEquals("喺", e.candidates("rf", null)[0].text)
        // After 你好 the stored bigram (cost 5) puts 嗎 first.
        assertEquals("嗎", e.candidates("rf", "你好")[0].text)
        // The longest known word at the end of the context is used; text before it is ignored.
        assertEquals("嗎", e.candidates("rf", "今晚食飯，你好")[0].text)
        // A context without a stored pair backs off to the unigram order.
        assertEquals("喺", e.candidates("rf", "好")[0].text)
        assertEquals("喺", e.candidates("rf", "hello")[0].text)
        assertEquals("喺", e.candidates("rf", "你好 ")[0].text)
        assertEquals("喺", e.candidates("rf", "")[0].text)

        val d = decoder()
        d.update("rf", "你好")
        assertEquals(5, d.best(2)!!.cost)
        d.update("rf", null)
        assertEquals(7 + 38, d.best(2)!!.cost)
        // The context applies to the first arc only.
        d.update("hirf", "你好")
        assertEquals("我喺", d.best(4)!!.text)
    }

    @Test
    fun aBigramInsideTheRunReplacesBackoffPlusUnigram() {
        val d = decoder()
        d.update("ofvdrf", null)
        // 你好 (7 + 48) then 嗎 by its bigram (5): cheaper than the word 你好嗎 (7 + 70).
        val best = d.best(6)!!
        assertEquals("你好嗎", best.text)
        assertEquals(7 + 48 + 5, best.cost)
        assertEquals(listOf("你好", "嗎"), best.segments.map { it.text })
    }

    // ---- the learning seam ----

    private class FakeLearning : QuickLearning {
        var rev = 0
        val bonus = HashMap<String, Int>() // "prev|text" -> bonus
        val pinned = HashMap<String, String>()
        val calls = ArrayList<String>()
        override val revision: Int get() = rev
        override fun arcBonus(prev: String?, text: String, lang: Segment.Lang, code: String): Int = bonus["${prev ?: ""}|$text"] ?: 0
        override fun pickedFor(raw: String, variant: QuickVariant): String? = pinned[raw]
        override fun onPicked(raw: String, picked: Candidate, prev: String?, variant: QuickVariant, best: Candidate?) { calls.add("picked $raw ${picked.text} $prev ${variant.id} ${best?.text}") }
        override fun onRawCommitted(raw: String) { calls.add("raw $raw") }
        override fun onUndo() { calls.add("undo") }
    }

    @Test
    fun theUserTermIsSubtractedFromTheArcCost() {
        val learning = FakeLearning()
        val e = engine(learning = learning)
        assertEquals("我", e.candidates("hi", null)[0].text)
        assertEquals(engine().candidates("ofvdhi", null), e.candidates("ofvdhi", null))

        // 等 after 你好 gets a bonus; elsewhere nothing changes.
        learning.bonus["你好|等"] = 40
        learning.rev++
        assertEquals("你好等", e.candidates("ofvdhi", null)[0].text)
        assertEquals("我", e.candidates("hi", null)[0].text)
        // At the start of a run the previous word comes from the left context.
        assertEquals("等", e.candidates("hi", "你好")[0].text)

        val d = QuickDecoder(model, QuickVariant.CJ3, QuickDecoder.Tuning.of(model), learning)
        d.update("hi", "你好")
        assertEquals(7 + 50 - 40, d.best(2)!!.cost)
    }

    @Test
    fun aNewLearningRevisionDropsTheCachedColumns() {
        val learning = FakeLearning()
        val e = engine(learning = learning)
        e.candidates("hi", null)
        val computed = e.decoder.columnsComputed
        e.candidates("hi", null)
        assertEquals(computed, e.decoder.columnsComputed)
        learning.bonus["|等"] = 40
        learning.rev++
        assertEquals("等", e.candidates("hi", null)[0].text)
        assertEquals(computed + 2, e.decoder.columnsComputed)
    }

    @Test
    fun whatTheUserPickedForExactlyTheseLettersComesFirst() {
        val learning = FakeLearning()
        val e = engine(learning = learning)
        assertEquals("你好", e.candidates("ofvd", null)[0].text)

        // A reading that is already listed moves to the front.
        learning.pinned["ofvd"] = "係好"
        val moved = e.candidates("ofvd", null)
        assertWellFormed("ofvd", moved.drop(1))
        assertEquals("係好/4", moved.labels()[0])
        assertEquals(1, moved.count { it.text == "係好" && it.consumed == 4 })
        assertEquals(engine().candidates("ofvd", null).toSet(), moved.toSet())
        // Only for exactly these letters.
        assertEquals("你好嗎", e.candidates("ofvdrf", null)[0].text)
        assertEquals("係", e.candidates("of", null)[0].text)

        // A text the decoder does not produce is added.
        learning.pinned["ofvd"] = "李浩"
        val added = e.candidates("ofvd", null)
        assertEquals(Candidate("李浩", 4, null, Candidate.Kind.WHOLE_RUN, listOf(Segment(0, 4, "李浩", Segment.Lang.ZH))), added[0])
        assertEquals(engine().candidates("ofvd", null), added.drop(1))
    }

    @Test
    fun theEngineForwardsTheLearningHooks() {
        val learning = FakeLearning()
        val e = engine(QuickVariant.CJ5, learning)
        val picked = e.candidates("ofvd", "早晨")[0]
        e.onPicked("ofvd", picked, "早晨")
        e.onRawCommitted("hello")
        e.onUndo()
        // The previous word is what the decoder made of the context: here its last character.
        assertEquals(listOf("picked ofvd 你好 晨 cj5 你好", "raw hello", "undo"), learning.calls)
        // Without learning the hooks do nothing.
        engine().onPicked("ofvd", picked, null)
        engine().onRawCommitted("hello")
        engine().onUndo()
    }

    @Test
    fun theEngineKeepsTheConstructorTheAppUses() {
        val e: CompositionEngine = QuickEngine(model, QuickVariant.CJ3)
        assertNotNull(e)
        assertFalse(e.candidates("ofvd", null).isEmpty())
    }
}
