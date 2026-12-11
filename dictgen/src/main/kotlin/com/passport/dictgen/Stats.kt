package com.passport.dictgen

import com.passport.quickcore.QuickFormat
import com.passport.quickcore.QuickVariant
import com.passport.quickcore.StaticModel

/** `build/reports/dictgen/stats.txt`. Deterministic: no dates, no paths. */
object Stats {
    /** Codes whose first letter is X and whose second letter is a command of the X edit layer. */
    val X_LAYER_CODES = listOf("xa", "xc", "xv", "xj", "xl", "xk", "xi")
    private const val COMMON = 3000
    private const val PAGE = 9

    fun render(inputs: StageBInputs, model: StaticModel, skippedLongKeys: Int, failures: List<String>, bigramsWithoutGain: Int = 0): String {
        val sb = StringBuilder()
        fun line(s: String = "") { sb.append(s).append('\n') }
        fun pct(part: Double, whole: Double) = if (whole <= 0) "n/a" else "%.1f%%".format(java.util.Locale.ROOT, 100.0 * part / whole)

        val byFreq = inputs.chars.sortedWith(StageB.charOrder)
        val rank = HashMap<String, Int>()
        byFreq.forEachIndexed { i, c -> rank[c.char] = i }
        fun common(c: CharRow, n: Int = COMMON) = c.freq > 0 && rank.getValue(c.char) < n
        fun codes(c: CharRow, v: QuickVariant) = if (v == QuickVariant.CJ3) c.cj3 else c.cj5

        line("quick.bin statistics")
        line("====================")
        line("format version: ${model.formatVersion}   flags: 0x${model.flags.toString(16)}" +
            " (${QuickVariant.values().filter { model.hasVariant(it) }.joinToString("+") { it.id }}${if (model.hasBigrams) "+bigrams" else ""})")
        line("build id: ${model.buildId}")
        line("sources.lock sha256: ${model.sourcesLockHash}")
        line("self-check: " + if (failures.isEmpty()) "passed" else "FAILED")
        failures.forEach { line("  FAILED: $it") }
        line("benchmark core set: " + if (inputs.bench == null) "not run (no case files given)" else "run against the baseline as part of the self-check")
        line()

        line("Vocabulary")
        line("----------")
        line("characters: ${inputs.chars.size}  (with a frequency: ${inputs.chars.count { it.freq > 0 }}," +
            " kHKGlyph: ${inputs.chars.count { it.hkCommon }}," +
            " outside the BMP: ${inputs.chars.count { it.char.length == 2 }})")
        val lengths = inputs.words.groupingBy { it.word.codePointCount(0, it.word.length) }.eachCount().toSortedMap()
        line("words: ${inputs.words.size}  by length: " + lengths.entries.joinToString(", ") { "${it.key}:${it.value}" })
        line("lexicon-only words at the floor count: ${inputs.words.count { it.count == 1L }}")
        line("word table entries: ${model.wordCount}   unknown-entry cost: ${model.unknownCost} (${model.unknownCost / QuickFormat.COST_SCALE.toDouble()} nats)")
        line("class data: zh->en ${model.zhToEnCost}, en->zh ${model.enToZhCost}, backoff ${model.backoffCost} (x1/${QuickFormat.COST_SCALE} nat); particles: ${model.particleCount}")
        line()

        for (variant in QuickVariant.values()) {
            line("Candidates per code, ${variant.id}")
            line("--------------------------")
            val byCode = HashMap<String, MutableList<CharRow>>()
            for (c in inputs.chars) for (code in codes(c, variant)) byCode.getOrPut(code) { ArrayList() }.add(c)
            byCode.values.forEach { it.sortWith(StageB.charOrder) }
            fun summary(label: String, sizes: List<Int>) {
                if (sizes.isEmpty()) { line("$label: none"); return }
                val s = sizes.sorted()
                line("$label: ${s.size} codes, average %.1f, median ${s[s.size / 2]}, p90 ${s[(s.size * 9) / 10]}, max ${s.last()}, more than $PAGE candidates: ${s.count { it > PAGE }}"
                    .format(java.util.Locale.ROOT, s.average()))
            }
            summary("all characters", byCode.values.map { it.size })
            summary("  one-letter codes", byCode.filterKeys { it.length == 1 }.values.map { it.size })
            summary("  two-letter codes", byCode.filterKeys { it.length == 2 }.values.map { it.size })
            for (n in listOf(2000, 4000, 6000)) {
                summary("top $n characters by frequency", byCode.values.map { l -> l.count { common(it, n) } }.filter { it > 0 })
            }
            line("largest codes: " + byCode.entries.sortedWith(compareBy({ -it.value.size }, { it.key })).take(10)
                .joinToString(", ") { "${it.key}=${it.value.size}" })
            var mass = 0.0
            var first = 0.0
            var page = 0.0
            for (list in byCode.values) list.forEachIndexed { i, c ->
                // A character with alternates is counted under each of its codes.
                mass += c.freq
                if (i == 0) first += c.freq
                if (i < PAGE) page += c.freq
            }
            line("frequency mass where the character is first under its code: ${pct(first, mass)}; within the first $PAGE: ${pct(page, mass)}")
            // Cross-check the reader against the inputs for one busy code.
            val busiest = byCode.entries.maxWithOrNull(compareBy({ it.value.size }, { it.key }))
            if (busiest != null) {
                val fromModel = model.chars(variant, busiest.key).take(PAGE).joinToString("") { model.wordText(it) }
                line("first page of '${busiest.key}' as read back: $fromModel")
            }
            line()
            line("X-layer exposure, ${variant.id} (characters whose code is x + an X-layer key)")
            var totalAll = 0
            var totalCommon = 0
            for (code in Stats.X_LAYER_CODES) {
                val list = byCode[code] ?: emptyList<CharRow>()
                val commonOnes = list.filter { common(it) }
                val top6000 = list.count { common(it, 6000) }
                totalAll += list.size
                totalCommon += commonOnes.size
                line("  $code: ${list.size} characters; in the top $COMMON: ${commonOnes.size}${if (commonOnes.isEmpty()) "" else " " + commonOnes.joinToString("") { it.char }};" +
                    " in the top 6000: $top6000; kHKGlyph: ${list.count { it.hkCommon }}" +
                    if (list.isEmpty()) "" else "; all: " + list.take(30).joinToString("") { it.char } + if (list.size > 30) "…" else "")
            }
            line("  total: $totalAll characters, $totalCommon in the top $COMMON")
            val anyX = byCode.filterKeys { it[0] == 'x' }
            line("  all codes starting with x: ${anyX.size} codes, ${anyX.values.sumOf { it.size }} characters, ${anyX.values.sumOf { l -> l.count { common(it) } }} in the top $COMMON")
            line()
        }

        line("Cangjie 3 / Cangjie 5 differences")
        line("---------------------------------")
        val differ = inputs.chars.filter { it.cj3[0] != it.cj5[0] }.sortedWith(StageB.charOrder)
        line("primary Quick code differs: ${differ.size} of ${inputs.chars.size} characters;" +
            " in the top $COMMON: ${differ.count { common(it) }}; in the top 6000: ${differ.count { common(it, 6000) }}")
        line("characters with alternate codes (lookup only): cj3 ${inputs.chars.count { it.cj3.size > 1 }}, cj5 ${inputs.chars.count { it.cj5.size > 1 }}")
        line("not in the Cangjie 5 table (Cangjie 3 code used): ${inputs.chars.count { CharRow.FLAG_CJ5_FALLBACK in it.flags }}")
        line("Cangjie 3 code corrected by vote: ${inputs.chars.count { CharRow.FLAG_VOTED in it.flags }};" +
            " from overrides: ${inputs.chars.count { CharRow.FLAG_OVERRIDE in it.flags }};" +
            " without Unihan kCangjie: ${inputs.chars.count { CharRow.FLAG_NO_UNIHAN in it.flags }}")
        line("most frequent differing characters (char cj3/cj5): " +
            differ.take(60).joinToString(" ") { "${it.char} ${it.cj3[0]}/${it.cj5[0]}" })
        line()

        line("Phrases")
        line("-------")
        var both = 0
        var only3 = 0
        var only5 = 0
        for (variant in QuickVariant.values()) {
            var keys = 0
            var ambiguous = 0
            var rows = 0
            var maxPerKey = 0
            var run = 0
            var lastKey = QuickFormat.NO_KEY
            fun close() {
                if (run > 0) { keys++; if (run > 1) ambiguous++; if (run > maxPerKey) maxPerKey = run }
                run = 0
            }
            for (row in 0 until model.phraseRowCount) {
                val flags = model.phraseFlagsAt(row)
                if (variant == QuickVariant.CJ3) {
                    when (flags) {
                        QuickFormat.PHRASE_FLAG_CJ3 -> only3++
                        QuickFormat.PHRASE_FLAG_CJ5 -> only5++
                        else -> both++
                    }
                }
                if (flags and variant.phraseFlag == 0) continue
                val key = model.phraseKeyAt(row)
                if (key != lastKey) { close(); lastKey = key }
                run++
                rows++
            }
            close()
            line("${variant.id}: $rows rows, $keys distinct keys, $ambiguous keys with more than one word (${pct(ambiguous.toDouble(), keys.toDouble())}), most words under one key: $maxPerKey")
        }
        line("rows in the file: ${model.phraseRowCount}  (both variants: $both, cj3 only: $only3, cj5 only: $only5)")
        line("words without a phrase row in some variant (key longer than ${QuickFormat.MAX_KEY_LETTERS} letters): $skippedLongKeys")
        line()

        line("Bigrams")
        line("-------")
        val pairs = inputs.bigrams.pairs
        line("pairs in ${BigramFile.NAME}: ${pairs.size}; stored: ${model.bigramCount};" +
            " not stored, cost not below backoff + unigram: $bigramsWithoutGain")
        if (model.bigramCount > 0) {
            var english = 0
            var gainSum = 0L
            var costSum = 0L
            var maxed = 0
            val gainBuckets = IntArray(6) // <1, 1-2, 2-3, 3-4, 4-6, 6+ nats
            val lefts = HashSet<String>()
            for (p in pairs) {
                val right = model.wordId(p.right)
                val cost = model.bigramCost(model.wordId(p.left), right)
                if (cost == QuickFormat.NOT_FOUND) continue
                lefts.add(p.left)
                if (p.left == CorpusTokenizer.EN_CLASS) english++
                val gain = model.backoffCost + model.unigramCost(right) - cost
                gainSum += gain
                costSum += cost
                if (cost == QuickFormat.MAX_COST) maxed++
                val nats = gain / QuickFormat.COST_SCALE
                gainBuckets[when { nats < 1 -> 0; nats < 2 -> 1; nats < 3 -> 2; nats < 4 -> 3; nats < 6 -> 4; else -> 5 }]++
            }
            val n = model.bigramCount.toDouble()
            line("distinct left words: ${lefts.size}; pairs with ${CorpusTokenizer.EN_CLASS} on the left: $english (${pct(english.toDouble(), n)})")
            line("cost: one byte, 1/${QuickFormat.COST_SCALE} nat; average %.2f nats; at the maximum (${QuickFormat.MAX_COST}): $maxed"
                .format(java.util.Locale.ROOT, costSum / n / QuickFormat.COST_SCALE))
            line("gain over backoff + unigram: average %.2f nats; pairs by gain in nats: <1: ${gainBuckets[0]}, 1-2: ${gainBuckets[1]}, 2-3: ${gainBuckets[2]}, 3-4: ${gainBuckets[3]}, 4-6: ${gainBuckets[4]}, 6+: ${gainBuckets[5]}"
                .format(java.util.Locale.ROOT, gainSum / n / QuickFormat.COST_SCALE))
            line("BIGO + BIGR: ${model.sectionLength("BIGO") + model.sectionLength("BIGR")} bytes")
        }
        line()

        line("English")
        line("-------")
        var withSurface = 0
        var hk = 0
        for (i in 0 until model.englishCount) {
            if (model.englishHasSurface(i)) withSurface++
            if (model.englishFlags(i) and QuickFormat.ENGLISH_FLAG_HK != 0) hk++
        }
        line("words: ${model.englishCount}  (with a surface form: $withSurface, from en-hk.tsv: $hk)")
        line()

        line("Sections (bytes)")
        line("----------------")
        val names = model.sectionNames()
        for (name in names) line("  $name  %9d".format(java.util.Locale.ROOT, model.sectionLength(name)))
        val sectionBytes = names.sumOf { model.sectionLength(it) }
        line("  header and section table  ${model.sizeBytes - sectionBytes}")
        line("file size: ${model.sizeBytes} bytes (%.2f MB)".format(java.util.Locale.ROOT, model.sizeBytes / 1_000_000.0))
        return sb.toString()
    }
}
