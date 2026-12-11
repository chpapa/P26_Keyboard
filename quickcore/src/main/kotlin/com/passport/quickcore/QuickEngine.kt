package com.passport.quickcore

/**
 * The continuous 速成 + English engine: candidates come from [QuickDecoder]'s lattice.
 *
 * The list is built in this order, and an entry with the same text and `consumed` as an earlier
 * one is dropped:
 *
 * 1. the best reading of the whole run;
 * 2. up to two more readings of the whole run (a reading that only repeats the typed letters
 *    is ranked a little lower than its cost says, because Space commits those letters anyway);
 * 3. readings of a prefix, longest first: the best reading up to each word boundary of the best
 *    reading, and the dictionary words that start at the first letter;
 * 4. the longest English word that starts at the first letter;
 * 5. every character of the first two-letter code, then of the first one-letter code.
 *
 * On top of that, a text the user picked before for exactly these letters comes first
 * ([QuickLearning.pickedFor]).
 *
 * Calls are serialised on the instance. The model may be shared with other threads and engines.
 */
class QuickEngine @JvmOverloads constructor(
    private val model: StaticModel,
    val variant: QuickVariant,
    private val learning: QuickLearning = QuickLearning.None,
    private val tuning: QuickDecoder.Tuning = QuickDecoder.Tuning.of(model),
) : CompositionEngine {
    /** The lattice behind the candidates; exposed for tests and the benchmark. */
    val decoder: QuickDecoder = QuickDecoder(model, variant, tuning, learning)

    @Synchronized
    override fun candidates(raw: String, leftContext: String?): List<Candidate> {
        if (raw.isEmpty()) return emptyList()
        return build(raw, leftContext).also {
            shownFor = raw
            shownFirst = it.firstOrNull()
        }
    }

    private var shownFor: String? = null
    private var shownFirst: Candidate? = null

    private fun build(raw: String, leftContext: String?): List<Candidate> {
        val n = decoder.update(raw, leftContext)
        val out = ArrayList<Candidate>(32)
        val seen = HashSet<String>()

        fun add(text: String, consumed: Int, segments: List<Segment>, char: Boolean = false) {
            if (!seen.add(text + '\u0000' + consumed)) return
            val kind = when {
                char -> Candidate.Kind.CHAR
                consumed == raw.length -> Candidate.Kind.WHOLE_RUN
                else -> Candidate.Kind.PREFIX
            }
            out.add(Candidate(text, consumed, null, kind, segments))
        }

        fun addReading(reading: QuickDecoder.Reading) = add(reading.text, reading.end, reading.segments)

        // 1 and 2: the whole run (of the decoded letters).
        val whole = wholeRunReadings(raw, n)
        whole.forEach { addReading(it) }

        // 3: prefixes, longest first. Without a whole-run reading the longest readable prefix leads.
        var lead: QuickDecoder.Reading? = whole.firstOrNull()
        if (lead == null) {
            var m = n - 1
            while (m > 0 && !decoder.reachable(m)) m--
            if (m > 0) lead = decoder.best(m)
        }
        val boundary = BooleanArray(n + 1)
        if (lead != null) {
            boundary[lead.end] = true
            for (s in lead.segments) boundary[s.end] = true
        }
        for (len in n downTo 1) {
            if (boundary[len]) decoder.best(len)?.let { addReading(it) }
            if (len >= 2 && len <= QuickDecoder.MAX_WORD_LETTERS) {
                addWords(raw, len, if (len == n) tuning.wholeRunWords else tuning.prefixWords) { text -> add(text, len, listOf(Segment(0, len, text, Segment.Lang.ZH))) }
            }
        }

        // 4: an English word at the first letter.
        for (len in minOf(n, QuickDecoder.MAX_ENGLISH_LETTERS) downTo 1) {
            if (len == 1 && raw[0].lowercaseChar() != 'a' && raw[0].lowercaseChar() != 'i') break
            val index = model.englishIndex(raw, 0, len)
            val text = if (index >= 0) decoder.englishText(index, raw, 0, len) else {
                learning.wordsFor(raw.substring(0, len)).firstOrNull { it.lang == Segment.Lang.EN }?.text ?: continue
            }
            add(text, len, listOf(Segment(0, len, text, Segment.Lang.EN)))
            break
        }

        // 5: the complete character lists; this is the paged tail.
        for (len in 2 downTo 1) {
            if (len > n) continue
            val list = model.charList(variant, raw, 0, len)
            for (i in 0 until model.charListSize(list)) {
                val text = model.wordText(model.charListWord(list, i))
                add(text, len, listOf(Segment(0, len, text, Segment.Lang.ZH)), char = true)
            }
        }

        return pinFirst(raw, out)
    }

    /**
     * The n-best readings of the decoded letters. A reading that only repeats the letters as typed
     * is charged [QuickDecoder.Tuning.rawEcho] for the ordering: Space gives the same text.
     */
    private fun wholeRunReadings(raw: String, n: Int): List<QuickDecoder.Reading> {
        val max = tuning.wholeRunReadings
        if (n != raw.length || tuning.rawEcho <= 0) return decoder.nBest(n, max)
        val list = decoder.nBest(n, max + 1)
        val echo = list.indexOfFirst { it.text == raw }
        if (echo < 0) return list.take(max)
        val charged = list[echo].cost + tuning.rawEcho
        val out = ArrayList<QuickDecoder.Reading>(list.size)
        for ((i, r) in list.withIndex()) if (i != echo) out.add(r)
        var at = echo
        while (at < out.size && out[at].cost <= charged) at++
        out.add(at, list[echo])
        return out.take(max)
    }

    private inline fun addWords(raw: String, len: Int, max: Int, add: (String) -> Unit) {
        val key = QuickFormat.packKey(raw, 0, len)
        if (key == QuickFormat.NO_KEY) return
        var row = model.phraseLowerBound(key)
        var taken = 0
        while (taken < max && row < model.phraseRowCount && model.phraseKeyAt(row) == key) {
            if (model.phraseFlagsAt(row) and variant.phraseFlag != 0) {
                add(model.wordText(model.phraseWordAt(row)))
                taken++
            }
            row++
        }
    }

    /** The hard rule on top of the costs: what the user picked for exactly these letters comes first. */
    private fun pinFirst(raw: String, list: ArrayList<Candidate>): List<Candidate> {
        val pinned = learning.pickedFor(raw, variant) ?: return list
        if (pinned.isEmpty()) return list
        val at = list.indexOfFirst { it.consumed == raw.length && it.text == pinned }
        if (at == 0) return list
        val candidate = if (at > 0) {
            list.removeAt(at)
        } else {
            val lang = if (pinned.all { it.code < 0x80 }) Segment.Lang.EN else Segment.Lang.ZH
            Candidate(pinned, raw.length, null, Candidate.Kind.WHOLE_RUN, listOf(Segment(0, raw.length, pinned, lang)))
        }
        list.add(0, candidate)
        return list
    }

    @Synchronized
    override fun onPicked(raw: String, picked: Candidate, leftContext: String?) {
        // The decoder still holds the context of the list this pick came from.
        val prev = if (shownFor == raw) decoder.contextText else null
        val first = shownFor != raw ||
            shownFirst?.let { it.text == picked.text && it.consumed == picked.consumed } == true
        learning.onPicked(raw, picked, prev, variant, first)
    }

    override fun onRawCommitted(raw: String) = learning.onRawCommitted(raw)

    override fun onUndo() = learning.onUndo()
}
