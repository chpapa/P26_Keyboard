package com.passport.quickcore

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Learning scenarios as (input, action) sequences with a clock the test moves. */
class UserModelTest {
    private val model: StaticModel = FixtureModel()
        .char("係", "of", 35).char("你", "of", 40).char("仇", "of", 110).char("煲", "of", 120)
        .char("好", "vd", 40).char("嗎", "rf", 50).char("我", "hi", 30).char("的", "hi", 32)
        .word("你好", 48).word("你好嗎", 70)
        .english("hello", 60).english("hi", 40)
        .build()

    private class Sink : UserModelSink {
        val entries = LinkedHashMap<String, UserEntryRow>()
        val pairs = LinkedHashMap<String, UserPairRow>()
        var clears = 0
        override fun entryChanged(row: UserEntryRow) { entries["${row.scope} ${row.code} ${row.text}"] = row }
        override fun entryRemoved(scope: Int, code: String, text: String) { entries.remove("$scope $code $text") }
        override fun pairChanged(row: UserPairRow) { pairs["${row.prev} ${row.text}"] = row }
        override fun pairRemoved(prev: String, text: String) { pairs.remove("$prev $text") }
        override fun cleared() { entries.clear(); pairs.clear(); clears++ }
    }

    private var day = 20_000
    private val sink = Sink()
    private val user = UserModel({ day }, { model.englishIndex(it) >= 0 }, sink)
    private val cj3 = QuickEngine(model, QuickVariant.CJ3, user.learning(QuickVariant.CJ3))
    private val cj5 = QuickEngine(model, QuickVariant.CJ5, user.learning(QuickVariant.CJ5))

    private fun first(raw: String, context: String? = null, engine: QuickEngine = cj3) =
        engine.candidates(raw, context).first().text

    /** Shows the candidates of [raw], picks [text], and lets the pick take effect. */
    private fun pick(raw: String, text: String, context: String? = null, engine: QuickEngine = cj3) {
        val candidate = engine.candidates(raw, context).first { it.text == text }
        engine.onPicked(raw, candidate, context)
        user.flush()
    }

    @Test
    fun withNothingLearnedTheModelIsNeutral() {
        assertEquals(QuickEngine(model, QuickVariant.CJ3).candidates("ofvdrf", null), cj3.candidates("ofvdrf", null))
        assertEquals(0, user.entryCount)
    }

    @Test
    fun whatWasPickedForExactlyTheseLettersComesFirstNextTime() {
        assertEquals("係", first("of"))
        pick("of", "煲")
        assertEquals("煲", first("of"))
        pick("of", "仇")
        assertEquals("仇", first("of"))
        assertTrue(cj3.candidates("of", null).any { it.text == "煲" })
    }

    @Test
    fun anEnglishWordCommittedBeforeLeadsAChineseReadingOfTheSameLetters() {
        assertEquals("我", first("hi"))
        cj3.onRawCommitted("hi")
        assertEquals("hi", first("hi"))
        // Shared by both versions: English does not depend on the codes.
        assertEquals("hi", first("hi", engine = cj5))
        // A later pick of the Chinese reading is shown first again.
        pick("hi", "我")
        assertEquals("我", first("hi"))
    }

    @Test
    fun learningIsKeptPerCangjieVersion() {
        pick("of", "煲")
        assertEquals("煲", first("of"))
        assertEquals("係", first("of", engine = cj5))
    }

    @Test
    fun aPickIsOnlyLearnedOnceItCanNoLongerBeUndone() {
        val candidate = cj3.candidates("of", null).first { it.text == "煲" }
        cj3.onPicked("of", candidate, null)
        assertEquals(0, user.entryCount)
        cj3.onUndo()
        user.flush()
        assertEquals("係", first("of"))
        assertEquals(0, user.entryCount)

        cj3.onPicked("of", candidate, null)
        cj3.onRawCommitted("ok")
        assertEquals("煲", first("of"))
    }

    @Test
    fun aCorrectionChangesLongerRunsInTheSameContextOnly() {
        assertEquals("係我", first("ofhi", context = "日"))
        pick("ofhi", "你", context = "日")
        assertEquals("你我", first("ofhi", context = "日"))
        assertEquals("係我", first("ofhi", context = "月"))
        // A pick of the first part does not decide what the same letters mean when typed alone.
        assertEquals("係", first("of"))
    }

    @Test
    fun pickingWhatTheDecoderAlreadyRanksFirstTeachesNothing() {
        repeat(5) { pick("ofhi", "係我", context = "日") }
        repeat(5) { pick("of", "係") }
        assertEquals(0, user.entryCount)
        assertEquals(0, user.pairCount)
    }

    @Test
    fun aPinnedTextKeepsCountingUntilTheDecoderAgrees() {
        val view = user.learning(QuickVariant.CJ3)
        pick("of", "煲", context = "日")
        val once = view.arcBonus("日", "煲", Segment.Lang.ZH, "of")
        // 煲 is now shown first for "of", but only because it is pinned: picking it still counts.
        pick("of", "煲", context = "日")
        assertTrue(view.arcBonus("日", "煲", Segment.Lang.ZH, "of") > once)
    }

    @Test
    fun evidenceInOneContextCountsMoreThereThanElsewhere() {
        val view = user.learning(QuickVariant.CJ3)
        pick("hi", "的", context = "日")
        val after = view.arcBonus("日", "的", Segment.Lang.ZH, "hi")
        val elsewhere = view.arcBonus("月", "的", Segment.Lang.ZH, "hi")
        assertTrue("$after > $elsewhere > 0", after > elsewhere && elsewhere > 0)
        assertEquals(0, view.arcBonus("日", "我", Segment.Lang.ZH, "hi"))
        // In a longer run the context decides, not the pin for the two letters alone.
        assertEquals("的好", first("hivd", context = "日"))
    }

    @Test
    fun aCandidateOfSeveralSegmentsIsRememberedAsAWhole() {
        val list = cj3.candidates("ofvdrfhello", null)
        val other = list.first { it.consumed == 11 && it.segments.size > 1 && it != list.first() }
        cj3.onPicked("ofvdrfhello", other, null)
        user.flush()
        assertEquals(other.text, first("ofvdrfhello"))
    }

    @Test
    fun anUnknownEnglishWordIsOfferedFromItsSecondUse() {
        val view = user.learning(QuickVariant.CJ3)
        cj3.onRawCommitted("hea")
        assertEquals(emptyList<String>(), view.wordsFor("hea").map { it.text })
        cj3.onRawCommitted("hea")
        assertEquals(listOf("hea"), view.wordsFor("hea").map { it.text })
        assertTrue(cj3.candidates("ofhea", null).any { it.consumed == 5 && it.text.endsWith("hea") })
        assertTrue(cj3.candidates("hea", null).any { it.text == "hea" && it.segments.single().lang == Segment.Lang.EN })
    }

    @Test
    fun knownWordsAndOddInputAreNotTurnedIntoUserWords() {
        val view = user.learning(QuickVariant.CJ3)
        repeat(3) { cj3.onRawCommitted("hello") }
        assertEquals(emptyList<String>(), view.wordsFor("hello").map { it.text })
        assertTrue(view.arcBonus(null, "hello", Segment.Lang.EN, "hello") > 0)

        val before = user.entryCount
        repeat(3) { cj3.onRawCommitted("x") }
        repeat(3) { cj3.onRawCommitted("a".repeat(30)) }
        assertEquals(before, user.entryCount)
    }

    @Test
    fun typedCapitalsAreKeptForAUserWord() {
        val view = user.learning(QuickVariant.CJ3)
        repeat(2) { cj3.onRawCommitted("WhatsApp") }
        assertEquals(listOf("WhatsApp"), view.wordsFor("whatsapp").map { it.text })
    }

    @Test
    fun countsHalveWithTimeAndFadedRowsAreDropped() {
        val view = user.learning(QuickVariant.CJ3)
        pick("of", "你", context = "日")
        val fresh = view.arcBonus("日", "你", Segment.Lang.ZH, "of")
        day += UserModel.PAIR_HALF_LIFE_DAYS
        val aged = view.arcBonus("日", "你", Segment.Lang.ZH, "of")
        assertTrue("$fresh > $aged > 0", fresh > aged && aged > 0)

        day += 3_000
        user.maintain()
        assertEquals(0, user.entryCount)
        assertEquals(0, user.pairCount)
        assertEquals(0, view.arcBonus("日", "你", Segment.Lang.ZH, "of"))
        assertTrue(sink.entries.isEmpty() && sink.pairs.isEmpty())
    }

    @Test
    fun theWeakestRowsGoWhenThereAreTooMany() {
        repeat(3) { pick("of", "你") }
        pick("vd", "好")
        pick("hi", "的", context = "日")
        pick("hi", "我", context = "月")
        user.maintain(maxEntries = 1, maxPairs = 1)
        assertEquals(1, user.entryCount)
        assertEquals(1, user.pairCount)
        assertTrue(user.learning(QuickVariant.CJ3).arcBonus(null, "你", Segment.Lang.ZH, "of") > 0)
    }

    @Test
    fun clearForgetsEverything() {
        pick("of", "煲")
        cj3.onRawCommitted("hea")
        cj3.onRawCommitted("hea")
        user.clear()
        assertEquals("係", first("of"))
        assertEquals(0, user.entryCount)
        assertEquals(1, sink.clears)
        assertNull(user.learning(QuickVariant.CJ3).pickedFor("of", QuickVariant.CJ3))
    }

    @Test
    fun storedRowsRebuildTheSameModel() {
        pick("of", "煲")
        pick("hi", "的", context = "日")
        repeat(2) { cj3.onRawCommitted("hea") }
        val restored = UserModel({ day }, { model.englishIndex(it) >= 0 })
        restored.load(sink.entries.values.toList(), sink.pairs.values.toList())
        val engine = QuickEngine(model, QuickVariant.CJ3, restored.learning(QuickVariant.CJ3))
        for (raw in listOf("of", "hi", "ofhea", "ofvdrf")) {
            assertEquals(raw, cj3.candidates(raw, "日"), engine.candidates(raw, "日"))
        }
        assertFalse(sink.entries.isEmpty() || sink.pairs.isEmpty())
    }

    @Test
    fun onlyLettersTextsAndDaysAreStored() {
        pick("ofvdrf", "你好嗎", context = "今日天氣好好。")
        val stored = sink.entries.values.joinToString { "${it.code} ${it.text}" } + sink.pairs.values.joinToString { "${it.prev} ${it.text}" }
        assertFalse(stored, "天氣" in stored)
    }
}
