package com.passport.quickcore

/**
 * Where learned data enters the decoder and the candidate list. The user model of the learning
 * milestone implements this; until then [None] is used and every method is neutral.
 *
 * Implementations are called on the thread that calls the engine.
 */
interface QuickLearning {
    /**
     * Changes whenever an answer of [arcBonus] may have changed. The decoder drops its cached
     * columns when it sees a new value.
     */
    val revision: Int get() = 0

    /**
     * The term `user(arc | prev)` of the arc cost, in stored cost units (nats x [QuickFormat.COST_SCALE]).
     * It is subtracted from the cost, so a positive value promotes the arc.
     *
     * [prev] is the text of the arc before this one, or the previous word taken from the left
     * context at the start of a run; null if there is none. [code] holds the letters the arc
     * covers, as typed.
     */
    fun arcBonus(prev: String?, text: String, lang: Segment.Lang, code: String): Int = 0

    /**
     * The text the user picked the last time the composition was exactly [raw] in this variant,
     * or null. The engine shows it first, whatever the costs say.
     */
    fun pickedFor(raw: String, variant: QuickVariant): String? = null

    /**
     * Learned readings of exactly the letters [code] (as typed) that the decoder should offer in
     * addition to the shipped data. Called for every span, so it must be cheap.
     */
    fun wordsFor(code: String): List<Word> = emptyList()

    /**
     * True when the user has committed English for exactly the letters [code] (any case) before:
     * typed as plain letters, or picked as an English candidate.
     */
    fun usedEnglish(code: String): Boolean = false

    /** A learned reading; [cost] is its cost before [arcBonus], in stored cost units. */
    class Word(val text: String, val lang: Segment.Lang, val cost: Int)

    /**
     * The user picked [picked] from the candidates of [raw]. [prev] is the text before the
     * composition as [arcBonus] would see it. [best] is the candidate the decoder itself ranked
     * first, before [pickedFor] was applied; null if it is not known.
     */
    fun onPicked(raw: String, picked: Candidate, prev: String?, variant: QuickVariant, best: Candidate?) {}

    /** The user committed [raw] as plain letters. */
    fun onRawCommitted(raw: String) {}

    /** The last pick was undone. */
    fun onUndo() {}

    /** No learned data. */
    object None : QuickLearning
}
