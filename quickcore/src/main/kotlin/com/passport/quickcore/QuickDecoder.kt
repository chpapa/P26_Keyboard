package com.passport.quickcore

import java.util.PriorityQueue

/**
 * Reads a run of letters as a mix of Chinese words (by their 速成 codes) and English words.
 *
 * Positions are letter offsets. An arc covers the letters `[start, end)`:
 *
 * | arc     | letters                         | text                                             |
 * |---------|---------------------------------|--------------------------------------------------|
 * | ZH_CHAR | 1-2, a code of the variant      | one of the first [Tuning.charArcs] characters    |
 * | ZH_WORD | 2-12, the exact key of a word   | one of the first [Tuning.wordArcs] words         |
 * | EN_WORD | 2-24 (1 for `a` and `i`)        | the lexicon's written form, or the typed capitals |
 * | LITERAL | any span starting at a capital  | the letters as typed                             |
 *
 * A capital letter is never part of a code or a phrase key, so only EN_WORD and LITERAL can cover
 * it; `z` has no code, so only English arcs cover it. No arc passes a whole run through as typed.
 *
 * The cost of an arc after a previous arc is `lm + switch + shape - user`, in the model's units
 * (nats x [QuickFormat.COST_SCALE]); see [transition]. The search is a beam Viterbi over
 * (position, last arc) that keeps [Tuning.backPointers] ways into every state.
 *
 * Columns are kept between calls: [update] with one more letter computes one column, with one
 * letter fewer it computes none. An instance is not thread-safe; it may share its model with
 * other threads.
 */
class QuickDecoder @JvmOverloads constructor(
    private val model: StaticModel,
    val variant: QuickVariant,
    val tuning: Tuning = Tuning.of(model),
    private val learning: QuickLearning = QuickLearning.None,
) {
    /** All costs are in stored units: nats x [QuickFormat.COST_SCALE]. */
    data class Tuning(
        /** Chinese to English inside a run. From the model's class data. */
        val zhToEn: Int,
        /** English back to Chinese inside a run; waived before an aspect marker or particle. From the model. */
        val enToZh: Int,
        /** Added to the unigram cost when the bigram is not stored. From the model. */
        val backoff: Int,
        /** Two English arcs in a row with no space between them. */
        val enToEn: Int = 64,
        /** Two one-letter codes in a row whose letters are also one two-letter code. */
        val splitPenalty: Int = 6,
        /** Letters passed through as typed after a capital: [literalBase] + [literalPerLetter] per letter. */
        val literalBase: Int = 64,
        val literalPerLetter: Int = 28,
        /** Shape cost of an English word of one, two and three letters; these collide with common codes. */
        val shortEnglish1: Int = 48,
        val shortEnglish2: Int = 8,
        val shortEnglish3: Int = 8,
        /**
         * An English word typed with a capital right after a lower-case letter (`brA`), unless that is
         * how the lexicon writes it (`iPhone`): a capital normally starts a word.
         */
        val innerCapital: Int = 48,
        /** A whole-run reading further than this from the best one is not listed as an alternative. */
        val nBestMargin: Int = 96,
        /**
         * Added to a whole-run reading that is exactly the letters as typed when the whole-run readings
         * are put in order. Enter already commits those letters, so such a candidate is worth less than
         * a Chinese reading of similar cost (`hire` against 我嚟).
         */
        val rawEcho: Int = 32,
        /**
         * A whole-run reading that is one shipped English word of at least [knownEnglishLetters]
         * letters is listed first when it costs at most this much more than the best reading, and is
         * never charged [rawEcho] (`hire` against 我嚟). More than 0 lets rare words (`spa`, `ohm`)
         * push out common Chinese words.
         */
        val knownEnglishLead: Int = 0,
        /** As [knownEnglishLead], for any English word the user committed as English before (`ok` against 做). */
        val usedEnglishLead: Int = 32,
        /** Shipped English words shorter than this are not favoured: two letters are mostly Chinese codes. */
        val knownEnglishLetters: Int = 3,
        /** Whole-run readings listed first: the best one and the alternatives. */
        val wholeRunReadings: Int = 5,
        /** Dictionary words listed for the whole run, after the readings. */
        val wholeRunWords: Int = 6,
        /** Dictionary words listed for each shorter prefix. */
        val prefixWords: Int = 2,
        val beam: Int = 24,
        val backPointers: Int = 4,
        val charArcs: Int = 16,
        val wordArcs: Int = 6,
        /** Letters after this many are not decoded. */
        val maxLetters: Int = 48,
    ) {
        companion object {
            /** The decoder's defaults with the switch and backoff costs the model was compiled with. */
            @JvmStatic
            fun of(model: StaticModel): Tuning =
                Tuning(zhToEn = model.zhToEnCost, enToZh = model.enToZhCost, backoff = model.backoffCost)
        }
    }

    /** One way of reading the letters `[0, end)`. */
    class Reading(val end: Int, val cost: Int, val segments: List<Segment>) {
        val text: String = if (segments.size == 1) segments[0].text else buildString { segments.forEach { append(it.text) } }
    }

    private class Column(val size: Int, k: Int) {
        val kind = ByteArray(size)
        /** Word id for Chinese arcs, English index for EN_WORD, -1 otherwise. */
        val ref = IntArray(size)
        val start = IntArray(size)
        /** Best cost of a path ending in this state; equals the first back-pointer's cost. */
        val cost = IntArray(size)
        val bpCount = IntArray(size)
        val bpPrev = IntArray(size * k)
        val bpCost = IntArray(size * k)
    }

    private val k = tuning.backPointers.coerceAtLeast(1)
    private val maxArcs = 2 * tuning.charArcs + (MAX_WORD_LETTERS - 1) * tuning.wordArcs + MAX_ENGLISH_LETTERS + tuning.maxLetters + 4 +
        MAX_ENGLISH_LETTERS * MAX_USER_WORDS_PER_SPAN

    // Scratch for the column being computed.
    private val arcKind = ByteArray(maxArcs)
    private val arcRef = IntArray(maxArcs)
    private val arcStart = IntArray(maxArcs)
    private val arcBase = IntArray(maxArcs)
    private val arcParticle = BooleanArray(maxArcs)
    private val arcBpCount = IntArray(maxArcs)
    private val arcBpPrev = IntArray(maxArcs * k)
    private val arcBpCost = IntArray(maxArcs * k)
    private val order = IntArray(maxArcs)

    private val columns = ArrayList<Column>(tuning.maxLetters + 1)
    private var letters: String = ""
    private var contextKey: String? = null
    private var contextWord: Int = QuickFormat.NOT_FOUND
    /** The text before the run as the learning term sees it: the previous word, if any. */
    var contextText: String? = null
        private set
    private val userWords = ArrayList<QuickLearning.Word>()
    private var learningRevision: Int = learning.revision
    private val learningActive: Boolean = learning !== QuickLearning.None
    /** Word id of the class token for "an English word" on the left of a bigram, or NOT_FOUND. */
    private val enClassWord: Int = model.wordId(EN_CLASS)

    /** Number of columns computed since this decoder was created; lets tests see the incremental work. */
    var columnsComputed: Long = 0
        private set

    /** The letters decoded by the last [update]. */
    val decodedLength: Int get() = letters.length

    /**
     * Decodes the first [Tuning.maxLetters] letters of [raw] after [leftContext] and returns how many
     * letters that is. Columns of the previous call are reused for the letters the two calls share.
     */
    fun update(raw: CharSequence, leftContext: String?): Int {
        val n = minOf(raw.length, tuning.maxLetters)
        var keep = 0
        val revision = learning.revision
        val key = contextTail(leftContext)
        if (columns.isEmpty() || key != contextKey || revision != learningRevision) {
            contextKey = key
            learningRevision = revision
            resolveContext(key)
            columns.clear()
            userWords.clear()
            columns.add(Column(1, k).also { it.kind[0] = BOS; it.ref[0] = -1; it.bpCount[0] = 0 })
        } else {
            val shared = minOf(n, letters.length)
            while (keep < shared && letters[keep] == raw[keep]) keep++
        }
        while (columns.size > keep + 1) columns.removeAt(columns.size - 1)
        val text = raw.subSequence(0, n).toString()
        letters = text
        for (j in keep + 1..n) columns.add(computeColumn(text, j))
        return n
    }

    /** Forgets the cached columns. */
    fun reset() {
        columns.clear()
        userWords.clear()
        letters = ""
        contextKey = null
    }

    /** True if some reading covers exactly the letters `[0, end)`. */
    fun reachable(end: Int): Boolean = end in 1..letters.length && columns[end].size > 0

    /** The cheapest reading of the letters `[0, end)`, or null if nothing covers exactly that span. */
    fun best(end: Int): Reading? {
        if (!reachable(end)) return null
        val segments = ArrayList<Segment>(4)
        var col = end
        var state = 0
        while (col > 0) {
            val c = columns[col]
            segments.add(segment(c, state, col))
            val next = c.start[state]
            state = c.bpPrev[state * k]
            col = next
        }
        segments.reverse()
        return Reading(end, columns[end].cost[0], segments)
    }

    /**
     * Up to [max] readings of the letters `[0, end)` with different texts, cheapest first. Readings
     * more than [margin] above the cheapest are left out.
     */
    @JvmOverloads
    fun nBest(end: Int, max: Int, margin: Int = tuning.nBestMargin): List<Reading> {
        if (!reachable(end) || max <= 0) return emptyList()
        if (max == 1) return listOf(best(end)!!)

        class Hyp(val priority: Int, val seq: Int, val col: Int, val state: Int, val after: Hyp?, val suffix: Int)

        var seq = 0
        val queue = PriorityQueue<Hyp>(32) { a, b -> if (a.priority != b.priority) a.priority.compareTo(b.priority) else a.seq.compareTo(b.seq) }
        val last = columns[end]
        for (s in 0 until last.size) queue.add(Hyp(last.cost[s], seq++, end, s, null, 0))
        val limit = last.cost[0] + margin
        val out = ArrayList<Reading>(max)
        val texts = HashSet<String>()
        var pops = 0
        while (out.size < max && pops < MAX_NBEST_POPS) {
            val hyp = queue.poll() ?: break
            if (hyp.priority > limit) break
            pops++
            if (hyp.col == 0) {
                val segments = ArrayList<Segment>(4)
                var h = hyp.after
                while (h != null) {
                    segments.add(segment(columns[h.col], h.state, h.col))
                    h = h.after
                }
                val reading = Reading(end, hyp.priority, segments)
                if (texts.add(reading.text)) out.add(reading)
                continue
            }
            val c = columns[hyp.col]
            val prevCol = c.start[hyp.state]
            val prev = columns[prevCol]
            for (b in 0 until c.bpCount[hyp.state]) {
                val p = c.bpPrev[hyp.state * k + b]
                val via = c.bpCost[hyp.state * k + b]
                queue.add(Hyp(via + hyp.suffix, seq++, prevCol, p, hyp, hyp.suffix + via - prev.cost[p]))
            }
        }
        return out
    }

    /** The written form of the English word [index] for the letters `raw[start, end)`: typed capitals are kept. */
    fun englishText(index: Int, raw: CharSequence, start: Int, end: Int): String {
        val surface = model.englishSurface(index)
        var capitals = false
        for (i in start until end) if (raw[i] in 'A'..'Z') { capitals = true; break }
        if (!capitals) return surface
        val sb = StringBuilder(surface.length)
        var at = start
        for (ch in surface) {
            if (ch in 'a'..'z' || ch in 'A'..'Z') {
                if (at >= end) return raw.subSequence(start, end).toString()
                sb.append(raw[at++])
            } else {
                sb.append(ch)
            }
        }
        return if (at == end) sb.toString() else raw.subSequence(start, end).toString()
    }

    // ---- context ----

    private fun contextTail(leftContext: String?): String? {
        if (leftContext.isNullOrEmpty()) return null
        return if (leftContext.length <= CONTEXT_UNITS) leftContext else leftContext.substring(leftContext.length - CONTEXT_UNITS)
    }

    /** The previous word: the longest word of the model that the context ends with. */
    private fun resolveContext(tail: String?) {
        contextWord = QuickFormat.NOT_FOUND
        contextText = null
        if (tail == null) return
        val end = tail.length
        val lastChar = tail[end - 1]
        if (lastChar.code < 0x80) {
            if (!isAsciiWordChar(lastChar)) return
            var s = end
            while (s > 0 && isAsciiWordChar(tail[s - 1])) s--
            contextText = tail.substring(s)
            if (lastChar in 'a'..'z' || lastChar in 'A'..'Z') contextWord = enClassWord
            return
        }
        // Start offsets of the trailing code points, nearest first.
        val starts = IntArray(MAX_CONTEXT_CHARS)
        var count = 0
        var s = end
        while (s > 0 && count < MAX_CONTEXT_CHARS) {
            s -= if (s >= 2 && Character.isLowSurrogate(tail[s - 1]) && Character.isHighSurrogate(tail[s - 2])) 2 else 1
            starts[count++] = s
        }
        for (i in count - 1 downTo 0) {
            val id = model.wordId(tail, starts[i], end)
            if (id >= 0) {
                contextWord = id
                contextText = tail.substring(starts[i])
                return
            }
        }
        contextText = tail.substring(starts[0])
    }

    private fun isAsciiWordChar(c: Char) = c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c == '\''

    // ---- lattice ----

    private fun computeColumn(raw: String, j: Int): Column {
        columnsComputed++
        var n = 0
        val t = tuning

        // ZH_CHAR: one- and two-letter codes.
        for (len in 1..2) {
            val i = j - len
            if (i < 0 || columns[i].size == 0) continue
            val list = model.charList(variant, raw, i, j)
            val count = minOf(model.charListSize(list), t.charArcs)
            for (x in 0 until count) {
                val id = model.charListWord(list, x)
                arcKind[n] = ZH_CHAR; arcRef[n] = id; arcStart[n] = i
                arcBase[n] = t.backoff + model.unigramCost(id)
                arcParticle[n] = model.isParticle(id)
                n++
            }
        }
        // ZH_WORD: the span is exactly the key of a word.
        for (i in maxOf(0, j - MAX_WORD_LETTERS)..j - 2) {
            if (columns[i].size == 0) continue
            val key = QuickFormat.packKey(raw, i, j)
            if (key == QuickFormat.NO_KEY) continue
            var row = model.phraseLowerBound(key)
            var taken = 0
            while (taken < t.wordArcs && row < model.phraseRowCount && model.phraseKeyAt(row) == key) {
                if (model.phraseFlagsAt(row) and variant.phraseFlag != 0) {
                    val id = model.phraseWordAt(row)
                    arcKind[n] = ZH_WORD; arcRef[n] = id; arcStart[n] = i
                    arcBase[n] = t.backoff + model.unigramCost(id)
                    arcParticle[n] = model.isParticle(id)
                    n++
                    taken++
                }
                row++
            }
        }
        // EN_WORD: case-insensitive match; one letter only for "a" and "i".
        for (i in maxOf(0, j - MAX_ENGLISH_LETTERS)..j - 1) {
            if (columns[i].size == 0) continue
            val len = j - i
            if (len == 1) {
                val c = raw[i]
                if (c != 'a' && c != 'A' && c != 'i' && c != 'I') continue
            }
            val index = model.englishIndex(raw, i, j)
            if (index < 0) continue
            arcKind[n] = EN_WORD; arcRef[n] = index; arcStart[n] = i
            var shape = 0
            if (len <= 3) shape = if (len == 1) t.shortEnglish1 else if (len == 2) t.shortEnglish2 else t.shortEnglish3
            if (hasInnerCapital(raw, i, j) && model.englishSurface(index) != raw.substring(i, j)) shape += t.innerCapital
            arcBase[n] = t.backoff + model.englishCost(index) + shape
            arcParticle[n] = false
            n++
        }
        // LITERAL: from a capital letter to here.
        for (i in 0 until j) {
            if (raw[i] !in 'A'..'Z' || columns[i].size == 0) continue
            arcKind[n] = LITERAL; arcRef[n] = -1; arcStart[n] = i
            arcBase[n] = t.literalBase + t.literalPerLetter * (j - i)
            arcParticle[n] = false
            n++
        }

        // USER: readings the user taught for exactly this span, unless the shipped data already has them.
        if (learningActive) {
            val shipped = n
            for (i in maxOf(0, j - MAX_ENGLISH_LETTERS) until j) {
                if (columns[i].size == 0) continue
                val words = learning.wordsFor(raw.substring(i, j))
                var taken = 0
                for (word in words) {
                    if (taken >= MAX_USER_WORDS_PER_SPAN) break
                    var known = false
                    for (a in 0 until shipped) {
                        if (arcStart[a] == i && text(arcKind[a], arcRef[a], raw, i, j) == word.text) { known = true; break }
                    }
                    if (known) continue
                    userWords.add(word)
                    arcKind[n] = if (word.lang == Segment.Lang.ZH) USER_ZH else USER_EN
                    arcRef[n] = userWords.size - 1; arcStart[n] = i
                    arcBase[n] = t.backoff + word.cost
                    arcParticle[n] = false
                    n++
                    taken++
                }
            }
        }

        // The two letters before j are also one code: splitting them is penalised.
        val pairIsCode = j >= 2 && model.charList(variant, raw, j - 2, j) != QuickFormat.NO_LIST

        var live = 0
        for (a in 0 until n) {
            val i = arcStart[a]
            val prev = columns[i]
            var count = 0
            val base = a * k
            for (s in 0 until prev.size) {
                val c = prev.cost[s] + transition(raw, prev, i, s, a, j, pairIsCode)
                // Insert into the arc's back-pointers, cheapest first; earlier states win ties.
                var at = count
                while (at > 0 && arcBpCost[base + at - 1] > c) at--
                if (at >= k) continue
                val lastSlot = minOf(count, k - 1)
                for (m in lastSlot downTo at + 1) {
                    arcBpCost[base + m] = arcBpCost[base + m - 1]
                    arcBpPrev[base + m] = arcBpPrev[base + m - 1]
                }
                arcBpCost[base + at] = c
                arcBpPrev[base + at] = s
                if (count < k) count++
            }
            arcBpCount[a] = count
            if (count > 0) {
                // Insertion sort of the live arcs by their best cost; earlier arcs win ties.
                val c = arcBpCost[base]
                var at = live
                while (at > 0 && arcBpCost[order[at - 1] * k] > c) {
                    if (at < order.size) order[at] = order[at - 1]
                    at--
                }
                order[at] = a
                live++
            }
        }

        val size = minOf(live, t.beam)
        val column = Column(size, k)
        for (x in 0 until size) {
            val a = order[x]
            column.kind[x] = arcKind[a]
            column.ref[x] = arcRef[a]
            column.start[x] = arcStart[a]
            column.cost[x] = arcBpCost[a * k]
            column.bpCount[x] = arcBpCount[a]
            for (b in 0 until arcBpCount[a]) {
                column.bpPrev[x * k + b] = arcBpPrev[a * k + b]
                column.bpCost[x * k + b] = arcBpCost[a * k + b]
            }
        }
        return column
    }

    /**
     * Cost of arc [a] (ending at [j]) after state [s] of the column at its start [i]:
     *
     * - `lm`: the stored bigram of (previous word, word), else backoff + unigram. After an English word
     *   or a literal the previous word is the class token [EN_CLASS]. English words and literals have
     *   no bigram rows of their own; their cost is backoff + rank cost, or the literal cost.
     * - `switch`: Chinese to English, English to Chinese (zero before a particle), English to English.
     *   Nothing is charged at the start of the run.
     * - `shape`: two one-letter codes whose letters are one two-letter code. (The short-English cost
     *   is part of the arc's base.)
     * - `user`: [QuickLearning.arcBonus], subtracted.
     */
    private fun transition(raw: String, prev: Column, i: Int, s: Int, a: Int, j: Int, pairIsCode: Boolean): Int {
        var c = arcBase[a]
        val pk = prev.kind[s]
        val ak = arcKind[a]
        if (ak == ZH_CHAR || ak == ZH_WORD || ak == USER_ZH) {
            // The previous word for the bigram: a shipped Chinese word, the context word, or the
            // English class token. Learned readings have no word id on either side.
            val pw = when {
                ak == USER_ZH || pk == USER_ZH -> QuickFormat.NOT_FOUND
                pk == ZH_CHAR || pk == ZH_WORD -> prev.ref[s]
                pk == BOS -> contextWord
                else -> enClassWord
            }
            if (pw >= 0) {
                val bigram = model.bigramCost(pw, arcRef[a])
                if (bigram != QuickFormat.NOT_FOUND) c = bigram
            }
            if (pk == EN_WORD || pk == LITERAL || pk == USER_EN) {
                if (!arcParticle[a]) c += tuning.enToZh
            } else if (pairIsCode && ak == ZH_CHAR && j - i == 1 && pk == ZH_CHAR && i - prev.start[s] == 1) {
                c += tuning.splitPenalty
            }
        } else {
            if (pk == ZH_CHAR || pk == ZH_WORD || pk == USER_ZH) c += tuning.zhToEn
            else if (pk == EN_WORD || pk == LITERAL || pk == USER_EN) c += tuning.enToEn
        }
        if (learningActive) {
            val prevText = if (pk == BOS) contextText else text(prev.kind[s], prev.ref[s], raw, prev.start[s], i)
            val lang = if (ak == ZH_CHAR || ak == ZH_WORD || ak == USER_ZH) Segment.Lang.ZH else Segment.Lang.EN
            c -= learning.arcBonus(prevText, text(ak, arcRef[a], raw, i, j), lang, raw.substring(i, j))
        }
        return c
    }

    private fun hasInnerCapital(raw: String, start: Int, end: Int): Boolean {
        for (p in start + 1 until end) if (raw[p] in 'A'..'Z' && raw[p - 1] in 'a'..'z') return true
        return false
    }

    private fun text(kind: Byte, ref: Int, raw: CharSequence, start: Int, end: Int): String = when (kind) {
        ZH_CHAR, ZH_WORD -> model.wordText(ref)
        EN_WORD -> englishText(ref, raw, start, end)
        USER_ZH, USER_EN -> userWords[ref].text
        else -> raw.subSequence(start, end).toString()
    }

    private fun segment(c: Column, state: Int, end: Int): Segment {
        val kind = c.kind[state]
        val start = c.start[state]
        val lang = if (kind == ZH_CHAR || kind == ZH_WORD || kind == USER_ZH) Segment.Lang.ZH else Segment.Lang.EN
        return Segment(start, end, text(kind, c.ref[state], letters, start, end), lang)
    }

    companion object {
        const val MAX_WORD_LETTERS: Int = QuickFormat.MAX_KEY_LETTERS
        const val MAX_ENGLISH_LETTERS: Int = QuickFormat.MAX_ENGLISH_LETTERS
        /** Left word of the bigrams that follow any English word (`<en> 咗`); a word of the model that no key types. */
        const val EN_CLASS: String = "<en>"

        private const val BOS: Byte = 0
        private const val ZH_CHAR: Byte = 1
        private const val ZH_WORD: Byte = 2
        private const val EN_WORD: Byte = 3
        private const val LITERAL: Byte = 4
        private const val USER_ZH: Byte = 5
        private const val USER_EN: Byte = 6
        private const val MAX_USER_WORDS_PER_SPAN = 2

        /** UTF-16 units of the left context that are looked at. */
        private const val CONTEXT_UNITS = 16
        /** Longest previous word, in characters. */
        private const val MAX_CONTEXT_CHARS = 7
        private const val MAX_NBEST_POPS = 256
    }
}
