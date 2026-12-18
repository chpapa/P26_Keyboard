package com.passport.wubi86

import android.view.KeyEvent
import com.passport.quickcore.Candidate
import com.passport.quickcore.CompositionEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Titan 2 Elite mode: Sym, Shift+letter, Alt symbols and the panel without a letter page. */
class TitanSessionTest {
    private val quickEngine = object : CompositionEngine {
        private val table = mapOf("of" to listOf("你"))
        override fun candidates(raw: String, leftContext: String?): List<Candidate> =
            table[raw].orEmpty().map { Candidate(it, consumed = raw.length) }
        override fun onPicked(raw: String, picked: Candidate, leftContext: String?) = Unit
        override fun onRawCommitted(raw: String) = Unit
        override fun onUndo() = Unit
    }

    private fun quick(mode: DeviceMode = DeviceMode.TITAN) = SessionHarness(InputProfile.CHINESE_HK) {
        dictionaries.quick = quickEngine
        preferences.deviceMode = mode
    }

    private fun wubi(mode: DeviceMode = DeviceMode.TITAN) = SessionHarness(InputProfile.CHINESE) {
        dictionaries.wubi = DictionaryParser.parse("bs,阿\n")
        preferences.deviceMode = mode
    }

    private val sym = KeyEvent.KEYCODE_SYM
    private val fn = KeyEvent.KEYCODE_PICTSYMBOLS
    private val shiftLeft = KeyEvent.KEYCODE_SHIFT_LEFT
    private val shiftRight = KeyEvent.KEYCODE_SHIFT_RIGHT
    private val alt = KeyEvent.KEYCODE_ALT_LEFT
    private val a = KeyEvent.KEYCODE_A

    private fun SessionHarness.key(code: Int, down: Boolean, shift: Boolean = false, alt: Boolean = false, altChar: Int = 0) =
        if (down) session.onKeyDown(KeyInput(code, now, shift = shift, alt = alt, altChar = altChar))
        else session.onKeyUp(KeyInput(code, now, shift = shift, alt = alt, altChar = altChar))

    private fun SessionHarness.press(code: Int, shift: Boolean = false, alt: Boolean = false, altChar: Int = 0): Boolean {
        val consumed = key(code, true, shift, alt, altChar)
        advance(40)
        key(code, false, shift, alt, altChar)
        advance(60)
        return consumed
    }

    @Test
    fun theToolbarCarriesTheDeviceMode() {
        assertEquals(DeviceMode.TITAN, quick().strip.toolbar.deviceMode)
        assertEquals(DeviceMode.P26, quick(DeviceMode.P26).strip.toolbar.deviceMode)
    }

    @Test
    fun symOpensThePanelAndALaterSymClosesIt() {
        val h = quick()
        assertTrue(h.press(sym))
        assertTrue(h.strip.toolbar.panelOpen)
        assertTrue(h.press(sym))
        assertFalse(h.strip.toolbar.panelOpen)
        assertFalse(h.strip.toolbar.emojiOpen)
    }

    @Test
    fun fnOpensTheEmojiPaneInPlaceOfThePanelAndAgainClosesIt() {
        val h = quick()
        h.press(sym)
        assertTrue(h.press(fn))
        assertFalse(h.strip.toolbar.panelOpen)
        assertTrue(h.strip.toolbar.emojiOpen)
        h.press(fn)
        assertFalse(h.strip.toolbar.emojiOpen)
    }

    @Test
    fun symAndFnAreLeftToTheSystemOnTheP26() {
        val h = quick(DeviceMode.P26)
        assertFalse(h.press(fn))
        assertFalse(h.strip.toolbar.emojiOpen)
    }

    @Test
    fun symCommitsWhatIsComposingBeforeThePanelOpens() {
        val h = quick()
        h.type("of")
        h.press(sym)
        assertEquals("of|", h.editor.display)
        assertTrue(h.strip.toolbar.panelOpen)
    }

    @Test
    fun symIsLeftToTheSystemOnTheP26() {
        val h = quick(DeviceMode.P26)
        assertFalse(h.press(sym))
        assertFalse(h.strip.toolbar.panelOpen)
    }

    @Test
    fun theTitanPanelHasTwoPagesOnly() {
        val h = quick()
        h.press(sym)
        h.session.onSymbolPanelPage()
        assertEquals(1, h.strip.toolbar.panelPage)
        h.session.onSymbolPanelPage()
        assertEquals(0, h.strip.toolbar.panelPage)
    }

    @Test
    fun theP26PanelStillReachesTheLetterPage() {
        val h = quick(DeviceMode.P26)
        h.session.onSymbolPanelToggle()
        h.session.onSymbolPanelPage()
        h.session.onSymbolPanelPage()
        assertEquals(SymbolPanelLayout.LETTER_PAGE, h.strip.toolbar.panelPage)
    }

    @Test
    fun heldShiftMakesAQuickLetterACapital() {
        val h = quick()
        h.key(shiftLeft, down = true, shift = true)
        h.press(SessionHarness.keyOf('h'), shift = true)
        h.key(shiftLeft, down = false)
        h.type("i")
        assertEquals("{Hi}|", h.editor.display)
    }

    @Test
    fun theRightShiftIsConsumedAndCapitalisesToo() {
        val h = quick()
        assertTrue(h.key(shiftRight, down = true))
        h.press(SessionHarness.keyOf('h'))
        assertTrue(h.key(shiftRight, down = false))
        assertEquals("{H}|", h.editor.display)
    }

    @Test
    fun aTappedShiftCapitalisesOnlyTheNextLetter() {
        val h = quick()
        assertFalse(h.press(shiftLeft))
        h.type("hi")
        assertEquals("{Hi}|", h.editor.display)
    }

    @Test
    fun aTappedShiftTappedAgainIsCancelled() {
        val h = quick()
        h.press(shiftLeft)
        h.press(shiftLeft)
        h.type("of")
        assertEquals("{of}|", h.editor.display)
    }

    @Test
    fun heldAltTypesTheKeycapSymbolAfterWhatIsComposing() {
        val h = quick()
        h.type("of")
        assertTrue(h.press(a, alt = true, altChar = '*'.code))
        assertEquals("of*|", h.editor.display)
    }

    @Test
    fun aTappedAltAppliesToTheNextKeyOnly() {
        val h = wubi()
        h.press(alt)
        assertTrue(h.press(a, altChar = '*'.code))
        assertEquals("*|", h.editor.display)
        h.type("bs")
        h.space()
        assertEquals("*阿|", h.editor.display)
    }

    @Test
    fun altTypesTheKeycapSymbolWhileThePanelIsOpen() {
        val h = quick()
        h.press(sym)
        h.press(a, alt = true, altChar = '*'.code)
        assertEquals("*|", h.editor.display)
    }

    @Test
    fun altIsIgnoredOnTheP26() {
        val h = wubi(DeviceMode.P26)
        h.press(alt)
        h.press(a, altChar = '*'.code)
        assertEquals("a", h.strip.state.buffer)
    }

    @Test
    fun changingTheDeviceClosesThePanes() {
        val h = quick()
        h.press(sym)
        h.preferences.deviceMode = DeviceMode.P26
        h.session.onDeviceModeChanged()
        assertFalse(h.strip.toolbar.panelOpen)
        assertEquals(DeviceMode.P26, h.strip.toolbar.deviceMode)
    }

    @Test
    fun suggestsTheTitanFromItsModelName() {
        assertEquals(DeviceMode.TITAN, DeviceMode.suggestFor("Titan_2"))
        assertEquals(DeviceMode.P26, DeviceMode.suggestFor("Xelex10_Ultra"))
        assertEquals(DeviceMode.P26, DeviceMode.suggestFor(null))
    }
}
