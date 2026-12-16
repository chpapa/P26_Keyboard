package com.passport.wubi86

import android.text.InputType
import android.view.KeyEvent
import com.passport.quickcore.Candidate
import com.passport.quickcore.CompositionEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The button row (Shift, punctuation, mode switch) and the symbol panel, in each profile. */
class ToolbarSessionTest {
    private val quickEngine = object : CompositionEngine {
        private val table = mapOf("of" to listOf("你", "煲"), "ofvd" to listOf("你好"), "vd" to listOf("好"))
        val log = mutableListOf<String>()

        override fun candidates(raw: String, leftContext: String?): List<Candidate> =
            (raw.length downTo 1).flatMap { length ->
                table[raw.take(length)].orEmpty().map { Candidate(it, consumed = length) }
            }

        override fun onPicked(raw: String, picked: Candidate, leftContext: String?) { log += "picked ${picked.text}" }
        override fun onRawCommitted(raw: String) { log += "raw $raw" }
        override fun onUndo() { log += "undo" }
    }

    private fun quick(
        editor: FakeEditor = FakeEditor(),
        policy: FieldPolicy = FieldPolicy.TEXT,
        configure: SessionHarness.() -> Unit = {},
    ) = SessionHarness(InputProfile.CHINESE_HK, editor, policy) {
        dictionaries.quick = quickEngine
        configure()
    }

    private fun wubi() = SessionHarness(InputProfile.CHINESE) {
        dictionaries.wubi = DictionaryParser.parse("bs,阿\nab,乙,丙\nb,不\n")
    }

    private fun english(configure: SessionHarness.() -> Unit = {}) = SessionHarness(InputProfile.ENGLISH) {
        preferences.englishSuggestions = false
        configure()
    }

    private fun japanese() = SessionHarness(InputProfile.JAPANESE) {
        dictionaries.language[DictionaryKind.JAPANESE] = DictionaryKind.JAPANESE.parse("にほん,日本,二本")
    }

    private val q = KeyEvent.KEYCODE_Q
    private val z = KeyEvent.KEYCODE_Z
    private val x = KeyEvent.KEYCODE_X

    // ---- Shift ----

    @Test
    fun quickShiftShowsACapitalOnKeyDownAndThenTurnsOff() {
        val h = quick()
        h.shiftTap()
        assertEquals(ShiftLatch.State.ONCE, h.strip.toolbar.shift)
        h.down(SessionHarness.keyOf('h'))
        assertEquals("{H}|", h.editor.display)
        assertEquals(ShiftLatch.State.OFF, h.strip.toolbar.shift)
        h.advance(40)
        h.up(SessionHarness.keyOf('h'))
        assertEquals("{H}|", h.editor.display)
        h.type("i")
        assertEquals("{Hi}|", h.editor.display)
    }

    @Test
    fun quickShiftedLetterStaysCapitalWhenTheNextKeyGoesDownFirst() {
        val h = quick()
        h.shiftTap()
        h.down(SessionHarness.keyOf('h'))
        h.advance(20)
        h.down(SessionHarness.keyOf('i'))
        assertEquals("{Hi}|", h.editor.display)
        h.up(SessionHarness.keyOf('h'))
        h.up(SessionHarness.keyOf('i'))
        assertEquals("{Hi}|", h.editor.display)
    }

    @Test
    fun quickCapsLockCapitalisesEveryLetterUntilShiftIsTappedAgain() {
        val h = quick()
        h.shiftTap()
        h.advance(100)
        h.shiftTap()
        assertEquals(ShiftLatch.State.LOCK, h.strip.toolbar.shift)
        h.type("ofz")
        assertEquals("{OFZ}|", h.editor.display)
        h.shiftTap()
        assertEquals(ShiftLatch.State.OFF, h.strip.toolbar.shift)
        h.type("a")
        assertEquals("{OFZa}|", h.editor.display)
    }

    @Test
    fun quickShiftAppliesToZAndXWhichAppearOnRelease() {
        val h = quick()
        h.shiftTap()
        h.tap(z)
        assertEquals("{Z}|", h.editor.display)
        h.shiftTap()
        h.tap(x)
        assertEquals("{ZX}|", h.editor.display)
        assertEquals(ShiftLatch.State.OFF, h.strip.toolbar.shift)
    }

    @Test
    fun quickShiftInAFieldThatDoesNotComposeTypesACapitalDirectly() {
        val h = quick(FakeEditor(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD), FieldPolicy.DIRECT)
        h.shiftTap()
        h.type("ab")
        assertEquals("Ab|", h.editor.display)
    }

    @Test
    fun shiftDoesNotChangeZLayerSymbolsAndIsNotUsedUpByThem() {
        val h = quick()
        h.shiftTap()
        h.withZ(q)
        assertEquals("1|", h.editor.display)
        assertEquals(ShiftLatch.State.ONCE, h.strip.toolbar.shift)
    }

    @Test
    fun englishShiftCapitalisesOneLetter() {
        val h = english()
        h.shiftTap()
        h.type("ab")
        assertEquals("Ab|", h.editor.display)
        assertEquals(ShiftLatch.State.OFF, h.strip.toolbar.shift)
    }

    @Test
    fun wubiShiftCommitsTheBufferAndTypesAnEnglishCapital() {
        val h = wubi()
        h.type("b")
        h.shiftTap()
        h.type("a")
        assertEquals("不A|", h.editor.display)
        assertEquals("", h.strip.state.buffer)
        h.type("b")
        assertEquals("b", h.strip.state.buffer)
    }

    @Test
    fun finishingInputDropsAOneShotShiftButKeepsCapsLock() {
        val h = english()
        h.shiftTap()
        h.session.onFinishInput()
        assertEquals(ShiftLatch.State.OFF, h.strip.toolbar.shift)
        h.shiftTap()
        h.shiftTap()
        h.session.onFinishInput()
        assertEquals(ShiftLatch.State.LOCK, h.strip.toolbar.shift)
    }

    // ---- punctuation keys ----

    @Test
    fun quickPunctuationCommitsTheLettersAsTypedThenThePlainCharacter() {
        val h = quick()
        h.type("of")
        h.punctuation(",")
        assertEquals("of,|", h.editor.display)
        assertFalse(h.session.quickComposing)
        assertEquals(listOf("raw of"), quickEngine.log)
    }

    @Test
    fun quickPunctuationStaysAsciiWithFullWidthAndAutoSpaceOn() {
        val h = quick {
            preferences.quickFullwidthPunctuation = true
            preferences.quickAutoSpace = true
        }
        h.type("of")
        h.pick(0)
        listOf(",", "'", ":", "!", "?", ".").forEach(h::punctuation)
        assertEquals("你,':!?.|", h.editor.display)
    }

    @Test
    fun quickPunctuationEndsTheUndoOfAPick() {
        val h = quick()
        h.type("of")
        h.pick(0)
        h.punctuation("!")
        h.backspace()
        assertEquals("你|", h.editor.display)
        h.backspace()
        assertEquals("|", h.editor.display)
        assertFalse(quickEngine.log.contains("undo"))
    }

    @Test
    fun wubiPunctuationCommitsTheFirstCandidateThenThePlainCharacter() {
        val h = wubi()
        h.type("bs")
        h.punctuation("?")
        assertEquals("阿?|", h.editor.display)
        assertEquals("", h.strip.state.buffer)
    }

    @Test
    fun englishPunctuationIsTypedAsItIs() {
        val h = english()
        h.type("ok")
        h.punctuation(".")
        h.punctuation("'")
        assertEquals("ok.'|", h.editor.display)
    }

    @Test
    fun japanesePunctuationCommitsTheReadingFirst() {
        val h = japanese()
        h.type("ni")
        h.punctuation(":")
        assertEquals("に:|", h.editor.display)
    }

    @Test
    fun modeSwitchKeyTogglesLikeZSpaceAndCommitsWhatIsComposing() {
        val h = quick()
        h.type("of")
        h.session.onToolbarModeSwitch()
        assertEquals("of|", h.editor.display)
        assertEquals("EN", h.strip.state.modeLabel)
        h.session.onToolbarModeSwitch()
        assertEquals("速", h.strip.state.modeLabel)

        val w = wubi()
        w.session.onToolbarModeSwitch()
        assertEquals("EN", w.strip.state.modeLabel)
    }

    // ---- symbol panel ----

    @Test
    fun openingThePanelCommitsTheComposingLetters() {
        val h = quick()
        h.type("of")
        h.symbolsKey()
        assertEquals("of|", h.editor.display)
        assertEquals(ToolbarState(panelOpen = true, panelPage = 0), h.strip.toolbar)

        val w = wubi()
        w.type("bs")
        w.symbolsKey()
        assertEquals("阿|", w.editor.display)
        assertTrue(w.strip.toolbar.panelOpen)
    }

    @Test
    fun hardwareLettersTypeThePanelSymbolAndBothEventsAreConsumed() {
        for (h in listOf(quick(), wubi(), english(), japanese())) {
            h.symbolsKey()
            assertTrue(h.down(q))
            h.advance(40)
            assertTrue(h.up(q))
            h.type("gk")
            assertEquals("0/'|", h.editor.display)
            assertEquals("", h.strip.state.buffer)
            assertTrue(h.strip.state.candidates.isEmpty())
        }
    }

    @Test
    fun panelLettersIgnoreTheZLayerTheXLayerAndLongPress() {
        val h = quick()
        h.symbolsKey()
        h.withZ(q)
        assertEquals("*0|", h.editor.display)
        assertEquals(null, h.strip.fnHint)
        h.down(x)
        h.advance(600)
        h.tap(SessionHarness.keyOf('a'))
        h.up(x)
        assertEquals("*07#|", h.editor.display)
        assertFalse(h.strip.xHint)
        assertTrue(h.editor.events.isEmpty())
        h.longPress('s')
        assertEquals("*07#4|", h.editor.display)
    }

    @Test
    fun aRepeatedPanelKeyTypesOnceAndIsConsumed() {
        val h = english()
        h.symbolsKey()
        h.down(q)
        assertTrue(h.down(q, repeatCount = 1))
        assertTrue(h.down(q, repeatCount = 2))
        h.up(q)
        assertEquals("0|", h.editor.display)
    }

    @Test
    fun theSecondPageTypesItsOwnSymbols() {
        val h = quick()
        h.symbolsKey()
        h.panelPage()
        assertEquals(1, h.strip.toolbar.panelPage)
        h.type("zxs")
        assertEquals("¥€÷|", h.editor.display)
        h.panelPage()
        h.panelPage()
        assertEquals(0, h.strip.toolbar.panelPage)
        h.type("z")
        assertEquals("¥€÷*|", h.editor.display)
    }

    @Test
    fun theLetterPageTypesPlainLettersInEveryProfile() {
        for (h in listOf(quick(), wubi(), english())) {
            h.symbolsKey()
            h.panelPage()
            h.panelPage()
            assertEquals(SymbolPanelLayout.LETTER_PAGE, h.strip.toolbar.panelPage)
            h.panelTouch(SessionHarness.keyOf('p'))
            h.panelTouch(SessionHarness.keyOf('w'))
            h.type("d")
            assertEquals("pwd|", h.editor.display)
        }
    }

    @Test
    fun theLetterPageTakesTheOnScreenShift() {
        val h = english()
        h.symbolsKey()
        h.panelPage()
        h.panelPage()
        h.shiftTap()
        h.panelTouch(SessionHarness.keyOf('a'))
        h.panelTouch(SessionHarness.keyOf('b'))
        assertEquals("Ab|", h.editor.display)
        assertEquals(ShiftLatch.State.OFF, h.strip.toolbar.shift)
    }

    @Test
    fun theLetterPageHasBackspaceAndEnter() {
        val h = english()
        h.editor.hasEditorAction = true
        h.symbolsKey()
        h.panelPage()
        h.panelPage()
        h.panelTouch(SessionHarness.keyOf('a'))
        h.panelTouch(SessionHarness.keyOf('b'))
        h.panelTouch(KeyEvent.KEYCODE_DEL)
        assertEquals("a|", h.editor.display)
        h.panelTouch(KeyEvent.KEYCODE_ENTER)
        assertEquals(listOf("action"), h.editor.events)
    }

    @Test
    fun panelSymbolsAreNeverFullWidthOrSpaced() {
        val h = quick {
            preferences.quickFullwidthPunctuation = true
            preferences.quickAutoSpace = true
        }
        h.type("of")
        h.pick(0)
        h.symbolsKey()
        h.type("hqt")
        assertEquals("你:0(|", h.editor.display)
    }

    @Test
    fun touchingAPanelKeyTypesTheSameAsItsHardwareKey() {
        val h = wubi()
        h.symbolsKey()
        h.panelTouch(SessionHarness.keyOf('b'))
        h.panelTouch(KeyEvent.KEYCODE_SPACE)
        h.panelPage()
        h.panelTouch(SessionHarness.keyOf('b'))
        assertEquals("@ ¡|", h.editor.display)
    }

    @Test
    fun spaceEnterAndBackspaceKeepTheirMeaningWhileThePanelIsOpen() {
        val h = english()
        h.symbolsKey()
        h.type("q")
        h.space()
        h.type("w")
        h.enter()
        h.type("e")
        assertEquals("0 1\n2|", h.editor.display)
        h.backspace()
        h.backspace()
        assertEquals("0 1|", h.editor.display)
        assertTrue(h.strip.toolbar.panelOpen)
    }

    @Test
    fun thePanelStaysOpenUntilItsKeyIsTappedAgain() {
        val h = quick()
        h.symbolsKey()
        h.panelPage()
        h.type("q")
        assertTrue(h.strip.toolbar.panelOpen)
        h.symbolsKey()
        assertEquals(ToolbarState(), h.strip.toolbar)
        h.type("of")
        assertEquals("~{of}|", h.editor.display)
        assertEquals(listOf("你", "煲"), h.strip.texts)
        // Opening again starts on the first page.
        h.symbolsKey()
        assertEquals(0, h.strip.toolbar.panelPage)
    }

    @Test
    fun finishingInputOrHidingTheViewClosesThePanelOnPageOne() {
        val h = english()
        h.symbolsKey()
        h.panelPage()
        h.session.onFinishInput()
        assertEquals(ToolbarState(), h.strip.toolbar)

        h.session.onStartInput(hasTextInput = true)
        h.symbolsKey()
        h.panelPage()
        h.session.onFinishInputView()
        assertEquals(ToolbarState(), h.strip.toolbar)
        h.type("a")
        assertEquals("a|", h.editor.display)
    }

    @Test
    fun aLetterHeldWhileThePanelOpensLeaksNoKeyUp() {
        val h = quick()
        val a = SessionHarness.keyOf('a')
        h.down(a)
        assertEquals("{a}|", h.editor.display)
        h.symbolsKey()
        assertEquals("a|", h.editor.display)
        h.advance(40)
        assertTrue(h.up(a))
        assertEquals("a|", h.editor.display)
    }

    @Test
    fun aPanelKeyHeldWhileThePanelClosesLeaksNoKeyUp() {
        val h = english()
        h.symbolsKey()
        h.down(q)
        h.symbolsKey()
        assertTrue(h.up(q))
        assertEquals("0|", h.editor.display)
        h.type("q")
        assertEquals("0q|", h.editor.display)
    }

    @Test
    fun shiftIsNotUsedUpByPanelSymbols() {
        val h = english()
        h.shiftTap()
        h.symbolsKey()
        h.type("q")
        h.symbolsKey()
        h.type("ab")
        assertEquals("0Ab|", h.editor.display)
    }

    // ---- candidate row ----

    @Test
    fun theStripStateSaysWhetherSomethingIsComposing() {
        val h = quick()
        assertFalse(h.strip.state.composing)
        h.type("q")
        assertTrue(h.strip.state.composing)
        assertTrue(h.strip.state.candidates.isEmpty())
        h.space()
        assertFalse(h.strip.state.composing)

        val w = wubi()
        w.type("b")
        assertTrue(w.strip.state.composing)
        w.space()
        assertFalse(w.strip.state.composing)
    }

    // ---- emoji pane ----

    @Test
    fun anEmojiCommitsTheComposingLettersAndIsTypedAsItIs() {
        val h = quick { preferences.quickAutoSpace = true; preferences.quickFullwidthPunctuation = true }
        h.type("of")
        h.emojiKey()
        // Opening the pane leaves the letters composing.
        assertEquals("{of}|", h.editor.display)
        h.emoji("😀")
        assertEquals("of😀|", h.editor.display)
        assertTrue(h.strip.toolbar.emojiOpen)

        val w = wubi()
        w.type("bs")
        w.emojiKey()
        w.emoji("👍🏽")
        assertEquals("阿👍🏽|", w.editor.display)
    }

    @Test
    fun hardwareKeysTypeAsUsualWhileTheEmojiPaneIsOpen() {
        val h = quick()
        h.emojiKey()
        h.type("of")
        assertEquals("{of}|", h.editor.display)
        assertEquals(listOf("你", "煲"), h.strip.texts)
        h.pick(0)
        h.backspace()
        assertEquals("{of}|", h.editor.display)
        assertTrue(h.strip.toolbar.emojiOpen)
    }

    @Test
    fun theEmojiPaneAndTheSymbolPanelReplaceEachOther() {
        val h = english()
        h.emojiKey()
        assertEquals(ToolbarState(emojiOpen = true), h.strip.toolbar)
        h.symbolsKey()
        assertEquals(ToolbarState(panelOpen = true), h.strip.toolbar)
        h.panelPage()
        h.emojiKey()
        assertEquals(ToolbarState(emojiOpen = true), h.strip.toolbar)
        h.type("q")
        assertEquals("q|", h.editor.display)
        h.emojiKey()
        assertEquals(ToolbarState(), h.strip.toolbar)
        // A late tap after the pane closed types nothing.
        h.emoji("😀")
        assertEquals("q|", h.editor.display)
    }

    @Test
    fun aSlideDownClosesTheEmojiPaneInsteadOfOpeningTheSymbolPanel() {
        val h = english { preferences.surfaceGesture = SurfaceGesture.DEVICE }
        h.advance(2_000)
        h.emojiKey()
        assertTrue(h.surfaceKey(KeyEvent.KEYCODE_DPAD_DOWN))
        assertEquals(ToolbarState(), h.strip.toolbar)
    }

    @Test
    fun finishingInputOrHidingTheViewClosesTheEmojiPane() {
        val h = english()
        h.emojiKey()
        h.session.onFinishInput()
        assertEquals(ToolbarState(), h.strip.toolbar)

        h.session.onStartInput(hasTextInput = true)
        h.emojiKey()
        h.session.onFinishInputView()
        assertEquals(ToolbarState(), h.strip.toolbar)
    }
}
