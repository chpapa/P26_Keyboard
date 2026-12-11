package com.passport.wubi86

import android.text.InputType
import android.view.KeyEvent
import com.passport.quickcore.Candidate
import com.passport.quickcore.CompositionEngine
import com.passport.quickcore.Segment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The key rules of the Hong Kong 速成 profile (plan section 2.6), against a small fake engine. */
class QuickSessionTest {
    /** Offers every table entry whose code is a prefix of the letters, longest code first. */
    private class FakeEngine(private val table: Map<String, List<String>>) : CompositionEngine {
        val log = mutableListOf<String>()
        var lastLeftContext: String? = null

        override fun candidates(raw: String, leftContext: String?): List<Candidate> {
            lastLeftContext = leftContext
            return (raw.length downTo 1).flatMap { length ->
                table[raw.take(length)].orEmpty().map { Candidate(it, consumed = length, segments = segmentsOf(it)) }
            }
        }

        /** Splits a text into its Chinese and Latin runs, as the decoder describes a reading. */
        private fun segmentsOf(text: String): List<Segment> {
            val runs = Regex("[A-Za-z']+|[^A-Za-z']+").findAll(text).toList()
            return runs.map { run ->
                val lang = if (run.value[0].isLetter() && run.value[0].code < 128) Segment.Lang.EN else Segment.Lang.ZH
                Segment(run.range.first, run.range.last + 1, run.value, lang)
            }
        }

        override fun onPicked(raw: String, picked: Candidate, leftContext: String?) {
            log += "picked ${picked.text} from $raw"
        }

        override fun onRawCommitted(raw: String) { log += "raw $raw" }
        override fun onUndo() { log += "undo" }
    }

    private val engine = FakeEngine(
        mapOf(
            "ofvdrfhello" to listOf("你好嗎hello"),
            "ofvdrf" to listOf("你好嗎"),
            "ofvd" to listOf("你好"),
            "of" to listOf("你", "煲", "仇"),
            "vdrf" to listOf("好嗎", "好啦"),
            "vd" to listOf("好"),
            "rf" to listOf("嗎"),
            "hi" to listOf("𠝹"),
            "iP" to listOf("iPhone"),
            "helloofvdrf" to listOf("hello你好嗎"),
        ),
    )

    private fun quick(
        editor: FakeEditor = FakeEditor(),
        policy: FieldPolicy = FieldPolicy.TEXT,
        configure: SessionHarness.() -> Unit = {},
    ) = SessionHarness(InputProfile.CHINESE_HK, editor, policy) {
        dictionaries.quick = engine
        dictionaries.language[DictionaryKind.ENGLISH] = DictionaryKind.ENGLISH.parse("hello\nhelp\nhelmet\n")
        configure()
    }

    @Test
    fun lettersComposeInTheTextFieldAndTheRowIsNumbered() {
        val h = quick()
        h.type("of")
        assertEquals("{of}|", h.editor.display)
        assertEquals("速", h.strip.state.modeLabel)
        assertEquals("", h.strip.state.buffer)
        assertTrue(h.strip.state.numbered)
        assertEquals(listOf("你", "煲", "仇"), h.strip.texts)
    }

    @Test
    fun candidatesMixTheWholeRunAndItsPrefixes() {
        val h = quick()
        h.type("ofvdrfhello")
        assertEquals(listOf("你好嗎hello", "你好嗎", "你好", "你", "煲", "仇"), h.strip.texts)
        assertEquals(listOf(11, 6, 4, 2, 2, 2), h.strip.state.candidates.map { it.consumed })
    }

    @Test
    fun spaceCommitsTheLettersAsTypedThenASpace() {
        val h = quick()
        h.type("ofvdrf")
        h.space()
        assertEquals("ofvdrf |", h.editor.display)
        assertEquals(emptyList<String>(), h.strip.texts)
        h.space()
        assertEquals("ofvdrf  |", h.editor.display)
    }

    @Test
    fun enterCommitsTheLettersAndPerformsTheEditorActionOnlyWhenNothingIsComposing() {
        val h = quick(FakeEditor(hasEditorAction = true))
        h.type("hello")
        h.enter()
        assertEquals("hello|", h.editor.display)
        assertEquals(emptyList<String>(), h.editor.events)
        h.enter()
        assertEquals(listOf("action"), h.editor.events)
    }

    @Test
    fun pickingTheWholeRunCommitsIt() {
        val h = quick()
        h.type("ofvdrf")
        h.pick(0)
        assertEquals("你好嗎|", h.editor.display)
        assertEquals(emptyList<String>(), h.strip.texts)
    }

    @Test
    fun pickingAPrefixKeepsTheRestComposingWithThePickAsContext() {
        val h = quick()
        h.type("ofvdrf")
        h.pick(2)
        assertEquals("你{vdrf}|", h.editor.display)
        assertEquals(listOf("好嗎", "好啦", "好"), h.strip.texts)
        assertEquals("你", engine.lastLeftContext)
        h.pick(1)
        assertEquals("你好啦|", h.editor.display)
    }

    @Test
    fun theTextBeforeTheCompositionIsGivenToTheEngine() {
        val h = quick(FakeEditor().apply { setText("今日") })
        h.type("of")
        assertEquals("今日", engine.lastLeftContext)
    }

    @Test
    fun zWithQToOPicksByPositionOnTheVisiblePageAndZPTurnsThePage() {
        val h = quick { strip.pageSize = 2 }
        h.type("ofvdrf")
        assertEquals(listOf("你好嗎", "你好", "你", "煲", "仇"), h.strip.texts)
        h.withZ(KeyEvent.KEYCODE_P)
        h.withZ(KeyEvent.KEYCODE_P)
        h.withZ(KeyEvent.KEYCODE_P)
        h.withZ(KeyEvent.KEYCODE_P)
        assertEquals("{ofvdrf}|", h.editor.display)
        h.withZ(KeyEvent.KEYCODE_W)
        assertEquals("煲{vdrf}|", h.editor.display)
        h.withZ(KeyEvent.KEYCODE_Q)
        assertEquals("煲好嗎|", h.editor.display)
    }

    @Test
    fun zPickUsesTheKeyPositionEvenWhenThatKeyHasACustomOutput() {
        val h = quick { preferences.zOutputs = FnMap.characters + (KeyEvent.KEYCODE_Q to "①") }
        h.type("of")
        h.withZ(KeyEvent.KEYCODE_Q)
        assertEquals("你|", h.editor.display)
        h.withZ(KeyEvent.KEYCODE_Q)
        assertEquals("你①|", h.editor.display)
    }

    @Test
    fun zNumberWithoutACandidateAtThatPositionDoesNothing() {
        val h = quick()
        h.type("of")
        h.withZ(KeyEvent.KEYCODE_O)
        assertEquals("{of}|", h.editor.display)
    }

    @Test
    fun zDigitsAreDigitsWhenNothingIsComposingOrNothingIsOffered() {
        val h = quick()
        h.withZ(KeyEvent.KEYCODE_Q)
        h.withZ(KeyEvent.KEYCODE_P)
        assertEquals("10|", h.editor.display)
        h.type("qq")
        assertEquals(emptyList<String>(), h.strip.texts)
        h.withZ(KeyEvent.KEYCODE_W)
        assertEquals("10qq2|", h.editor.display)
    }

    @Test
    fun aZSymbolCommitsTheLettersFirst() {
        val h = quick()
        h.type("hello")
        h.withZ(KeyEvent.KEYCODE_B)
        assertEquals("hello!|", h.editor.display)
    }

    @Test
    fun aLongPressPutsACapitalIntoTheComposition() {
        val h = quick()
        h.type("i")
        h.longPress('p')
        assertEquals("{iP}|", h.editor.display)
        assertEquals(listOf("iPhone"), h.strip.texts)
        h.space()
        assertEquals("iP |", h.editor.display)
    }

    @Test
    fun backspaceDropsTheLastLetterThenDeletesInTheField() {
        val h = quick(FakeEditor().apply { setText("好") })
        h.type("of")
        h.backspace()
        assertEquals("好{o}|", h.editor.display)
        h.backspace()
        assertEquals("好|", h.editor.display)
        assertEquals(emptyList<String>(), h.strip.texts)
        h.backspace()
        assertEquals("|", h.editor.display)
    }

    @Test
    fun backspaceStraightAfterAPickRestoresTheLetters() {
        val h = quick()
        h.type("ofvdrf")
        h.pick(0)
        h.backspace()
        assertEquals("{ofvdrf}|", h.editor.display)
        assertEquals(listOf("你好嗎", "你好", "你", "煲", "仇"), h.strip.texts)
        assertEquals(listOf("picked 你好嗎 from ofvdrf", "undo"), engine.log)
        h.backspace()
        assertEquals("{ofvdr}|", h.editor.display)
    }

    @Test
    fun backspaceStraightAfterAPrefixPickRestoresAllTheLetters() {
        val h = quick(FakeEditor().apply { setText("今日") })
        h.type("ofvdrf")
        h.pick(2)
        assertEquals("今日你{vdrf}|", h.editor.display)
        h.withZ(KeyEvent.KEYCODE_DEL)
        assertEquals("今日{ofvdrf}|", h.editor.display)
        assertEquals("今日", engine.lastLeftContext)
    }

    @Test
    fun undoWorksForCharactersOutsideTheBasicPlane() {
        val h = quick()
        h.type("hi")
        h.pick(0)
        assertEquals("𠝹|", h.editor.display)
        h.backspace()
        assertEquals("{hi}|", h.editor.display)
    }

    @Test
    fun undoIsOnlyForTheVeryNextAction() {
        val afterLetter = quick()
        afterLetter.type("ofvdrf")
        afterLetter.pick(2)
        afterLetter.type("a")
        afterLetter.backspace()
        assertEquals("你{vdrf}|", afterLetter.editor.display)

        val afterSpace = quick()
        afterSpace.type("of")
        afterSpace.pick(0)
        afterSpace.space()
        afterSpace.backspace()
        assertEquals("你|", afterSpace.editor.display)

        val afterCursorMove = quick()
        afterCursorMove.type("of")
        afterCursorMove.pick(0)
        afterCursorMove.type("of")
        afterCursorMove.pick(0)
        afterCursorMove.moveCursor(1)
        afterCursorMove.backspace()
        assertEquals("|你", afterCursorMove.editor.display)
    }

    @Test
    fun undoIsRefusedWhenTheTextIsNoLongerWhatWasCommitted() {
        val h = quick()
        h.type("of")
        h.pick(0)
        h.editor.setText("你呀")
        h.backspace()
        assertEquals("你|", h.editor.display)
        assertEquals(listOf("picked 你 from of"), engine.log)
    }

    @Test
    fun zSpaceCommitsTheLettersAndSwitchesToEnglishAndBack() {
        val h = quick()
        h.type("of")
        h.withZ(KeyEvent.KEYCODE_SPACE)
        assertEquals("of|", h.editor.display)
        assertEquals("EN", h.strip.state.modeLabel)
        assertFalse(h.strip.state.numbered)

        h.space()
        h.type("hel")
        assertEquals("of hel|", h.editor.display)
        assertEquals(listOf("hello", "help", "helmet"), h.strip.texts)
        h.pick(0)
        assertEquals("of hello|", h.editor.display)

        h.withZ(KeyEvent.KEYCODE_SPACE)
        assertEquals("速", h.strip.state.modeLabel)
        h.type("of")
        assertEquals("of hello{of}|", h.editor.display)
    }

    @Test
    fun zEnterCommitsTheLettersThenANewline() {
        val h = quick(FakeEditor(hasEditorAction = true))
        h.type("of")
        h.withZ(KeyEvent.KEYCODE_ENTER)
        assertEquals("of\n|", h.editor.display)
        assertEquals(emptyList<String>(), h.editor.events)
    }

    @Test
    fun xLayerWorksOnlyWhenNothingIsComposing() {
        val h = quick(FakeEditor().apply { setText("abc") })
        h.down(KeyEvent.KEYCODE_X)
        h.advance(300)
        h.tap(KeyEvent.KEYCODE_J)
        h.up(KeyEvent.KEYCODE_X)
        assertEquals("ab|c", h.editor.display)

        h.type("o")
        h.down(KeyEvent.KEYCODE_X)
        h.advance(300)
        h.tap(KeyEvent.KEYCODE_J)
        h.up(KeyEvent.KEYCODE_X)
        assertEquals("ab{oxj}|c", h.editor.display)
        assertEquals(listOf("LEFT"), h.editor.events)
    }

    @Test
    fun losingTheFieldLeavesTheLettersInItAsText() {
        val h = quick()
        h.type("hello")
        h.session.onFinishInput()
        assertEquals("hello|", h.editor.display)
        h.session.onStartInput(hasTextInput = true, cursor = 5)
        assertEquals(emptyList<String>(), h.strip.texts)
        h.type("of")
        assertEquals("hello{of}|", h.editor.display)
    }

    @Test
    fun movingTheCursorOutOfTheCompositionEndsIt() {
        val h = quick()
        h.type("hello")
        h.moveCursor(2)
        assertEquals("he|llo", h.editor.display)
        assertEquals(emptyList<String>(), h.strip.texts)
        h.type("of")
        assertEquals("he{of}|llo", h.editor.display)
    }

    @Test
    fun aLateReportOfOurOwnEditDoesNotEndANewComposition() {
        val h = quick()
        h.type("ab")
        h.holdReports = true
        h.space()
        h.type("c")
        // The report for the Space commit, with no composing text, arrives only now.
        h.deliverReports()
        h.type("d")
        assertEquals("ab {cd}|", h.editor.display)
    }

    @Test
    fun undoSurvivesLateReportsOfTheEditsBeforeThePick() {
        val h = quick()
        h.holdReports = true
        h.type("ofvdrf")
        h.pick(2)
        h.deliverReports()
        h.backspace()
        assertEquals("{ofvdrf}|", h.editor.display)
    }

    @Test
    fun aReportThatTheComposingTextIsGoneEndsTheComposition() {
        val h = quick(FakeEditor().apply { setText("今日天氣") })
        h.type("of")
        h.editor.setText("今日天氣of", cursor = 1)
        h.session.onSelectionChanged(6, 6, 1, 1, -1, -1)
        assertEquals(emptyList<String>(), h.strip.texts)
        h.type("vd")
        assertEquals("今{vd}|日天氣of", h.editor.display)
    }

    @Test
    fun aKeyTheInterpreterIgnoresEndsTheCompositionBeforeItReachesTheField() {
        val h = quick()
        h.type("of")
        assertFalse(h.down(KeyEvent.KEYCODE_1, unicodeChar = '1'.code))
        assertEquals("of|", h.editor.display)
        assertEquals(emptyList<String>(), h.strip.texts)
    }

    @Test
    fun fieldsThatDoNotComposeTakeLettersDirectly() {
        val h = quick(policy = FieldPolicy.DIRECT)
        h.type("of")
        assertEquals("of|", h.editor.display)
        assertEquals(emptyList<String>(), h.strip.texts)
        h.longPress('a')
        h.space()
        assertEquals("ofA |", h.editor.display)
        assertEquals(emptyList<String>(), engine.log)
    }

    @Test
    fun lettersStillComposeAndCommitWhileTheModelIsLoading() {
        val h = quick { dictionaries.quick = null }
        h.type("of")
        assertEquals("{of}|", h.editor.display)
        assertEquals(emptyList<String>(), h.strip.texts)

        h.dictionaries.quick = engine
        h.session.onQuickEngineChanged()
        assertEquals(listOf("你", "煲", "仇"), h.strip.texts)
        h.space()
        assertEquals("of |", h.editor.display)
    }

    @Test
    fun learningHooksFollowTheFieldAndTheSetting() {
        val h = quick()
        h.type("of")
        h.pick(1)
        h.type("hello")
        h.space()
        h.type("ok")
        h.enter()
        assertEquals(listOf("picked 煲 from of", "raw hello", "raw ok"), engine.log)

        engine.log.clear()
        val private = quick(policy = FieldPolicy(compose = true, learn = false))
        private.type("of")
        private.pick(0)
        private.backspace()
        private.space()
        assertEquals("of |", private.editor.display)

        val switchedOff = quick { preferences.quickLearning = false }
        switchedOff.type("of")
        switchedOff.pick(0)
        assertEquals(emptyList<String>(), engine.log)
    }

    @Test
    fun changingTheProfileLeavesTheLettersInTheField() {
        val h = quick()
        h.type("of")
        h.preferences.profile = InputProfile.ENGLISH
        h.session.onProfileChanged()
        assertEquals("of|", h.editor.display)
        assertEquals("EN", h.strip.state.modeLabel)
    }

    // ---- text options (plan section 2.10) ----

    @Test
    fun textOptionsAreOffByDefault() {
        val h = quick()
        h.type("ofvdrfhello")
        h.pick(0)
        h.withZ(KeyEvent.KEYCODE_B)
        h.type("hello")
        h.space()
        assertEquals("你好嗎hello!hello |", h.editor.display)
    }

    @Test
    fun autoCapitaliseAppliesToLettersCommittedAtASentenceStart() {
        val h = quick { preferences.englishAutoCapitalize = true }
        h.type("hello")
        h.space()
        h.type("world")
        h.withZ(KeyEvent.KEYCODE_M)
        h.space()
        h.type("ok")
        h.enter()
        assertEquals("Hello world. Ok|", h.editor.display)
    }

    @Test
    fun autoCapitaliseLeavesEnglishAfterChineseAndTypedCapitalsAlone() {
        val h = quick { preferences.englishAutoCapitalize = true }
        h.type("ofvdrf")
        h.pick(0)
        h.space()
        h.type("hello")
        h.withZ(KeyEvent.KEYCODE_B)
        assertEquals("你好嗎 hello!|", h.editor.display)

        val typed = quick { preferences.englishAutoCapitalize = true }
        typed.type("i")
        typed.longPress('p')
        typed.space()
        assertEquals("iP |", typed.editor.display)
    }

    @Test
    fun autoCapitaliseAppliesToAPickedCandidateThatStartsWithEnglish() {
        val h = quick { preferences.englishAutoCapitalize = true }
        h.type("helloofvdrf")
        h.pick(0)
        assertEquals("Hello你好嗎|", h.editor.display)
        h.backspace()
        assertEquals("{helloofvdrf}|", h.editor.display)
    }

    @Test
    fun autoCapitaliseStaysOffInFieldsThatAskForNoSuggestions() {
        val h = quick(FakeEditor(inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS)) {
            preferences.englishAutoCapitalize = true
        }
        h.type("hello")
        h.space()
        assertEquals("hello |", h.editor.display)
    }

    @Test
    fun autoSpaceSeparatesChineseFromEnglishAndDigits() {
        val h = quick { preferences.quickAutoSpace = true }
        h.type("ofvdrf")
        h.pick(0)
        h.type("hello")
        h.enter()
        h.type("of")
        h.pick(0)
        h.withZ(KeyEvent.KEYCODE_E)
        h.type("vd")
        h.pick(0)
        h.withZ(KeyEvent.KEYCODE_B)
        assertEquals("你好嗎 hello 你 3 好!|", h.editor.display)
    }

    @Test
    fun autoSpaceSeparatesTheSegmentsOfAMixedCandidateAndUndoStillWorks() {
        val h = quick { preferences.quickAutoSpace = true }
        h.type("ofvdrfhello")
        h.pick(0)
        assertEquals("你好嗎 hello|", h.editor.display)
        h.backspace()
        assertEquals("{ofvdrfhello}|", h.editor.display)
    }

    @Test
    fun autoSpaceDoesNotDoubleASpaceTheUserTyped() {
        val h = quick { preferences.quickAutoSpace = true }
        h.type("ofvdrf")
        h.pick(0)
        h.space()
        h.type("hello")
        h.space()
        h.type("of")
        h.pick(0)
        assertEquals("你好嗎 hello 你|", h.editor.display)
    }

    @Test
    fun fullWidthPunctuationFollowsChineseTextOnly() {
        val h = quick { preferences.quickFullwidthPunctuation = true }
        h.type("ofvdrf")
        h.pick(0)
        h.withZ(KeyEvent.KEYCODE_V)
        h.withZ(KeyEvent.KEYCODE_B)
        h.type("hello")
        h.withZ(KeyEvent.KEYCODE_B)
        h.withZ(KeyEvent.KEYCODE_A)
        assertEquals("你好嗎？！hello!@|", h.editor.display)
    }

    @Test
    fun fullWidthPunctuationLeavesCustomZOutputsAlone() {
        val h = quick {
            preferences.quickFullwidthPunctuation = true
            preferences.zOutputs = FnMap.characters + (KeyEvent.KEYCODE_B to ".") + (KeyEvent.KEYCODE_M to "...")
        }
        h.type("of")
        h.pick(0)
        h.withZ(KeyEvent.KEYCODE_B)
        h.withZ(KeyEvent.KEYCODE_M)
        assertEquals("你....|", h.editor.display)
    }

    // ---- slides on the keyboard surface (arrow keys from the device "touch_kbd") ----

    @Test
    fun aSlideOnTheKeyboardSurfaceDoesNotEndTheComposition() {
        val h = quick(FakeEditor().apply { setText("今日") })
        h.type("of")
        h.advance(2_000)
        repeat(6) { assertTrue(h.surfaceKey(KeyEvent.KEYCODE_DPAD_UP)) }
        assertEquals("今日{of}|", h.editor.display)
        assertEquals(listOf("你", "煲", "仇"), h.strip.texts)
        h.withZ(KeyEvent.KEYCODE_Q)
        assertEquals("今日你|", h.editor.display)
    }

    @Test
    fun anArrowKeyThatIsNotFromTheSurfaceStillEndsTheComposition() {
        val h = quick()
        h.type("of")
        assertFalse(h.down(KeyEvent.KEYCODE_DPAD_UP))
        assertEquals("of|", h.editor.display)
    }

    @Test
    fun theSurfaceBehavesAsBeforeWhenTheSettingSaysSo() {
        val h = quick { preferences.surfaceGesture = SurfaceGesture.DEVICE }
        h.type("of")
        assertFalse(h.surfaceKey(KeyEvent.KEYCODE_DPAD_UP))
        assertEquals("of|", h.editor.display)
        assertEquals(emptyList<String>(), h.strip.texts)
    }
}
