package com.passport.quickcore

/**
 * Candidates by table lookup only, with no sentence decoding: words whose code is exactly the
 * first letters of the composition, longest first, then the single characters of the first code.
 */
class LookupEngine(
    private val model: StaticModel,
    private val variant: QuickVariant,
) : CompositionEngine {
    override fun candidates(raw: String, leftContext: String?): List<Candidate> {
        // Codes are lower-case a-y; a capital or z ends the part that can be Chinese.
        val codeLength = raw.indexOfFirst { it !in 'a'..'y' }.let { if (it < 0) raw.length else it }
        val result = ArrayList<Candidate>()
        val seen = HashSet<String>()
        for (length in minOf(codeLength, QuickFormat.MAX_KEY_LETTERS) downTo 1) {
            val ids = ArrayList<Int>()
            model.phrases(variant, raw, 0, length).forEach(ids::add)
            if (length <= 2) model.chars(variant, raw, 0, length).forEach(ids::add)
            // Stable sort: equal costs keep the table's own order.
            ids.sortedBy(model::unigramCost).forEach { id ->
                val text = model.wordText(id)
                if (seen.add("$length $text")) result += Candidate(text, length, kind = kindOf(id, length, raw.length))
            }
        }
        return result
    }

    private fun kindOf(wordId: Int, length: Int, rawLength: Int): Candidate.Kind = when {
        length == rawLength -> Candidate.Kind.WHOLE_RUN
        model.wordFlags(wordId) and QuickFormat.WORD_FLAG_CHAR != 0 -> Candidate.Kind.CHAR
        else -> Candidate.Kind.PREFIX
    }
}
