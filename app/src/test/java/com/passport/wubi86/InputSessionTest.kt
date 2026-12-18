package com.passport.wubi86

import android.text.InputType
import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pins the Wubi, English, Japanese and Korean key behaviour as it was in v2.0.1, when it lived
 * in WubiImeService. A change to any expectation here is a behaviour change for those profiles.
 */
class InputSessionTest {
    private fun wubi(table: String = "bs,阿\nab,乙,丙\nb,不\n", configure: SessionHarness.() -> Unit = {}) =
        SessionHarness(InputProfile.CHINESE) {
            dictionaries.wubi = DictionaryParser.parse(table)
            configure()
        }

    private fun english(editor: FakeEditor = FakeEditor(), configure: SessionHarness.() -> Unit = {}) =
        SessionHarness(InputProfile.ENGLISH, editor) {
            dictionaries.language[DictionaryKind.ENGLISH] =
                DictionaryKind.ENGLISH.parse("the\nyou\nhello\nhelp\nhelmet\nthank\nok\n")
            dictionaries.language[DictionaryKind.NEXT_WORD] = DictionaryKind.NEXT_WORD.parse("thank\tyou\tthe")
            configure()
        }

    private fun japanese(editor: FakeEditor = FakeEditor()) = SessionHarness(InputProfile.JAPANESE, editor) {
        dictionaries.language[DictionaryKind.JAPANESE] = DictionaryKind.JAPANESE.parse("にほん,日本,二本")
    }

    private fun korean() = SessionHarness(InputProfile.KOREAN) {
        dictionaries.language[DictionaryKind.KOREAN] = DictionaryKind.KOREAN.parse("안녕,안녕하세요")
    }

    // ---- Wubi ----

    @Test
    fun wubiLettersComposeInTheStripAndNothingReachesTheEditor() {
        val h = wubi()
        h.type("bs")
        assertEquals("|", h.editor.display)
        assertEquals("五", h.strip.state.modeLabel)
        assertEquals("bs", h.strip.state.buffer)
        assertEquals(listOf("阿"), h.strip.texts)
        assertFalse(h.strip.state.numbered)
    }

    @Test
    fun wubiPrefixCandidatesCarryTheNextCodeLetter() {
        val h = wubi()
        h.type("a")
        assertEquals(listOf("乙" to 'b', "丙" to 'b'), h.strip.state.candidates.map { it.text to it.nextKey })
    }

    @Test
    fun wubiSpaceCommitsTheFirstCandidateOfTheVisiblePage() {
        val h = wubi()
        h.type("ab")
        h.space()
        assertEquals("乙|", h.editor.display)
        assertEquals("", h.strip.state.buffer)

        h.type("ab")
        h.strip.pageStart = 1
        h.space()
        assertEquals("乙丙|", h.editor.display)
    }

    @Test
    fun wubiSpaceWithoutCandidatesDoesNothingAndEnterCommitsTheRawCode() {
        val h = wubi()
        h.type("hello")
        h.space()
        assertEquals("|", h.editor.display)
        assertEquals("hello", h.strip.state.buffer)

        h.enter()
        assertEquals("hello|", h.editor.display)
        assertEquals("", h.strip.state.buffer)
    }

    @Test
    fun wubiSpaceAndEnterWithAnEmptyBufferGoToTheEditor() {
        val h = wubi()
        h.space()
        h.enter()
        assertEquals(" \n|", h.editor.display)
    }

    @Test
    fun enterPerformsTheEditorActionOnlyWhenNothingIsComposing() {
        val h = wubi { editor.hasEditorAction = true }
        h.type("bs")
        h.enter()
        assertEquals("bs|", h.editor.display)
        assertEquals(emptyList<String>(), h.editor.events)

        h.enter()
        assertEquals(listOf("action"), h.editor.events)
    }

    @Test
    fun wubiBackspaceDropsOneLetterThenDeletesInTheEditor() {
        val h = wubi { editor.setText("好") }
        h.type("bs")
        h.backspace()
        assertEquals("b", h.strip.state.buffer)
        assertEquals(listOf("不", "阿"), h.strip.texts)
        h.backspace()
        assertEquals("", h.strip.state.buffer)
        assertEquals("好|", h.editor.display)
        h.backspace()
        assertEquals("|", h.editor.display)
    }

    @Test
    fun heldBackspaceRepeats() {
        val h = wubi()
        h.type("hello")
        h.down(KeyEvent.KEYCODE_DEL)
        h.down(KeyEvent.KEYCODE_DEL, repeatCount = 1)
        h.down(KeyEvent.KEYCODE_DEL, repeatCount = 2)
        h.up(KeyEvent.KEYCODE_DEL)
        assertEquals("he", h.strip.state.buffer)
    }

    @Test
    fun wubiLongPressCommitsTheCompositionThenTheCapital() {
        val h = wubi()
        h.longPress('a')
        assertEquals("A|", h.editor.display)

        h.type("bs")
        h.longPress('a')
        assertEquals("A阿A|", h.editor.display)
        assertEquals("", h.strip.state.buffer)

        h.type("ab")
        h.strip.pageStart = 1
        h.longPress('b')
        assertEquals("A阿A丙B|", h.editor.display)
    }

    @Test
    fun wubiLongPressWithoutCandidatesCommitsTheRawCode() {
        val h = wubi()
        h.type("hello")
        h.longPress('a')
        assertEquals("helloA|", h.editor.display)
    }

    @Test
    fun zLayerCharacterCommitsTheCompositionFirstAndShowsItsHintWhileHeld() {
        val h = wubi()
        h.type("bs")
        h.down(KeyEvent.KEYCODE_Z)
        assertEquals(FnMap.hint(FnMap.characters), h.strip.fnHint)
        h.tap(KeyEvent.KEYCODE_Q)
        h.up(KeyEvent.KEYCODE_Z)
        assertNull(h.strip.fnHint)
        assertEquals("阿1|", h.editor.display)
        assertEquals("", h.strip.state.buffer)
    }

    @Test
    fun wubiZPAndZBackspaceTurnThePagesBothWaysAndWrap() {
        val h = wubi { strip.pageSize = 1 }
        h.type("ab")
        h.withZ(KeyEvent.KEYCODE_P)
        assertEquals(1, h.strip.pageStart)
        h.withZ(KeyEvent.KEYCODE_P)
        assertEquals(0, h.strip.pageStart)
        h.withZ(KeyEvent.KEYCODE_DEL)
        assertEquals(1, h.strip.pageStart)
        assertEquals("ab", h.strip.state.buffer)
        assertEquals("|", h.editor.display)
        h.space()
        assertEquals("丙|", h.editor.display)
    }

    @Test
    fun zPAndZBackspaceAreTheirNormalKeysWhenNothingIsComposing() {
        val h = wubi()
        h.withZ(KeyEvent.KEYCODE_P)
        h.withZ(KeyEvent.KEYCODE_P)
        assertEquals("00|", h.editor.display)
        h.withZ(KeyEvent.KEYCODE_DEL)
        assertEquals("0|", h.editor.display)
    }

    @Test
    fun zLayerUsesCustomOutputs() {
        val h = wubi { preferences.zOutputs = FnMap.characters + (KeyEvent.KEYCODE_M to "。") }
        h.withZ(KeyEvent.KEYCODE_M)
        assertEquals("。|", h.editor.display)
    }

    @Test
    fun zAloneIsALetterAndLongZIsACapital() {
        val h = wubi()
        h.type("bz")
        assertEquals("bz", h.strip.state.buffer)
        h.tap(KeyEvent.KEYCODE_Z, holdMs = 1_100)
        assertEquals("bzZ|", h.editor.display)
    }

    @Test
    fun zSpaceCommitsTheCompositionAndTogglesBetweenWubiAndEnglish() {
        val h = wubi()
        h.type("bs")
        h.withZ(KeyEvent.KEYCODE_SPACE)
        assertEquals("阿|", h.editor.display)
        assertEquals("EN", h.strip.state.modeLabel)

        h.type("a")
        assertEquals("阿a|", h.editor.display)
        assertEquals("", h.strip.state.buffer)

        h.withZ(KeyEvent.KEYCODE_SPACE)
        assertEquals("五", h.strip.state.modeLabel)
        h.type("bs")
        assertEquals("bs", h.strip.state.buffer)
    }

    @Test
    fun zEnterCommitsTheCompositionThenANewlineAndZBackspaceIsBackspaceWithoutCandidates() {
        val h = wubi { editor.hasEditorAction = true }
        h.type("bsq")
        assertEquals(emptyList<String>(), h.strip.texts)
        h.withZ(KeyEvent.KEYCODE_DEL)
        assertEquals("bs", h.strip.state.buffer)
        h.withZ(KeyEvent.KEYCODE_ENTER)
        assertEquals("阿\n|", h.editor.display)
        assertEquals(emptyList<String>(), h.editor.events)
    }

    @Test
    fun wubiPickCommitsThatCandidateAndClearsTheComposition() {
        val h = wubi()
        h.type("ab")
        h.pick(1)
        assertEquals("丙|", h.editor.display)
        assertEquals("", h.strip.state.buffer)
        assertEquals(emptyList<String>(), h.strip.texts)
    }

    @Test
    fun xLayerRunsEditCommandsWhenNothingIsComposing() {
        val h = wubi { editor.setText("abc") }
        h.down(KeyEvent.KEYCODE_X)
        assertFalse(h.strip.xHint)
        h.advance(300)
        assertTrue(h.strip.xHint)
        h.tap(KeyEvent.KEYCODE_J)
        h.down(KeyEvent.KEYCODE_L)
        h.down(KeyEvent.KEYCODE_L, repeatCount = 1)
        h.up(KeyEvent.KEYCODE_L)
        h.tap(KeyEvent.KEYCODE_A)
        h.up(KeyEvent.KEYCODE_X)

        assertEquals(listOf("LEFT", "RIGHT", "RIGHT", "SELECT_ALL"), h.editor.events)
        assertEquals("[abc]", h.editor.display)
        assertEquals("", h.strip.state.buffer)
        assertFalse(h.strip.xHint)
    }

    @Test
    fun xIsALetterWhileComposingOrWhenPressedBriefly() {
        val h = wubi()
        h.type("b")
        h.down(KeyEvent.KEYCODE_X)
        h.advance(300)
        h.tap(KeyEvent.KEYCODE_J)
        h.up(KeyEvent.KEYCODE_X)
        assertEquals("bxj", h.strip.state.buffer)
        assertFalse(h.strip.xHint)
        assertEquals(emptyList<String>(), h.editor.events)

        h.enter()
        h.down(KeyEvent.KEYCODE_X)
        h.advance(100)
        h.tap(KeyEvent.KEYCODE_J)
        h.up(KeyEvent.KEYCODE_X)
        assertEquals("xj", h.strip.state.buffer)
        assertEquals(emptyList<String>(), h.editor.events)
    }

    @Test
    fun xLayerCanBeSwitchedOff() {
        val h = wubi { preferences.config = KeyInterpreter.Config(xLayerEnabled = false) }
        h.down(KeyEvent.KEYCODE_X)
        h.advance(300)
        h.tap(KeyEvent.KEYCODE_J)
        h.up(KeyEvent.KEYCODE_X)
        assertEquals("xj", h.strip.state.buffer)
        assertFalse(h.strip.xHint)
    }

    @Test
    fun aNewFieldOrALostFieldDiscardsTheWubiComposition() {
        val h = wubi()
        h.type("bs")
        h.session.onStartInput(hasTextInput = true)
        assertEquals("", h.strip.state.buffer)
        assertEquals("|", h.editor.display)

        h.type("bs")
        h.session.onFinishInput()
        h.session.render()
        assertEquals("", h.strip.state.buffer)
        assertEquals("|", h.editor.display)
        assertFalse(h.session.hasTextInput)
    }

    /**
     * Known quirk, kept as it is: when Space goes down before the last letter is released, both
     * arrive together and Space still uses the candidate row drawn before that letter.
     */
    @Test
    fun spaceRolledOverTheLastLetterCommitsTheFirstCandidateShownBeforeThatLetter() {
        val h = wubi()
        h.type("b")
        assertEquals(listOf("不", "阿"), h.strip.texts)
        h.down(KeyEvent.KEYCODE_S)
        h.advance(20)
        h.down(KeyEvent.KEYCODE_SPACE)
        h.up(KeyEvent.KEYCODE_S)
        h.up(KeyEvent.KEYCODE_SPACE)
        assertEquals("不|", h.editor.display)
        assertEquals("", h.strip.state.buffer)
    }

    @Test
    fun aKeyTheInterpreterIgnoresPassesByAWubiComposition() {
        val h = wubi()
        h.type("bs")
        assertFalse(h.down(KeyEvent.KEYCODE_1, unicodeChar = '1'.code))
        assertEquals("bs", h.strip.state.buffer)
        assertEquals("|", h.editor.display)
    }

    @Test
    fun profileChangeSwitchesTheModeAndDropsTheComposition() {
        val h = wubi()
        h.type("bs")
        h.preferences.profile = InputProfile.JAPANESE
        h.session.onProfileChanged()
        assertEquals("あ", h.strip.state.modeLabel)
        assertEquals("", h.strip.state.buffer)
        assertEquals("|", h.editor.display)
    }

    @Test
    fun aReloadedDictionaryRefreshesTheCandidatesOfTheCurrentBuffer() {
        val h = wubi()
        h.type("bs")
        h.dictionaries.wubi = DictionaryParser.parse("bs,阿,啊\n")
        h.session.onDictionaryReloaded()
        assertEquals(listOf("阿", "啊"), h.strip.texts)
    }

    // ---- English ----

    @Test
    fun englishLettersCommitDirectlyAndLongPressIsACapital() {
        val h = english()
        h.longPress('h')
        h.type("i")
        assertEquals("Hi|", h.editor.display)
        assertEquals("EN", h.strip.state.modeLabel)
        assertEquals("", h.strip.state.buffer)
    }

    @Test
    fun englishSuggestionsFollowTheWordAtTheCursorAndAPickReplacesIt() {
        val h = english()
        h.type("hel")
        assertEquals(listOf("hello", "help", "helmet"), h.strip.texts)
        h.pick(1)
        assertEquals("help|", h.editor.display)
    }

    @Test
    fun englishSuggestionsMatchTheTypedCaseAndCanAddASpace() {
        val h = english { preferences.englishSpaceAfterCandidate = true }
        h.longPress('h')
        h.type("el")
        assertEquals(listOf("Hello", "Help", "Helmet"), h.strip.texts)
        h.pick(0)
        assertEquals("Hello |", h.editor.display)
    }

    @Test
    fun englishSuggestionsCanBeSwitchedOffWhileTyping() {
        val h = english()
        h.type("hel")
        h.preferences.englishSuggestions = false
        h.session.onEnglishSettingsChanged()
        assertEquals(emptyList<String>(), h.strip.texts)
    }

    @Test
    fun englishNextWordIsOfferedAfterASpaceAndAPickInsertsIt() {
        val h = english { preferences.englishNextWord = true }
        h.type("thank")
        h.space()
        assertEquals(listOf("you", "the"), h.strip.texts)
        h.pick(0)
        assertEquals("thank you|", h.editor.display)
    }

    @Test
    fun englishAutoCapitaliseIsOffByDefault() {
        val h = english()
        h.type("hi")
        assertEquals("hi|", h.editor.display)
    }

    @Test
    fun englishAutoCapitaliseAppliesAtSentenceStartsOnly() {
        val h = english { preferences.englishAutoCapitalize = true }
        h.type("hi")
        h.space()
        h.type("you")
        h.withZ(KeyEvent.KEYCODE_M)
        h.space()
        h.type("ok")
        h.enter()
        h.type("ok")
        assertEquals("Hi you. Ok\nOk|", h.editor.display)
    }

    @Test
    fun englishAutomaticFeaturesStayOffInFieldsThatAskForNoSuggestions() {
        val h = english {
            editor.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            preferences.englishAutoCapitalize = true
            preferences.englishAutoCorrect = true
        }
        h.type("teh")
        h.space()
        assertEquals("teh |", h.editor.display)
        h.type("hel")
        assertEquals(listOf("hello", "help", "helmet"), h.strip.texts)
    }

    @Test
    fun englishQuickPeriodNeedsTwoQuickSpaces() {
        val h = english { preferences.englishQuickPeriod = true }
        h.type("ok")
        h.space()
        h.space()
        assertEquals("ok. |", h.editor.display)

        h.type("ok")
        h.space()
        h.advance(400)
        h.space()
        assertEquals("ok. ok  |", h.editor.display)
    }

    @Test
    fun englishQuickPeriodIsOffByDefaultAndIsCancelledWhenTheInputViewCloses() {
        val off = english()
        off.type("ok")
        off.space()
        off.space()
        assertEquals("ok  |", off.editor.display)

        val h = english { preferences.englishQuickPeriod = true }
        h.type("ok")
        h.space()
        h.session.onFinishInputView()
        h.space()
        assertEquals("ok  |", h.editor.display)
    }

    @Test
    fun englishAutoCorrectFixesAnUnknownWordOnSpace() {
        val h = english { preferences.englishAutoCorrect = true }
        h.type("teh")
        h.space()
        h.type("help")
        h.space()
        assertEquals("the help |", h.editor.display)
    }

    @Test
    fun englishFeaturesAreOffInPasswordFields() {
        val h = english {
            editor.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            preferences.englishAutoCapitalize = true
            preferences.englishAutoCorrect = true
            preferences.englishQuickPeriod = true
        }
        h.type("teh")
        assertEquals(emptyList<String>(), h.strip.texts)
        h.space()
        h.space()
        assertEquals("teh  |", h.editor.display)
    }

    @Test
    fun englishFeaturesAreOffWithoutATextField() {
        val h = english { preferences.englishAutoCapitalize = true }
        h.session.onStartInput(hasTextInput = false)
        h.type("hel")
        assertEquals("hel|", h.editor.display)
        assertEquals(emptyList<String>(), h.strip.texts)
    }

    @Test
    fun englishBackspaceAndEnterGoToTheEditor() {
        val h = english { editor.hasEditorAction = true }
        h.type("hi")
        h.backspace()
        h.enter()
        assertEquals("h|", h.editor.display)
        assertEquals(listOf("action"), h.editor.events)
    }

    @Test
    fun englishSuggestionsFollowTheCursorWhenItMoves() {
        val h = english { editor.setText("hel thank") }
        h.moveCursor(3)
        assertEquals(listOf("hello", "help", "helmet"), h.strip.texts)
        h.pick(0)
        assertEquals("hello| thank", h.editor.display)
    }

    // ---- Japanese ----

    @Test
    fun japaneseShowsKanaAndOffersDictionaryWordsThenKana() {
        val h = japanese()
        h.type("nihon")
        assertEquals("あ", h.strip.state.modeLabel)
        assertEquals("にほn", h.strip.state.buffer)
        assertEquals(listOf("日本", "二本", "にほん", "ニホン"), h.strip.texts)
        assertEquals("|", h.editor.display)
    }

    @Test
    fun japaneseSpaceCommitsTheVisibleFirstAndEnterCommitsTheKana() {
        val h = japanese()
        h.type("nihon")
        h.space()
        h.type("nihon")
        h.strip.pageStart = 1
        h.space()
        h.type("nihon")
        h.enter()
        assertEquals("日本二本にほん|", h.editor.display)
    }

    @Test
    fun japanesePickAndZLayer() {
        val h = japanese()
        h.type("nihon")
        h.pick(3)
        h.type("nihon")
        h.withZ(KeyEvent.KEYCODE_Q)
        assertEquals("ニホンにほん1|", h.editor.display)
    }

    @Test
    fun japaneseZPTurnsThePageOfCandidates() {
        val h = japanese()
        h.strip.pageSize = 1
        h.type("nihon")
        h.withZ(KeyEvent.KEYCODE_P)
        assertEquals("|", h.editor.display)
        h.space()
        assertEquals("二本|", h.editor.display)
    }

    @Test
    fun koreanZPTurnsThePageOfCandidates() {
        val h = korean()
        h.strip.pageSize = 1
        h.type("dkssud")
        h.withZ(KeyEvent.KEYCODE_P)
        assertEquals(1, h.strip.pageStart)
        h.withZ(KeyEvent.KEYCODE_DEL)
        assertEquals(0, h.strip.pageStart)
        assertEquals("안녕", h.strip.state.buffer)
        assertEquals("|", h.editor.display)
    }

    @Test
    fun englishWordSuggestionsAreNotPagedByZPOrZBackspace() {
        val h = english()
        h.type("hel")
        assertTrue(h.strip.texts.isNotEmpty())
        h.withZ(KeyEvent.KEYCODE_P)
        assertEquals("hel0|", h.editor.display)
        h.withZ(KeyEvent.KEYCODE_DEL)
        assertEquals("hel|", h.editor.display)
    }

    @Test
    fun japaneseLongPressStaysInTheComposition() {
        val h = japanese()
        h.type("k")
        h.longPress('a')
        assertEquals("か", h.strip.state.buffer)
        assertEquals("|", h.editor.display)
    }

    @Test
    fun japaneseTakesTheLongVowelMarkAndTheApostropheAfterN() {
        val h = japanese()
        h.type("ko")
        assertTrue(h.down(KeyEvent.KEYCODE_MINUS, unicodeChar = '-'.code))
        assertEquals("こー", h.strip.state.buffer)
        h.enter()

        h.type("shin")
        assertTrue(h.down(KeyEvent.KEYCODE_APOSTROPHE, unicodeChar = '\''.code))
        h.type("you")
        assertEquals("しんよう", h.strip.state.buffer)
    }

    @Test
    fun japaneseCommitsTheKanaBeforeAKeyItDoesNotHandle() {
        val h = japanese()
        h.type("ko")
        assertFalse(h.down(KeyEvent.KEYCODE_APOSTROPHE, unicodeChar = '\''.code))
        assertEquals("こ|", h.editor.display)

        h.type("ko")
        assertFalse(h.down(KeyEvent.KEYCODE_DPAD_LEFT))
        assertEquals("ここ|", h.editor.display)
        assertEquals("", h.strip.state.buffer)
    }

    @Test
    fun japaneseDropsTheCompositionWhenTheCursorMoves() {
        val h = japanese(FakeEditor().apply { setText("abc") })
        h.type("ni")
        h.moveCursor(1)
        assertEquals("", h.strip.state.buffer)
        assertEquals("a|bc", h.editor.display)
    }

    @Test
    fun japaneseKeepsTheCompositionWhenTheEditorReportsNoOffsets() {
        val h = japanese(FakeEditor(reportsOffsets = false).apply { setText("abc") })
        h.type("ni")
        h.moveCursor(1)
        assertEquals("に", h.strip.state.buffer)
        h.editor.select(0, 2)
        h.session.onSelectionChanged(1, 1, 0, 2)
        assertEquals("", h.strip.state.buffer)
    }

    @Test
    fun japaneseTypesPlainLettersInPasswordFields() {
        val h = japanese(FakeEditor(inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD))
        h.type("ni")
        h.longPress('n')
        assertEquals("niN|", h.editor.display)
        assertEquals("", h.strip.state.buffer)
    }

    // ---- Korean ----

    @Test
    fun koreanComposesHangulAndSpaceCommitsItWithASpace() {
        val h = korean()
        h.type("dkssud")
        assertEquals("한", h.strip.state.modeLabel)
        assertEquals("안녕", h.strip.state.buffer)
        assertEquals(listOf("안녕", "안녕하세요"), h.strip.texts)
        h.strip.pageStart = 1
        h.space()
        assertEquals("안녕 |", h.editor.display)
    }

    @Test
    fun koreanEnterCommitsTheHangulAndAPickCommitsTheWord() {
        val h = korean()
        h.type("dkssud")
        h.enter()
        h.type("dkssud")
        h.pick(1)
        assertEquals("안녕안녕하세요|", h.editor.display)
    }

    @Test
    fun koreanShiftOrLongPressGivesTheDoubledConsonant() {
        val h = korean()
        h.tap(SessionHarness.keyOf('r'), shift = true)
        h.type("k")
        assertEquals("까", h.strip.state.buffer)
        h.enter()

        h.longPress('r')
        h.type("k")
        assertEquals("까", h.strip.state.buffer)
        assertNotNull(h.strip.state.candidates.firstOrNull())
    }

    @Test
    fun englishAutoCapitaliseAlsoFollowsAChineseFullStop() {
        val h = english { preferences.englishAutoCapitalize = true; editor.setText("你好。") }
        h.type("ok")
        assertEquals("你好。Ok|", h.editor.display)
    }

    // ---- slides on the keyboard surface ----

    /** A slide as a P26 sends it: [count] arrows [gapMs] apart. Returns whether each was consumed. */
    private fun SessionHarness.slide(keyCode: Int, count: Int, gapMs: Long = 45): List<Boolean> =
        (1..count).map { surfaceKey(keyCode).also { advance(gapMs) } }

    @Test
    fun reducedSwipeIgnoresAGrazeButKeepsTheWholeOfASlide() {
        val h = english { editor.setText("abcdefgh", cursor = 4) }
        h.advance(2_000)
        // A lone arrow is a graze: nothing moves.
        assertEquals(listOf(true), h.slide(KeyEvent.KEYCODE_DPAD_RIGHT, 1))
        assertEquals("abcd|efgh", h.editor.display)
        // A slide moves as far as it has arrows; the held-back first arrow counts once the second comes.
        h.advance(1_000)
        assertEquals(List(3) { true }, h.slide(KeyEvent.KEYCODE_DPAD_RIGHT, 3))
        assertEquals("abcdefg|h", h.editor.display)
        // A flick, 17 ms apart, is a slide too.
        h.advance(1_000)
        h.slide(KeyEvent.KEYCODE_DPAD_UP, 2, gapMs = 17)
        assertEquals(listOf("RIGHT", "RIGHT", "RIGHT", "UP", "UP"), h.editor.events)
    }

    @Test
    fun slidesAfterAPauseStartOver() {
        val h = english { editor.setText("abcdefgh", cursor = 4) }
        h.advance(2_000)
        h.surfaceKey(KeyEvent.KEYCODE_DPAD_LEFT)
        h.advance(SurfaceGestureGate.RUN_GAP_MS + 1)
        h.surfaceKey(KeyEvent.KEYCODE_DPAD_LEFT)
        h.advance(SurfaceGestureGate.RUN_GAP_MS + 1)
        // Arrows in another direction do not finish a slide either.
        h.surfaceKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        h.advance(40)
        h.surfaceKey(KeyEvent.KEYCODE_DPAD_LEFT)
        assertEquals("abcd|efgh", h.editor.display)
    }

    @Test
    fun reducedSwipeIsIgnoredRightAfterAKeyPressAndWhileAKeyIsHeld() {
        val h = english { editor.setText("abcdefgh", cursor = 4) }
        h.advance(2_000)
        h.down(KeyEvent.KEYCODE_DEL)
        assertEquals(List(5) { true }, h.slide(KeyEvent.KEYCODE_DPAD_RIGHT, 5, gapMs = 3))
        h.up(KeyEvent.KEYCODE_DEL)
        h.advance(100)
        h.slide(KeyEvent.KEYCODE_DPAD_RIGHT, 3, gapMs = 20)
        assertEquals("abc|efgh", h.editor.display)
        // After the quiet time a slide needs two arrows again.
        h.advance(SurfaceSensitivity.NORMAL.quietMs)
        h.slide(KeyEvent.KEYCODE_DPAD_RIGHT, 1)
        assertEquals("abc|efgh", h.editor.display)
        h.slide(KeyEvent.KEYCODE_DPAD_RIGHT, 1)
        assertEquals("abcef|gh", h.editor.display)
    }

    @Test
    fun higherSwipeSensitivityCountsSlidesSoonerAfterTyping() {
        val high = english { editor.setText("abcdefgh", cursor = 4); preferences.surfaceSensitivity = SurfaceSensitivity.HIGH }
        high.advance(2_000)
        high.type("x")
        high.advance(SurfaceSensitivity.HIGH.quietMs)
        high.slide(KeyEvent.KEYCODE_DPAD_RIGHT, 1)
        assertEquals("abcdx|efgh", high.editor.display)
        high.slide(KeyEvent.KEYCODE_DPAD_RIGHT, 1)
        assertEquals("abcdxef|gh", high.editor.display)

        val highest = english { editor.setText("abcdefgh", cursor = 4); preferences.surfaceSensitivity = SurfaceSensitivity.HIGHEST }
        highest.advance(2_000)
        highest.type("x")
        // Still nothing within the quiet time, but after it a single arrow counts.
        highest.slide(KeyEvent.KEYCODE_DPAD_RIGHT, 1, gapMs = SurfaceSensitivity.HIGHEST.quietMs + 1)
        assertEquals("abcdx|efgh", highest.editor.display)
        highest.advance(SurfaceGestureGate.RUN_GAP_MS)
        highest.slide(KeyEvent.KEYCODE_DPAD_RIGHT, 1)
        assertEquals("abcdxe|fgh", highest.editor.display)
    }

    @Test
    fun reducedSwipeIsIgnoredWhileAnyProfileIsComposing() {
        val wubi = wubi()
        wubi.type("bs")
        wubi.advance(2_000)
        assertEquals(List(5) { true }, wubi.slide(KeyEvent.KEYCODE_DPAD_RIGHT, 5))
        assertEquals("bs", wubi.strip.state.buffer)

        val japanese = japanese()
        japanese.type("ko")
        japanese.advance(2_000)
        assertEquals(List(5) { true }, japanese.slide(KeyEvent.KEYCODE_DPAD_UP, 5))
        assertEquals("こ", japanese.strip.state.buffer)
        assertEquals("|", japanese.editor.display)
    }

    @Test
    fun aSlideDownOpensAndClosesTheSymbolPanelOncePerSlide() {
        val h = english { editor.setText("abc") }
        h.advance(2_000)
        // A lone arrow is a graze.
        h.slide(KeyEvent.KEYCODE_DPAD_DOWN, 1)
        assertFalse(h.strip.toolbar.panelOpen)
        h.advance(1_000)
        assertEquals(List(3) { true }, h.slide(KeyEvent.KEYCODE_DPAD_DOWN, 3))
        assertTrue(h.strip.toolbar.panelOpen)
        h.advance(1_000)
        h.slide(KeyEvent.KEYCODE_DPAD_DOWN, 2, gapMs = 17)
        assertFalse(h.strip.toolbar.panelOpen)
        assertEquals("abc|", h.editor.display)
        assertEquals(emptyList<String>(), h.editor.events)
    }

    @Test
    fun aSlideDownOpensThePanelWhileComposingAndSettlesTheLettersFirst() {
        val h = japanese()
        h.type("ko")
        h.advance(2_000)
        h.slide(KeyEvent.KEYCODE_DPAD_DOWN, 2)
        assertTrue(h.strip.toolbar.panelOpen)
        assertEquals("", h.strip.state.buffer)
        assertEquals("こ|", h.editor.display)
    }

    @Test
    fun aSlideDownFollowsTheSwipeSetting() {
        val device = english { preferences.surfaceGesture = SurfaceGesture.DEVICE }
        device.advance(2_000)
        assertTrue(device.surfaceKey(KeyEvent.KEYCODE_DPAD_DOWN))
        assertTrue(device.strip.toolbar.panelOpen)
        device.advance(20)
        device.surfaceKey(KeyEvent.KEYCODE_DPAD_DOWN)
        assertTrue(device.strip.toolbar.panelOpen)

        val off = english { preferences.surfaceGesture = SurfaceGesture.OFF }
        off.advance(2_000)
        off.slide(KeyEvent.KEYCODE_DPAD_DOWN, 3)
        assertFalse(off.strip.toolbar.panelOpen)

        // Not within the quiet time after a key, so typing cannot open it.
        val reduced = english()
        reduced.advance(2_000)
        reduced.type("a")
        reduced.slide(KeyEvent.KEYCODE_DPAD_DOWN, 2, gapMs = 20)
        assertFalse(reduced.strip.toolbar.panelOpen)
    }

    @Test
    fun aSlideLeftDeletesOneWordPerSlide() {
        val h = english { editor.setText("hello big world") }
        h.advance(2_000)
        // A graze deletes nothing.
        h.slide(KeyEvent.KEYCODE_DPAD_LEFT, 1)
        assertEquals("hello big world|", h.editor.display)
        h.advance(1_000)
        assertEquals(List(4) { true }, h.slide(KeyEvent.KEYCODE_DPAD_LEFT, 4))
        assertEquals("hello big |", h.editor.display)
        h.advance(1_000)
        h.slide(KeyEvent.KEYCODE_DPAD_LEFT, 3)
        assertEquals("hello |", h.editor.display)
        assertEquals(listOf("DELETE_WORD", "DELETE_WORD"), h.editor.events)
    }

    @Test
    fun aSlideLeftDeletesTheSelectionOrWhatIsComposing() {
        val h = english { editor.setText("hello world") }
        h.editor.select(2, 8)
        h.advance(2_000)
        h.slide(KeyEvent.KEYCODE_DPAD_LEFT, 2)
        assertEquals("he|rld", h.editor.display)

        val japanese = japanese(FakeEditor().apply { setText("abc ") })
        japanese.type("ko")
        japanese.advance(2_000)
        japanese.slide(KeyEvent.KEYCODE_DPAD_LEFT, 2)
        assertEquals("", japanese.strip.state.buffer)
        assertEquals("abc |", japanese.editor.display)
    }

    @Test
    fun aSlideLeftFollowsTheSwipeSetting() {
        val device = english { editor.setText("one two"); preferences.surfaceGesture = SurfaceGesture.DEVICE }
        device.advance(2_000)
        assertTrue(device.surfaceKey(KeyEvent.KEYCODE_DPAD_LEFT))
        device.advance(40)
        device.surfaceKey(KeyEvent.KEYCODE_DPAD_LEFT)
        assertEquals("one |", device.editor.display)

        val off = english { editor.setText("one two"); preferences.surfaceGesture = SurfaceGesture.OFF }
        off.advance(2_000)
        off.slide(KeyEvent.KEYCODE_DPAD_LEFT, 3)
        assertEquals("one two|", off.editor.display)

        val reduced = english { editor.setText("one two") }
        reduced.advance(2_000)
        reduced.type("s")
        reduced.slide(KeyEvent.KEYCODE_DPAD_LEFT, 2, gapMs = 20)
        assertEquals("one twos|", reduced.editor.display)
    }

    @Test
    fun holdingShiftWhileSlidingSelectsAndLeavesShiftAsItWas() {
        val h = english { editor.setText("hello world", cursor = 5) }
        h.advance(2_000)
        h.holdingShift {
            h.slide(KeyEvent.KEYCODE_DPAD_LEFT, 3)
            h.advance(1_000)
            h.slide(KeyEvent.KEYCODE_DPAD_RIGHT, 2)
        }
        assertEquals(listOf("SHIFT+LEFT", "SHIFT+LEFT", "SHIFT+LEFT", "SHIFT+RIGHT", "SHIFT+RIGHT"), h.editor.events)
        assertEquals("hell[o] world", h.editor.display)
        assertEquals(ShiftLatch.State.OFF, h.strip.toolbar.shift)
        // A plain slide afterwards moves the cursor again.
        h.advance(1_000)
        h.slide(KeyEvent.KEYCODE_DPAD_RIGHT, 2)
        assertEquals("hello |world", h.editor.display)
    }

    @Test
    fun aOneShotShiftSelectsAndThenTheNextLetterIsNotACapital() {
        val h = english { editor.setText("hello world", cursor = 5) }
        h.advance(2_000)
        h.shiftTap()
        h.slide(KeyEvent.KEYCODE_DPAD_LEFT, 2)
        h.advance(1_000)
        h.slide(KeyEvent.KEYCODE_DPAD_LEFT, 3)
        assertEquals("[hello] world", h.editor.display)
        h.advance(1_000)
        h.type("j")
        assertEquals("j| world", h.editor.display)
        assertEquals(ShiftLatch.State.OFF, h.strip.toolbar.shift)
    }

    @Test
    fun aLockedShiftSelectsAndStaysLocked() {
        val h = english { editor.setText("hello", cursor = 5) }
        h.advance(2_000)
        h.shiftTap()
        h.shiftTap()
        assertEquals(ShiftLatch.State.LOCK, h.strip.toolbar.shift)
        h.slide(KeyEvent.KEYCODE_DPAD_LEFT, 2)
        assertEquals("hel[lo]", h.editor.display)
        h.advance(1_000)
        h.type("j")
        assertEquals("helJ|", h.editor.display)
        assertEquals(ShiftLatch.State.LOCK, h.strip.toolbar.shift)
    }

    @Test
    fun shiftSlidesSelectInEverySettingButOffAndNotWhileComposing() {
        val device = english { editor.setText("hello", cursor = 5); preferences.surfaceGesture = SurfaceGesture.DEVICE }
        device.advance(2_000)
        device.holdingShift { assertTrue(device.surfaceKey(KeyEvent.KEYCODE_DPAD_LEFT)) }
        assertEquals("hell[o]", device.editor.display)

        val off = english { editor.setText("hello", cursor = 5); preferences.surfaceGesture = SurfaceGesture.OFF }
        off.advance(2_000)
        off.holdingShift { off.slide(KeyEvent.KEYCODE_DPAD_LEFT, 3) }
        assertEquals("hello|", off.editor.display)
        // Nothing was selected, so lifting Shift was a tap.
        assertEquals(ShiftLatch.State.ONCE, off.strip.toolbar.shift)

        val composing = japanese()
        composing.type("ko")
        composing.advance(2_000)
        composing.holdingShift { composing.slide(KeyEvent.KEYCODE_DPAD_LEFT, 3) }
        assertEquals("こ", composing.strip.state.buffer)
        assertEquals(emptyList<String>(), composing.editor.events)
    }

    @Test
    fun swipeOffIgnoresEverythingAndDeviceIgnoresNothing() {
        val off = english { preferences.surfaceGesture = SurfaceGesture.OFF }
        off.advance(5_000)
        assertEquals(List(6) { true }, (1..6).map { off.surfaceKey(KeyEvent.KEYCODE_DPAD_UP).also { off.advance(20) } })

        val device = japanese().also { it.preferences.surfaceGesture = SurfaceGesture.DEVICE }
        device.type("ko")
        assertFalse(device.surfaceKey(KeyEvent.KEYCODE_DPAD_UP))
        assertEquals("こ|", device.editor.display)
    }

    @Test
    fun theXLayerArrowsAreNotAffectedByTheSwipeSetting() {
        val h = wubi { editor.setText("abc"); preferences.surfaceGesture = SurfaceGesture.OFF }
        h.down(KeyEvent.KEYCODE_X)
        h.advance(300)
        h.tap(KeyEvent.KEYCODE_J)
        h.up(KeyEvent.KEYCODE_X)
        assertEquals("ab|c", h.editor.display)
    }
}
