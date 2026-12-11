package com.passport.dictgen

import com.passport.quickcore.QuickFormat
import com.passport.quickcore.QuickVariant
import com.passport.quickcore.StaticModel
import com.passport.quickcore.bench.CodeTable
import com.passport.quickcore.bench.QuickBench
import java.io.File
import java.nio.ByteBuffer
import kotlin.math.ln

/**
 * Model constants. The switch and backoff costs go to the CLSS section; the others shape the English
 * costs. Tuned in M3 on the benchmark core set (`./gradlew :quickcore:quickBench`); the values before
 * that were zhToEn 3.0 and hkTierRanks 200 / 1500 / 6000, with contractions at their list rank.
 */
class ModelParams(
    /** Chinese to English inside a run, in nats. */
    val zhToEn: Double = 1.5,
    /** English back to Chinese inside a run, in nats. */
    val enToZh: Double = 1.5,
    /** Added to the unigram cost when a bigram is not stored, in nats. */
    val backoff: Double = 1.25,
    /** English word probability from its rank: P = zipfScale / (rank + zipfShift). */
    val zipfScale: Double = 0.08,
    val zipfShift: Double = 2.0,
    /** Rank equivalents of the tiers of en-hk.tsv. */
    val hkTierRanks: List<Int> = listOf(20, 150, 1000),
    /**
     * Rank equivalent of a word written with an apostrophe (don't, I'm, that's). The source list has
     * no frequency for them and puts them all at its very end, which made them cost more than any
     * other word.
     */
    val contractionRank: Int = 300,
    /**
     * Strength of the unigram prior in a bigram cost, in count units of zh-bigrams.tsv.gz:
     * P(w2 | w1) = (c(w1,w2) + bigramPrior * P(w2)) / (c(w1) + bigramPrior).
     */
    val bigramPrior: Double = 100.0,
    /** Added to the cost of every stored bigram, in nats; see [BigramCosts]. */
    val bigramDiscount: Double = 1.0,
)

class StageBInputs(
    val chars: List<CharRow>,
    val words: List<WordRow>,
    val english: List<EnglishRow>,
    val enHk: List<EnHkRow>,
    val particles: List<String>,
    val sourcesLockHash: ByteArray,
    /** The benchmark core set and its baseline; null skips the gate (unit tests, baseline updates). */
    val bench: BenchGateInputs? = null,
    /** `zh-bigrams.tsv.gz`. */
    val bigrams: BigramTable = BigramTable.EMPTY,
)

/** Text of `data/quick/bench/core.tsv` and `baseline.tsv`. */
class BenchGateInputs(val coreCases: String, val baseline: String)

class StageBResult(val bytes: ByteArray, val stats: String, val failures: List<String>)

object StageB {
    /** Display order of characters under one code: frequency, then kHKGlyph, then code point. */
    val charOrder: Comparator<CharRow> =
        compareBy<CharRow>({ -it.freq }, { if (it.hkCommon) 0 else 1 }, { it.char.codePointAt(0) })

    private fun primaryKey(word: String, table: Map<String, CharRow>, variant: QuickVariant): String {
        val sb = StringBuilder()
        var i = 0
        while (i < word.length) {
            val n = Character.charCount(word.codePointAt(i))
            val row = table[word.substring(i, i + n)]
                ?: throw IllegalArgumentException("zh-words.tsv: '${word}' has a character that is not in quick-table.tsv")
            sb.append((if (variant == QuickVariant.CJ3) row.cj3 else row.cj5)[0])
            i += n
        }
        return sb.toString()
    }

    class Compiled(val content: QuickBinContent, val skippedLongKeys: Int, val bigramsWithoutGain: Int = 0)

    fun compile(inputs: StageBInputs, params: ModelParams = ModelParams()): Compiled {
        val table = inputs.chars.associateBy { it.char }
        // Vocabulary: characters and words in one id space, sorted by text. With bigrams, the class
        // token <en> (any English word on the left of a Chinese word) is one more entry; no key types it.
        val lexicon = Lexicon(inputs.chars, inputs.words)
        val hasEnClass = inputs.bigrams.pairs.any { it.left == CorpusTokenizer.EN_CLASS }
        val words = ArrayList<QuickBinContent.Word>(lexicon.size + 1)
        val ids = HashMap<String, Int>(lexicon.size * 2)
        if (hasEnClass) {
            check(lexicon.size == 0 || CorpusTokenizer.EN_CLASS < lexicon.texts[0]) { "the class token must sort before every word" }
            ids[CorpusTokenizer.EN_CLASS] = 0
            words.add(QuickBinContent.Word(CorpusTokenizer.EN_CLASS, lexicon.unknownCost, QuickFormat.WORD_FLAG_NO_COUNT))
        }
        for (id in 0 until lexicon.size) {
            var flags = 0
            if (lexicon.isChar[id]) {
                val c = table.getValue(lexicon.texts[id])
                flags = QuickFormat.WORD_FLAG_CHAR
                if (c.hkCommon) flags = flags or QuickFormat.WORD_FLAG_HK_COMMON
                if (c.freq == 0L) flags = flags or QuickFormat.WORD_FLAG_NO_COUNT
            }
            ids[lexicon.texts[id]] = words.size
            words.add(QuickBinContent.Word(lexicon.texts[id], lexicon.cost(id), flags))
        }

        val codeLists = LinkedHashMap<QuickVariant, Map<String, IntArray>>()
        for (variant in QuickVariant.values()) {
            val byCode = HashMap<String, MutableList<CharRow>>()
            for (c in inputs.chars) for (code in if (variant == QuickVariant.CJ3) c.cj3 else c.cj5) {
                byCode.getOrPut(code) { ArrayList() }.add(c)
            }
            codeLists[variant] = byCode.mapValues { (_, rows) ->
                rows.sortedWith(charOrder).map { ids.getValue(it.char) }.toIntArray()
            }
        }

        // One row when both variants give the same key, two rows otherwise.
        val both = QuickFormat.PHRASE_FLAG_CJ3 or QuickFormat.PHRASE_FLAG_CJ5
        val phrases = ArrayList<QuickBinContent.Phrase>(inputs.words.size)
        var skipped = 0
        for (w in inputs.words.sortedWith(compareBy({ -it.count }, { it.word }))) {
            val id = ids.getValue(w.word)
            val k3 = primaryKey(w.word, table, QuickVariant.CJ3)
            val k5 = primaryKey(w.word, table, QuickVariant.CJ5)
            if (k3 == k5) {
                if (k3.length <= QuickFormat.MAX_KEY_LETTERS) phrases.add(QuickBinContent.Phrase(k3, id, both)) else skipped++
            } else {
                if (k3.length <= QuickFormat.MAX_KEY_LETTERS) phrases.add(QuickBinContent.Phrase(k3, id, QuickFormat.PHRASE_FLAG_CJ3))
                if (k5.length <= QuickFormat.MAX_KEY_LETTERS) phrases.add(QuickBinContent.Phrase(k5, id, QuickFormat.PHRASE_FLAG_CJ5))
                if (k3.length > QuickFormat.MAX_KEY_LETTERS || k5.length > QuickFormat.MAX_KEY_LETTERS) skipped++
            }
        }

        fun englishCost(rank: Int) = QuickFormat.quantizeCost(-ln(params.zipfScale / (rank + params.zipfShift)))
        val english = java.util.TreeMap<String, QuickBinContent.English>()
        for (e in inputs.english) {
            val old = english[e.key]
            val cost = englishCost(if ('\'' in e.surface) minOf(e.rank, params.contractionRank) else e.rank)
            if (old == null || cost < old.cost) english[e.key] = QuickBinContent.English(e.key, e.surface, cost, 0)
        }
        for (e in inputs.enHk) {
            val tierCost = englishCost(params.hkTierRanks[e.tier - 1])
            val cost = minOf(tierCost, english[e.key]?.cost ?: tierCost)
            english[e.key] = QuickBinContent.English(e.key, e.surface, cost, QuickFormat.ENGLISH_FLAG_HK)
        }

        val particles = inputs.particles.map {
            ids[it] ?: throw IllegalArgumentException("particles.txt: '$it' is neither a character of quick-table.tsv nor a word of zh-words.tsv")
        }.toIntArray()

        // Bigrams: a pair is stored when its cost is below what the decoder charges without it.
        val backoffCost = QuickFormat.quantizeCost(params.backoff)
        val bigrams = ArrayList<QuickBinContent.Bigram>(inputs.bigrams.pairs.size)
        var withoutGain = 0
        for (p in inputs.bigrams.pairs) {
            val right = lexicon.id(p.right)
            require(right >= 0) { "${BigramFile.NAME}: '${p.right}' is neither a character of quick-table.tsv nor a word of zh-words.tsv" }
            val left = ids[p.left] ?: throw IllegalArgumentException("${BigramFile.NAME}: '${p.left}' is neither a character of quick-table.tsv nor a word of zh-words.tsv")
            val total = inputs.bigrams.leftTotals[p.left] ?: throw IllegalArgumentException("${BigramFile.NAME}: no total row for ${p.left}")
            val cost = BigramCosts.storedCost(p.units, total, lexicon.probability(right), params, lexicon.cost(right))
            if (cost == BigramCosts.NO_GAIN) { withoutGain++; continue }
            bigrams.add(QuickBinContent.Bigram(left, ids.getValue(p.right), cost))
        }

        val content = QuickBinContent(
            words = words,
            codeLists = codeLists,
            phrases = phrases,
            bigrams = bigrams,
            english = english.values.toList(),
            zhToEnCost = QuickFormat.quantizeCost(params.zhToEn),
            enToZhCost = QuickFormat.quantizeCost(params.enToZh),
            backoffCost = backoffCost,
            unknownCost = lexicon.unknownCost,
            particles = particles,
            sourcesLockHash = inputs.sourcesLockHash,
        )
        return Compiled(content, skipped, withoutGain)
    }

    fun build(inputs: StageBInputs, params: ModelParams = ModelParams()): StageBResult {
        val compiled = compile(inputs, params)
        val bytes = QuickBinWriter.write(compiled.content)
        val model = StaticModel.open(ByteBuffer.wrap(bytes))
        val failures = SelfCheck.run(model) + SelfCheck.benchmarkGate(model, inputs)
        return StageBResult(bytes, Stats.render(inputs, model, compiled.skippedLongKeys, failures, compiled.bigramsWithoutGain), failures)
    }

    fun readInputs(dataDir: File, benchDir: File? = null): StageBInputs {
        fun text(name: String) = File(dataDir, name).readText(Charsets.UTF_8)
        val bench = benchDir?.let {
            BenchGateInputs(
                File(it, SelfCheck.CORE_CASES).readText(Charsets.UTF_8),
                File(it, SelfCheck.BASELINE).readText(Charsets.UTF_8),
            )
        }
        return StageBInputs(
            chars = Intermediates.parseQuickTable(text(Intermediates.QUICK_TABLE)),
            words = Intermediates.parseWords(text(Intermediates.ZH_WORDS)),
            english = Intermediates.parseEnglish(text(Intermediates.EN_WORDS)),
            enHk = Intermediates.parseEnHk(text(Intermediates.EN_HK)),
            particles = Intermediates.parseParticles(text(Intermediates.PARTICLES)),
            sourcesLockHash = SourcesLock.read(File(dataDir, SourcesLock.FILE_NAME)).hash(),
            bench = bench,
            bigrams = BigramFile.parse(File(dataDir, BigramFile.NAME).readBytes()),
        )
    }

    /** [benchDir] holds the benchmark core set and baseline; null compiles without the benchmark gate. */
    fun run(dataDir: File, benchDir: File?, out: File, statsFile: File, log: (String) -> Unit) {
        val result = build(readInputs(dataDir, benchDir))
        statsFile.parentFile.mkdirs()
        statsFile.writeText(result.stats, Charsets.UTF_8)
        if (result.failures.isNotEmpty()) {
            out.delete()
            throw IllegalStateException("quick.bin failed its self-check (see $statsFile):\n  " + result.failures.joinToString("\n  "))
        }
        out.parentFile.mkdirs()
        out.writeBytes(result.bytes)
        log("wrote $out (${result.bytes.size} bytes); stats: $statsFile")
    }
}

/** Re-reads the compiled file with the runtime reader. Any failure fails the build. */
object SelfCheck {
    private const val LIFT = "𨋢" // 𨋢

    fun run(model: StaticModel): List<String> {
        val failures = ArrayList<String>()
        fun check(ok: Boolean, message: () -> String) { if (!ok) failures.add(message()) }

        check(model.verifyBuildId()) { "build id does not match the content" }
        check(QuickVariant.values().all { model.hasVariant(it) }) { "a variant is missing from the header flags" }

        // Structure: ids are stable under lookup; every character is reachable in every variant.
        val reachable = QuickVariant.values().associateWith { java.util.BitSet(model.wordCount) }
        for (variant in QuickVariant.values()) for (slot in 0 until QuickFormat.CODE_SLOTS) {
            val list = model.charList(variant, QuickFormat.slotCode(slot))
            var lastCost = -1
            for (i in 0 until model.charListSize(list)) {
                val id = model.charListWord(list, i)
                reachable.getValue(variant).set(id)
                check(model.wordFlags(id) and QuickFormat.WORD_FLAG_CHAR != 0) { "non-character ${model.wordText(id)} in a code list" }
                check(model.unigramCost(id) >= lastCost) { "code ${QuickFormat.slotCode(slot)} (${variant.id}) is not ordered by cost at ${model.wordText(id)}" }
                lastCost = model.unigramCost(id)
            }
        }
        for (id in 0 until model.wordCount) {
            val text = model.wordText(id)
            check(model.wordId(text) == id) { "word id $id ('$text') does not round-trip" }
            if (model.wordFlags(id) and QuickFormat.WORD_FLAG_CHAR != 0) {
                check(text.codePointCount(0, text.length) == 1) { "character entry '$text' is not one code point" }
                for (variant in QuickVariant.values()) {
                    check(reachable.getValue(variant).get(id)) { "character '$text' has no ${variant.id} code" }
                }
            }
        }
        for (row in 1 until model.phraseRowCount) {
            check(QuickFormat.compareKeys(model.phraseKeyAt(row - 1), model.phraseKeyAt(row)) <= 0) { "phrase keys are not sorted at row $row" }
        }

        // Known lookups.
        fun charUnder(variant: QuickVariant, code: String, ch: String, within: Int = Int.MAX_VALUE) {
            val at = model.chars(variant, code).indexOfFirst { model.wordText(it) == ch }
            check(at in 0 until within) { "expected $ch under '$code' (${variant.id})" + if (within < Int.MAX_VALUE) " within the first $within, found at $at" else "" }
        }
        fun phraseUnder(variant: QuickVariant, code: String, word: String) {
            check(model.phrases(variant, code).any { model.wordText(it) == word }) { "expected $word under '$code' (${variant.id})" }
        }
        for (variant in QuickVariant.values()) {
            charUnder(variant, "of", "你", 9)
            charUnder(variant, "vd", "好", 9)
            charUnder(variant, "rf", "嗎", 9)
            charUnder(variant, "of", "煲")
            charUnder(variant, "hi", "我", 9)
            charUnder(variant, "a", "日", 9)
            phraseUnder(variant, "ofvd", "你好")
            phraseUnder(variant, "ofvdrf", "你好嗎")
            val lift = model.wordId(LIFT)
            check(lift >= 0 && model.wordLength(lift) == 2 && reachable.getValue(variant).get(lift)) { "non-BMP character 𨋢 is missing (${variant.id})" }
        }
        charUnder(QuickVariant.CJ3, "hp", "怎")
        charUnder(QuickVariant.CJ5, "op", "怎")
        check(model.chars(QuickVariant.CJ3, "op").none { model.wordText(it) == "怎" }) { "怎 must not be under 'op' in cj3" }

        val hello = model.englishIndex("hello")
        check(hello >= 0 && model.englishSurface(hello) == "hello") { "English word 'hello' is missing" }
        val ok = model.englishIndex("ok")
        check(ok >= 0 && model.englishSurface(ok) == "OK") { "English 'ok' should have the surface form 'OK'" }
        check(model.particleCount > 0) { "the particle list is empty" }
        return failures
    }

    const val CORE_CASES = "core.tsv"
    const val BASELINE = "baseline.tsv"

    /**
     * Runs the benchmark core set through the decoder with the compiled model and returns one
     * message per case that fell into a worse class than the committed baseline records. Stage B
     * fails when the list is not empty, so a data or constant change that breaks a core case cannot
     * be packaged. The same check runs as `CoreBenchGateTest` in `:quickcore`.
     */
    fun benchmarkGate(model: StaticModel, inputs: StageBInputs): List<String> {
        val bench = inputs.bench ?: return emptyList()
        val tables = QuickVariant.values().map { variant ->
            CodeTable(
                variant,
                inputs.chars.associate { it.char to (if (variant == QuickVariant.CJ3) it.cj3 else it.cj5)[0] },
                inputs.chars.associate { it.char to it.freq },
            )
        }
        return QuickBench.coreGate(model, tables, bench.coreCases, bench.baseline)
    }
}
