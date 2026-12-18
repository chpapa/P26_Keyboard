package com.passport.wubi86

import com.passport.quickcore.Candidate
import com.passport.quickcore.CompositionEngine

/** One hardware key event, reduced to what the session reads from it. */
data class KeyInput(
    /** Key code after [KeyMapper]. */
    val keyCode: Int,
    val eventTime: Long,
    val downTime: Long = eventTime,
    val repeatCount: Int = 0,
    val canceled: Boolean = false,
    val shift: Boolean = false,
    val unicodeChar: Int = 0,
    /** Key code as the device reported it. */
    val deviceKeyCode: Int = keyCode,
    /** An arrow key made by sliding on the keyboard surface, not by a key. */
    val surface: Boolean = false,
    /** Alt is held (Titan). */
    val alt: Boolean = false,
    /** What the key types with Alt, from the device's key character map; 0 if nothing. */
    val altChar: Int = 0,
)

/** What the candidate row shows. */
data class StripState(
    val modeLabel: String,
    val buffer: String,
    val candidates: List<Candidate>,
    val numbered: Boolean = false,
    /** Letters are composing in the text field, so the row stays even with no candidate to show. */
    val composing: Boolean = false,
)

/** What the button row, the symbol panel and the emoji pane show. [panelPage] counts from 0. */
data class ToolbarState(
    val shift: ShiftLatch.State = ShiftLatch.State.OFF,
    val panelOpen: Boolean = false,
    val panelPage: Int = 0,
    /** The emoji pane is open. It and the symbol panel are never open together. */
    val emojiOpen: Boolean = false,
    /** On the Titan there is no button row, and the panel has no letter page. */
    val deviceMode: DeviceMode = DeviceMode.P26,
)

/** The settings the session reads. [InputPreferences] is the real implementation. */
interface SessionPreferences {
    val profile: InputProfile
    val deviceMode: DeviceMode
    val englishSuggestions: Boolean
    val englishSpaceAfterCandidate: Boolean
    val englishQuickPeriod: Boolean
    val englishAutoCapitalize: Boolean
    val englishNextWord: Boolean
    val englishAutoCorrect: Boolean
    val quickLearning: Boolean
    val surfaceGesture: SurfaceGesture
    val surfaceSensitivity: SurfaceSensitivity
    val quickAutoSpace: Boolean
    val quickFullwidthPunctuation: Boolean
    fun snapshot(): KeyInterpreter.Config
    fun zCharacters(): Map<Int, String>
}

interface SessionDictionaries {
    fun wubiCandidates(code: String): List<Candidate>
    /** The current parsed list of [kind], or null if it cannot be loaded. */
    fun languageDictionary(kind: DictionaryKind): ParsedDictionary?
    /** The 速成 engine, or null while its data is still loading. */
    fun quickEngine(): CompositionEngine?
}

fun interface SessionScheduler {
    fun postDelayed(delayMs: Long, task: () -> Unit)
}

/** The candidate row, the button row and the symbol panel as the session see them. */
interface SessionView {
    /** Text of the first candidate on the page that is visible now, or null. */
    val currentPageFirst: String?
    /** Index in the whole candidate list of the item at [position] (from 0) on the visible page. */
    fun indexOnPage(position: Int): Int?
    /** Shows the next page of candidates, or the first page after the last. */
    fun showNextPage()
    /** Shows the previous page of candidates, or the last page before the first. */
    fun showPreviousPage()
    fun update(state: StripState)
    fun showFnHint(text: String?)
    fun showXHint(visible: Boolean)
    fun updateToolbar(state: ToolbarState)
}
