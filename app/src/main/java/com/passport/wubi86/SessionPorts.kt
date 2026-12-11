package com.passport.wubi86

import com.passport.quickcore.Candidate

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
)

/** What the candidate row shows. */
data class StripState(
    val modeLabel: String,
    val buffer: String,
    val candidates: List<Candidate>,
    val numbered: Boolean = false,
)

/** The settings the session reads. [InputPreferences] is the real implementation. */
interface SessionPreferences {
    val profile: InputProfile
    val englishSuggestions: Boolean
    val englishSpaceAfterCandidate: Boolean
    val englishQuickPeriod: Boolean
    val englishAutoCapitalize: Boolean
    val englishNextWord: Boolean
    val englishAutoCorrect: Boolean
    fun snapshot(): KeyInterpreter.Config
    fun zCharacters(): Map<Int, String>
}

interface SessionDictionaries {
    fun wubiCandidates(code: String): List<Candidate>
    /** The current parsed list of [kind], or null if it cannot be loaded. */
    fun languageDictionary(kind: DictionaryKind): ParsedDictionary?
}

fun interface SessionScheduler {
    fun postDelayed(delayMs: Long, task: () -> Unit)
}

/** The candidate row as the session sees it. */
interface SessionView {
    /** Text of the first candidate on the page that is visible now, or null. */
    val currentPageFirst: String?
    fun update(state: StripState)
    fun showFnHint(text: String?)
    fun showXHint(visible: Boolean)
}
