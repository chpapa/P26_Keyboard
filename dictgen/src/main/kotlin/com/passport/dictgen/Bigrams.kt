package com.passport.dictgen

import com.passport.quickcore.QuickFormat
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.CRC32
import java.util.zip.Deflater
import java.util.zip.GZIPInputStream
import kotlin.math.ln

/** Tunable constants of the bigram step of Stage A. Changing one changes `zh-bigrams.tsv.gz`. */
class BigramParams(
    /**
     * Count units per occurrence, by source. Conversational Hong Kong Cantonese (HKCanCor, Common
     * Voice) is a hundredth of the Wikipedia text, so it counts more per occurrence (with 40 it has
     * about a fifth of all units); the Guangzhou storytelling transcripts count least.
     */
    val weightWikipedia: Int = 2,
    val weightHkcancor: Int = 40,
    val weightCommonVoice: Int = 40,
    val weightZoengjyutgaai: Int = 1,
    /** Pairs kept in the file. */
    val maxPairs: Int = 400_000,
    /** A pair is a candidate only if it occurred this often (occurrences, not units) ... */
    val minOccurrences: Int = 1,
    /**
     * ... with at least this many count units (four occurrences in Wikipedia, one in HKCanCor or
     * Common Voice: those two are small, and their single occurrences measurably help on held-out
     * conversational text) ...
     */
    val minUnits: Long = 8,
    /** ... and its stored cost is at least this far below backoff + unigram (in 1/8 nat). */
    val minGain: Int = 4,
    /** Share of [maxPairs] that pairs changing the first candidate of a code may take before the rest competes. */
    val ambiguityShare: Double = 0.7,
    /** A Wikipedia chain of at least this many tokens is counted once however often it occurs (bot-written stubs). */
    val dedupeChainTokens: Int = 6,
    /** One line in this many of Common Voice and HKCanCor is reserved for the benchmark. */
    val heldOutModulus: Int = 50,
    /** Most cases written to the held-out set, per source. */
    val heldOutCasesPerSource: Int = 220,
    /**
     * Whether Wikipedia counts towards the pairs with `<en>` on the left. It does not: an English word
     * in an article is mostly a name or a term followed by 係 or 嘅, which is not how English is
     * mixed into a message (book咗, ok啦). Those pairs come from HKCanCor and Common Voice only.
     */
    val englishClassFromWikipedia: Boolean = false,
)

/**
 * Cost of a stored bigram, shared by the pruning in Stage A and the compiler in Stage B:
 * `-ln((c(w1,w2) + prior * P(w2)) / (c(w1) + prior)) + discount`, the count estimate smoothed towards
 * the unigram model, in stored units. [NO_GAIN] if that is not below what the decoder charges without
 * the pair.
 *
 * The discount keeps a whole word ahead of the same characters read as a chain of frequent pairs
 * (你好 against 係 + 好): a word pays backoff + unigram once, a chain would otherwise pay almost
 * nothing after its first word.
 */
object BigramCosts {
    const val NO_GAIN = -1

    fun cost(pairUnits: Long, leftUnits: Long, rightProbability: Double, model: ModelParams): Int =
        QuickFormat.quantizeCost(-ln((pairUnits + model.bigramPrior * rightProbability) / (leftUnits + model.bigramPrior)) + model.bigramDiscount)

    /** The stored cost, or [NO_GAIN]. [rightUnigramCost] is in stored units. */
    fun storedCost(pairUnits: Long, leftUnits: Long, rightProbability: Double, model: ModelParams, rightUnigramCost: Int): Int {
        val c = cost(pairUnits, leftUnits, rightProbability, model)
        return if (c < QuickFormat.quantizeCost(model.backoff) + rightUnigramCost) c else NO_GAIN
    }
}

/** Open-addressing map from a pair of token ids to its count units and its number of occurrences. */
class PairCounter(expected: Int = 1 shl 16) {
    private var keys = LongArray(tableSize(expected))
    private var units = LongArray(keys.size)
    private var occurrences = IntArray(keys.size)
    var size = 0
        private set

    private fun tableSize(expected: Int): Int {
        var n = 1024
        while (n < expected * 2L && n < (1 shl 30)) n = n shl 1
        return n
    }

    private fun slot(key: Long, table: LongArray): Int {
        var h = key * -0x61c8864680b583ebL
        h = h xor (h ushr 32)
        var i = h.toInt() and (table.size - 1)
        while (table[i] != 0L && table[i] != key) i = (i + 1) and (table.size - 1)
        return i
    }

    fun add(left: Int, right: Int, weight: Int) = add(key(left, right), weight.toLong(), 1)

    private fun add(key: Long, weight: Long, count: Int) {
        if ((size + 1) * 10L > keys.size * 6L) grow()
        val i = slot(key, keys)
        if (keys[i] == 0L) { keys[i] = key; size++ }
        units[i] += weight
        occurrences[i] = occurrences[i] + count
    }

    private fun grow() {
        val oldKeys = keys
        val oldUnits = units
        val oldOccurrences = occurrences
        check(oldKeys.size < (1 shl 30)) { "too many distinct pairs" }
        keys = LongArray(oldKeys.size * 2)
        units = LongArray(keys.size)
        occurrences = IntArray(keys.size)
        for (i in oldKeys.indices) {
            if (oldKeys[i] == 0L) continue
            val j = slot(oldKeys[i], keys)
            keys[j] = oldKeys[i]; units[j] = oldUnits[i]; occurrences[j] = oldOccurrences[i]
        }
    }

    fun units(left: Int, right: Int): Long = slot(key(left, right), keys).let { if (keys[it] == 0L) 0L else units[it] }
    fun occurrences(left: Int, right: Int): Int = slot(key(left, right), keys).let { if (keys[it] == 0L) 0 else occurrences[it] }

    /** All pairs as packed keys, ascending by (left, right). */
    fun sortedKeys(): LongArray {
        val out = LongArray(size)
        var n = 0
        for (k in keys) if (k != 0L) out[n++] = k
        out.sort()
        return out
    }

    companion object {
        /** Left id + 1 in the high half so that no key is zero. */
        fun key(left: Int, right: Int): Long = ((left + 1).toLong() shl 32) or right.toLong()
        fun left(key: Long): Int = (key ushr 32).toInt() - 1
        fun right(key: Long): Int = key.toInt()
    }
}

/** A set of longs (zero excluded), for the chain hashes. */
class LongSet {
    private var table = LongArray(1 shl 16)
    private var size = 0

    /** True if [v] was not in the set. */
    fun add(value: Long): Boolean {
        val v = if (value == 0L) 1L else value
        if ((size + 1) * 10L > table.size * 6L) {
            val old = table
            table = LongArray(old.size * 2)
            for (x in old) if (x != 0L) table[slot(x)] = x
        }
        val i = slot(v)
        if (table[i] == v) return false
        table[i] = v
        size++
        return true
    }

    private fun slot(v: Long): Int {
        var h = v * -0x61c8864680b583ebL
        h = h xor (h ushr 32)
        var i = h.toInt() and (table.size - 1)
        while (table[i] != 0L && table[i] != v) i = (i + 1) and (table.size - 1)
        return i
    }
}

/** One row of `zh-bigrams.tsv.gz`. [left] may be `<en>`. */
data class BigramRow(val left: String, val right: String, val units: Long)

/** The content of `zh-bigrams.tsv.gz`: the kept pairs and, for every left word of a pair, its total over all pairs. */
class BigramTable(val pairs: List<BigramRow>, val leftTotals: Map<String, Long>) {
    companion object {
        val EMPTY = BigramTable(emptyList(), emptyMap())
    }
}

/** Counts adjacent tokens of the chains of a corpus. */
class BigramCounts(private val lexicon: Lexicon, private val tokenizer: CorpusTokenizer, private val params: BigramParams) {
    val pairs = PairCounter(1 shl 20)
    /** Count units of each token as the left token of a counted pair; the last slot is `<en>`. */
    val leftUnits = LongArray(lexicon.size + 1)
    private val seenChains = LongSet()

    class SourceStats(val name: String, val weight: Int) {
        var lines = 0L
        var chains = 0L
        var tokens = 0L
        var englishTokens = 0L
        var pairOccurrences = 0L
        var englishPairOccurrences = 0L
        var repeatedChains = 0L
    }

    val sources = ArrayList<SourceStats>()

    fun source(name: String, weight: Int): SourceStats = SourceStats(name, weight).also { sources.add(it) }

    /**
     * Counts one line of normalised text. With [dedupe], a long chain seen before in a deduplicated line
     * is skipped. Without [englishClass], pairs with `<en>` on the left are not counted.
     */
    fun addLine(text: String, stats: SourceStats, dedupe: Boolean = false, englishClass: Boolean = true) {
        stats.lines++
        val en = tokenizer.enToken
        tokenizer.chains(text) { chain ->
            val n = chain.size
            if (dedupe && n >= params.dedupeChainTokens) {
                var h = 1469598103934665603L
                for (i in 0 until n) h = (h xor chain[i].toLong()) * 1099511628211L
                if (!seenChains.add(h)) { stats.repeatedChains++; return@chains }
            }
            stats.chains++
            stats.tokens += n
            for (i in 0 until n) {
                val t = chain[i]
                if (t == en) stats.englishTokens++
                if (i == 0) continue
                val p = chain[i - 1]
                // English enters only as the class on the left of a Chinese word.
                if (t == en || (p == en && !englishClass)) continue
                if (p == en) stats.englishPairOccurrences++
                pairs.add(p, t, stats.weight)
                leftUnits[p] += stats.weight.toLong()
                stats.pairOccurrences++
            }
        }
    }
}

class PruneResult(val table: BigramTable, val report: String)

/**
 * Chooses the pairs of `zh-bigrams.tsv.gz` (plan section 3.2 step 8).
 *
 * A pair is a candidate when it occurred [BigramParams.minOccurrences] times with
 * [BigramParams.minUnits] units and its stored cost is [BigramParams.minGain] below what the decoder
 * charges without it (backoff + unigram).
 *
 * Words that are typed with the same keys compete: the characters of one code, the words of one
 * phrase key. For a left word and a key, the candidate with the lowest cost is that group's winner.
 * Where the winner is not the word the unigram costs put first for the key, the pair changes the
 * first candidate: these pairs are kept first, largest `units x gain` first, up to
 * [BigramParams.ambiguityShare] of the budget. The rest of the budget goes to all remaining
 * candidates by `units x gain`. Whenever a pair is kept, the winner of its group is kept with it, so
 * that pruning never turns a correct first candidate into a wrong one.
 */
object BigramPruner {
    fun prune(lexicon: Lexicon, counts: BigramCounts, enToken: Int, params: BigramParams, model: ModelParams): PruneResult {
        val report = StringBuilder()
        val backoff = QuickFormat.quantizeCost(model.backoff)
        val keys = counts.pairs.sortedKeys()

        // Words typed with the same keys (Cangjie 3 codes).
        val table = lexicon.chars.associateBy { it.char }
        val groupOf = IntArray(lexicon.size)
        val groupTop = ArrayList<Int>() // the entry the unigram costs put first
        val groupSize = ArrayList<Int>()
        run {
            val byKey = HashMap<String, Int>()
            for (id in 0 until lexicon.size) {
                val text = lexicon.texts[id]
                val key = StringBuilder()
                var i = 0
                while (i < text.length) {
                    val n = Character.charCount(text.codePointAt(i))
                    key.append(table.getValue(text.substring(i, i + n)).cj3[0])
                    i += n
                }
                val g = byKey.getOrPut(key.toString()) { groupTop.add(id); groupSize.add(0); groupTop.size - 1 }
                groupOf[id] = g
                groupSize[g] = groupSize[g] + 1
                val top = groupTop[g]
                if (lexicon.cost(id) < lexicon.cost(top) || (lexicon.cost(id) == lexicon.cost(top) && lexicon.counts[id] > lexicon.counts[top])) groupTop[g] = id
            }
        }

        // Candidates, in (left, right) order.
        val candKey = ArrayList<Long>()
        val candUnits = ArrayList<Long>()
        val candCost = IntList(1 shl 16)
        val candGain = IntList(1 shl 16)
        var belowOccurrences = 0
        var belowUnits = 0
        var belowGain = 0
        for (key in keys) {
            val left = PairCounter.left(key)
            val right = PairCounter.right(key)
            if (counts.pairs.occurrences(left, right) < params.minOccurrences) { belowOccurrences++; continue }
            val units = counts.pairs.units(left, right)
            if (units < params.minUnits) { belowUnits++; continue }
            val uni = lexicon.cost(right)
            val cost = BigramCosts.storedCost(units, counts.leftUnits[left], lexicon.probability(right), model, uni)
            if (cost == BigramCosts.NO_GAIN || backoff + uni - cost < params.minGain) { belowGain++; continue }
            candKey.add(key); candUnits.add(units); candCost.add(cost); candGain.add(backoff + uni - cost)
        }
        val n = candKey.size

        // The winner of every (left word, key group), and whether it changes the first candidate.
        val winnerOf = IntArray(n)
        val changesTop = BooleanArray(n)
        var start = 0
        val best = HashMap<Int, Int>()
        while (start < n) {
            val left = PairCounter.left(candKey[start])
            var end = start
            best.clear()
            while (end < n && PairCounter.left(candKey[end]) == left) {
                val g = groupOf[PairCounter.right(candKey[end])]
                val old = best[g]
                if (old == null || candCost[end] < candCost[old] || (candCost[end] == candCost[old] && candUnits[end] > candUnits[old])) best[g] = end
                end++
            }
            for (i in start until end) {
                val g = groupOf[PairCounter.right(candKey[i])]
                val w = best.getValue(g)
                winnerOf[i] = w
                if (w == i && groupSize[g] > 1) {
                    val top = groupTop[g]
                    // The first candidate without this pair: the unigram top (candidates only lower costs, and i has the lowest).
                    changesTop[i] = PairCounter.right(candKey[i]) != top && candCost[i] < backoff + lexicon.cost(top)
                }
            }
            start = end
        }

        fun score(i: Int): Long = candUnits[i] * candGain[i]
        val byScore = Comparator<Int> { a, b -> if (score(a) != score(b)) score(b).compareTo(score(a)) else a.compareTo(b) }
        val ambiguous = (0 until n).filter { changesTop[it] }.sortedWith(byScore)
        val kept = BooleanArray(n)
        var keptCount = 0
        /** Keeps pair [i] and the winner of its group, if both fit into [budget]. */
        fun keep(i: Int, budget: Int) {
            val w = winnerOf[i]
            val needed = (if (kept[i]) 0 else 1) + (if (w != i && !kept[w]) 1 else 0)
            if (keptCount + needed > budget) return
            if (!kept[i]) { kept[i] = true; keptCount++ }
            if (!kept[w]) { kept[w] = true; keptCount++ }
        }
        val ambiguityBudget = (params.maxPairs * params.ambiguityShare).toInt()
        for (i in ambiguous) {
            if (keptCount >= ambiguityBudget) break
            keep(i, ambiguityBudget)
        }
        val keptAmbiguous = keptCount
        if (keptCount < params.maxPairs) {
            for (i in (0 until n).sortedWith(byScore)) {
                if (keptCount >= params.maxPairs) break
                keep(i, params.maxPairs)
            }
        }

        fun text(token: Int) = if (token == enToken) CorpusTokenizer.EN_CLASS else lexicon.texts[token]
        val rows = ArrayList<BigramRow>(keptCount)
        val totals = java.util.TreeMap<String, Long>()
        var english = 0
        var lowestScore = Long.MAX_VALUE
        for (i in 0 until n) {
            if (!kept[i]) continue
            val left = PairCounter.left(candKey[i])
            if (left == enToken) english++
            if (score(i) < lowestScore) lowestScore = score(i)
            rows.add(BigramRow(text(left), text(PairCounter.right(candKey[i])), candUnits[i]))
            totals[text(left)] = counts.leftUnits[left]
        }
        rows.sortWith(compareBy({ it.left }, { it.right }))

        fun pct(part: Int, whole: Int) = if (whole == 0) "n/a" else "%.2f%%".format(java.util.Locale.ROOT, 100.0 * part / whole)
        report.append("distinct pairs counted: ${keys.size}\n")
        report.append("not candidates: $belowOccurrences with fewer than ${params.minOccurrences} occurrences, $belowUnits below ${params.minUnits} units, ")
            .append("$belowGain with a gain below ${params.minGain}/${QuickFormat.COST_SCALE} nat (prior ${model.bigramPrior} units, discount ${model.bigramDiscount} nats, backoff $backoff)\n")
        report.append("candidates: $n; changing the first candidate of their keys: ${ambiguous.size}\n")
        report.append("kept: ${rows.size} of at most ${params.maxPairs}; first pass (pairs changing the first candidate, and their group winners): $keptAmbiguous\n")
        report.append("lowest units x gain among the kept pairs: ${if (rows.isEmpty()) "n/a" else lowestScore.toString()}\n")
        report.append("kept pairs with ${CorpusTokenizer.EN_CLASS} on the left: $english (${pct(english, rows.size)})\n")
        report.append("distinct left words: ${totals.size}\n")
        return PruneResult(BigramTable(rows, totals), report.toString())
    }
}

/** Reading and writing `zh-bigrams.tsv.gz`. */
object BigramFile {
    const val NAME = "zh-bigrams.tsv.gz"
    /** In the second column: the row gives the total of the left word over all pairs, kept or not. */
    const val TOTAL = "*"

    fun renderText(header: List<String>, table: BigramTable): String {
        val sb = StringBuilder()
        header.forEach { sb.append("# ").append(it).append('\n') }
        sb.append("# columns: w1\tw2\tcount\n")
        for ((left, total) in table.leftTotals.toSortedMap()) sb.append(left).append('\t').append(TOTAL).append('\t').append(total).append('\n')
        for (p in table.pairs.sortedWith(compareBy({ it.left }, { it.right }))) sb.append(p.left).append('\t').append(p.right).append('\t').append(p.units).append('\n')
        return sb.toString()
    }

    fun parseText(text: String): BigramTable {
        val pairs = ArrayList<BigramRow>()
        val totals = LinkedHashMap<String, Long>()
        val seen = HashSet<String>()
        for (raw in text.removePrefix("﻿").lineSequence()) {
            val line = raw.trimEnd('\r')
            if (line.isBlank() || line.startsWith("#")) continue
            val f = line.split('\t')
            require(f.size == 3 && f[0].isNotEmpty() && f[1].isNotEmpty()) { "$NAME: expected 3 columns: $line" }
            val units = f[2].toLongOrNull()?.takeIf { it > 0 } ?: throw IllegalArgumentException("$NAME: bad count in: $line")
            if (f[1] == TOTAL) {
                require(totals.put(f[0], units) == null) { "$NAME: duplicate total of ${f[0]}" }
            } else {
                require(seen.add(f[0] + '\t' + f[1])) { "$NAME: duplicate pair: $line" }
                pairs.add(BigramRow(f[0], f[1], units))
            }
        }
        for (p in pairs) {
            val total = totals[p.left] ?: throw IllegalArgumentException("$NAME: no total row for ${p.left}")
            require(p.units <= total) { "$NAME: ${p.left} ${p.right} has more units than the total of ${p.left}" }
        }
        return BigramTable(pairs, totals)
    }

    fun render(header: List<String>, table: BigramTable): ByteArray = gzip(renderText(header, table).toByteArray(Charsets.UTF_8))

    fun parse(bytes: ByteArray): BigramTable =
        parseText(String(GZIPInputStream(ByteArrayInputStream(bytes)).use { it.readBytes() }, Charsets.UTF_8))

    /**
     * A gzip member with a fixed header: no file name, modification time 0, "unknown" operating system.
     * The bytes then depend only on the content and on the deflate implementation of the JDK.
     */
    fun gzip(data: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(data.size / 3 + 64)
        out.write(byteArrayOf(0x1f, 0x8b.toByte(), 8, 0, 0, 0, 0, 0, 2, 0xff.toByte()))
        val deflater = Deflater(Deflater.BEST_COMPRESSION, true)
        try {
            deflater.setInput(data)
            deflater.finish()
            val buffer = ByteArray(1 shl 16)
            while (!deflater.finished()) out.write(buffer, 0, deflater.deflate(buffer))
        } finally {
            deflater.end()
        }
        val crc = CRC32().apply { update(data) }.value
        fun le32(v: Long) { for (s in 0..24 step 8) out.write((v ushr s).toInt() and 0xFF) }
        le32(crc)
        le32(data.size.toLong() and 0xFFFFFFFFL)
        return out.toByteArray()
    }
}
