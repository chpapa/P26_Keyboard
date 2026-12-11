package com.passport.quickcore

/**
 * Turns the raw letters of a composition into candidates. It keeps no composition state: the
 * session passes the letters on every call.
 */
interface CompositionEngine {
    /**
     * Candidates for [raw], best first. [leftContext] is the text just before the composition,
     * if known. Every candidate's `consumed` is between 1 and `raw.length`.
     */
    fun candidates(raw: String, leftContext: String?): List<Candidate>

    /** The user picked [picked] from the candidates of [raw]. */
    fun onPicked(raw: String, picked: Candidate, leftContext: String?) {}

    /** The user committed [raw] as plain letters with Space or Enter. */
    fun onRawCommitted(raw: String) {}

    /** The last pick was undone. */
    fun onUndo() {}
}
