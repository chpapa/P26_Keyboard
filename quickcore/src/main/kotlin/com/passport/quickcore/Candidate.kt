package com.passport.quickcore

/**
 * One entry of the candidate row.
 *
 * [consumed] is the number of raw letters, counted from the start of the composition, that
 * picking this candidate uses up. The legacy engines always consume the whole buffer.
 * [hint] is a one-character label drawn beside the text (Wubi: the next code letter).
 * [segments] is the decoder's reading of the consumed letters; the session never edits it.
 */
data class Candidate(
    val text: String,
    val consumed: Int,
    val hint: Char? = null,
    val kind: Kind = Kind.WHOLE_RUN,
    val segments: List<Segment> = emptyList(),
) {
    enum class Kind { WHOLE_RUN, PREFIX, CHAR }
}

/** Letters [start, end) of the composition read as [text]. */
data class Segment(
    val start: Int,
    val end: Int,
    val text: String,
    val lang: Lang,
) {
    enum class Lang { ZH, EN }
}
