package com.passport.dictgen

import com.passport.quickcore.QuickFormat
import kotlin.math.ln

/**
 * The vocabulary of the model: every character of `quick-table.tsv` and every word of `zh-words.tsv`,
 * in one id space ordered by text (UTF-16 code unit order). Stage B stores it as the WORD section;
 * Stage A segments the corpora with it, so that the bigram pairs are pairs of model words.
 */
class Lexicon(val chars: List<CharRow>, val words: List<WordRow>) {
    val texts: Array<String>
    /** Parts per 1e9 of the mixed frequency; 0 for a character without evidence. */
    val counts: LongArray
    val isChar: BooleanArray
    private val ids: HashMap<String, Int>
    /** An entry without evidence counts as half an occurrence; that cost is also the stored floor. */
    val total: Double

    init {
        for (w in words) require(!isSingleCodePoint(w.word)) { "zh-words.tsv: single character '${w.word}' belongs in quick-table.tsv" }
        class Entry(val text: String, val count: Long, val char: Boolean)
        val entries = ArrayList<Entry>(chars.size + words.size)
        for (c in chars) entries.add(Entry(c.char, c.freq, true))
        for (w in words) entries.add(Entry(w.word, w.count, false))
        entries.sortBy { it.text }
        texts = Array(entries.size) { entries[it].text }
        counts = LongArray(entries.size) { entries[it].count }
        isChar = BooleanArray(entries.size) { entries[it].char }
        ids = HashMap(entries.size * 2)
        for (i in texts.indices) require(ids.put(texts[i], i) == null) { "duplicate vocabulary entry '${texts[i]}'" }
        total = counts.sumOf { if (it > 0) it.toDouble() else NO_EVIDENCE }
    }

    val size: Int get() = texts.size

    fun id(text: String): Int = ids[text] ?: -1

    /** Unigram probability of entry [id]. */
    fun probability(id: Int): Double = (if (counts[id] > 0) counts[id].toDouble() else NO_EVIDENCE) / total

    /** Unigram cost in nats. */
    fun nats(id: Int): Double = -ln(probability(id))

    /** Unigram cost as stored in the WORD section. */
    fun cost(id: Int): Int = QuickFormat.quantizeCost(nats(id))

    /** Stored cost of an entry without evidence. */
    val unknownCost: Int get() = QuickFormat.quantizeCost(ln(total / NO_EVIDENCE))

    companion object {
        const val NO_EVIDENCE = 0.5
    }
}
