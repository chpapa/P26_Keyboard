package com.passport.dictgen

import java.io.ByteArrayInputStream
import java.io.File
import java.util.zip.ZipInputStream

/** The corpora as plain lines, independent of where they came from, so tests can build them from fixtures. */
class CorpusInputs(
    /** Plain text of the Cantonese Wikipedia articles. */
    val wikipedia: Sequence<String>,
    /** HKCanCor utterances as lists of words. */
    val hkcancor: List<List<String>>,
    /** Common Voice sentences that may be reserved for the benchmark (the sentence-collector files). */
    val commonVoice: List<String>,
    /** Common Voice sentences that are only counted (small template-like files). */
    val commonVoiceExtra: List<String>,
    val zoengjyutgaai: List<String>,
)

class BigramStageResult(val table: BigramTable, val heldOut: List<HeldOutCase>, val report: String)

/** Stage A, steps 8 and 9: reserve the held-out lines, segment and count the rest, prune. */
object BigramStage {
    const val TAG_COMMON_VOICE = "heldout,common-voice"
    const val TAG_HKCANCOR = "heldout,hkcancor"

    /** The words of an utterance as text: nothing between words, except a space between two English words. */
    fun utteranceText(words: List<String>): String {
        val sb = StringBuilder()
        for (w in words) {
            if (sb.isNotEmpty() && CorpusTokenizer.isAsciiAlnum(sb[sb.length - 1].code) && CorpusTokenizer.isAsciiAlnum(w[0].code)) sb.append(' ')
            sb.append(w)
        }
        return sb.toString()
    }

    /**
     * [onCounted] sees every Common Voice and HKCanCor line that goes into the counts and [onReserved]
     * every line that is held out; tests use them to check that the two never meet.
     */
    fun build(
        corpus: CorpusInputs,
        lexicon: Lexicon,
        t2hk: T2Hk,
        params: BigramParams = BigramParams(),
        model: ModelParams = ModelParams(),
        onCounted: ((String) -> Unit)? = null,
        onReserved: ((String) -> Unit)? = null,
    ): BigramStageResult {
        val tokenizer = CorpusTokenizer(lexicon)
        val counts = BigramCounts(lexicon, tokenizer, params)
        val table = lexicon.chars.associate { it.char to it.cj3[0].length }
        val heldOut = HeldOut(tokenizer, { table.getValue(it) }, params.heldOutModulus)
        val report = StringBuilder("\n== Bigrams ==\n")

        // ---- step 9 first: the held-out lines never reach the counter ----
        var reservedCv = 0
        var reservedHk = 0
        val cvCases = ArrayList<HeldOutCase>()
        val hkCases = ArrayList<HeldOutCase>()

        val cv = counts.source("Common Voice zh-HK + yue", params.weightCommonVoice)
        val cvSeen = HashSet<String>()
        var cvRepeated = 0
        for (raw in corpus.commonVoice) {
            val line = t2hk.convert(raw.trim())
            if (line.isEmpty()) continue
            if (!cvSeen.add(line)) { cvRepeated++; continue }
            if (heldOut.isReserved(line)) {
                reservedCv++
                onReserved?.invoke(line)
                heldOut.caseOf(line, TAG_COMMON_VOICE)?.let { cvCases.add(it) }
                continue
            }
            onCounted?.invoke(line)
            counts.addLine(line, cv)
        }
        for (raw in corpus.commonVoiceExtra) {
            val line = t2hk.convert(raw.trim())
            if (line.isEmpty() || !cvSeen.add(line)) continue
            // The same text may be a reserved sentence of the other files.
            if (heldOut.isReserved(line)) { reservedCv++; onReserved?.invoke(line); continue }
            onCounted?.invoke(line)
            counts.addLine(line, cv)
        }

        val hk = counts.source("HKCanCor", params.weightHkcancor)
        for (utterance in corpus.hkcancor) {
            val words = utterance.map { t2hk.convert(it.trim()) }.filter { it.isNotEmpty() }
            if (words.isEmpty()) continue
            val text = utteranceText(words)
            if (heldOut.isReserved(text)) {
                reservedHk++
                onReserved?.invoke(text)
                heldOut.caseOf(text, TAG_HKCANCOR)?.let { hkCases.add(it) }
                continue
            }
            onCounted?.invoke(text)
            // The corpus is word-segmented: its word boundaries are kept.
            counts.addLine(words.joinToString(CorpusTokenizer.WORD_BREAK.toString()), hk)
        }

        val zj = counts.source("zoengjyutgaai", params.weightZoengjyutgaai)
        for (raw in corpus.zoengjyutgaai) counts.addLine(t2hk.convert(raw), zj)

        val wiki = counts.source("Cantonese Wikipedia", params.weightWikipedia)
        for (raw in corpus.wikipedia) counts.addLine(t2hk.convert(raw), wiki, dedupe = true, englishClass = params.englishClassFromWikipedia)

        report.append("source\tunits per occurrence\tlines\tchains\ttokens\t<en> tokens\tpair occurrences\tof them with <en> on the left\trepeated chains skipped\n")
        for (s in counts.sources) {
            report.append("${s.name}\t${s.weight}\t${s.lines}\t${s.chains}\t${s.tokens}\t${s.englishTokens}\t${s.pairOccurrences}\t${s.englishPairOccurrences}\t${s.repeatedChains}\n")
        }
        val totalUnits = counts.sources.sumOf { it.pairOccurrences * it.weight }.coerceAtLeast(1)
        report.append("share of the count units: " + counts.sources.joinToString(", ") {
            "${it.name} %.1f%%".format(java.util.Locale.ROOT, 100.0 * it.pairOccurrences * it.weight / totalUnits)
        } + "\n")
        report.append("Common Voice: $cvRepeated repeated lines dropped\n")

        val pruned = BigramPruner.prune(lexicon, counts, tokenizer.enToken, params, model)
        report.append(pruned.report)

        // ---- the held-out case file ----
        fun pick(cases: List<HeldOutCase>): List<HeldOutCase> =
            cases.distinctBy { it.template }
                .sortedWith(compareBy<HeldOutCase>({ HeldOut.hash(it.expected) xor Long.MIN_VALUE }, { it.expected }))
                .take(params.heldOutCasesPerSource)
        val pickedCv = pick(cvCases)
        val cvTemplates = pickedCv.mapTo(HashSet()) { it.template }
        val pickedHk = pick(hkCases.filter { it.template !in cvTemplates })
        val cases = pickedCv.sortedBy { it.expected } + pickedHk.sortedBy { it.expected }
        report.append("held out (1 line in ${params.heldOutModulus} by a hash of its text): Common Voice $reservedCv lines, ${cvCases.size} with a usable stretch, ${pickedCv.size} cases; ")
            .append("HKCanCor $reservedHk utterances, ${hkCases.size} with a usable stretch, ${pickedHk.size} cases\n")
        return BigramStageResult(pruned.table, cases, report.toString())
    }

    // ---- file handling ----

    /** Lines of a `.bz2` file, decompressed by the `bzip2` program (the JDK has no bzip2 reader). */
    fun <T> bzip2Lines(file: File, block: (Sequence<String>) -> T): T {
        val process = try {
            ProcessBuilder("bzip2", "-dc", file.path).redirectError(ProcessBuilder.Redirect.DISCARD).start()
        } catch (e: java.io.IOException) {
            throw IllegalStateException("cannot run 'bzip2' to read ${file.name}; install it and run Stage A again (${e.message})")
        }
        try {
            val result = process.inputStream.bufferedReader(Charsets.UTF_8).use { reader -> block(reader.lineSequence()) }
            check(process.waitFor() == 0) { "bzip2 failed on ${file.name}" }
            return result
        } finally {
            process.destroy()
        }
    }

    private val COMMON_VOICE_ZH_HK = listOf("sentence-collector.txt")
    private val COMMON_VOICE_ZH_HK_EXTRA = listOf("hkgov.txt", "mtr.txt", "advertise.txt")
    private val ZOENGJYUTGAAI_SPLITS = listOf("saamgwokjinji", "seoiwuzyun")
    const val WIKIPEDIA_FILE = "zh_yuewiki_content-20261206-00000.json.bz2"

    /** Fetches and verifies every corpus file, checks the licence statements, and runs [build]. */
    fun run(fetch: SourceFetcher, lexicon: Lexicon, t2hk: T2Hk, log: (String) -> Unit): BigramStageResult {
        fun requireLicence(what: String, ok: Boolean) =
            check(ok) { "$what: the licence statement is not the one recorded in NOTICE.md. Stop and review before using it." }
        requireLicence("common-voice/LICENSE", fetch.text("common-voice", "LICENSE").trimStart().startsWith("CC0 1.0 Universal"))
        requireLicence("hkcancor/LICENSE", fetch.text("hkcancor", "LICENSE").trimStart().startsWith("Creative Commons Attribution 4.0 International Public License"))
        requireLicence("zoengjyutgaai/README.md", fetch.text("zoengjyutgaai", "README.md").lineSequence().take(40).any { it.trim() == "license: cc0-1.0" })

        val hkcancor = ArrayList<List<String>>()
        ZipInputStream(ByteArrayInputStream(fetch.bytes("hkcancor", "hkcancor-utf8.zip"))).use { zip ->
            val files = java.util.TreeMap<String, String>()
            while (true) {
                val entry = zip.nextEntry ?: break
                if (entry.isDirectory) continue
                files[entry.name] = String(zip.readBytes(), Charsets.UTF_8)
            }
            check(files.isNotEmpty()) { "hkcancor-utf8.zip: no transcripts" }
            for (text in files.values) hkcancor.addAll(CorpusParsers.hkcancor(text))
        }
        val commonVoice = COMMON_VOICE_ZH_HK.flatMap { CorpusParsers.commonVoice(fetch.text("common-voice-zh-hk", it)) } +
            CorpusParsers.commonVoice(fetch.text("common-voice-yue", "sentence-collector.txt"))
        val commonVoiceExtra = COMMON_VOICE_ZH_HK_EXTRA.flatMap { CorpusParsers.commonVoice(fetch.text("common-voice-zh-hk", it)) }
        val zoengjyutgaai = ZOENGJYUTGAAI_SPLITS.flatMap { CorpusParsers.zoengjyutgaai(fetch.text("zoengjyutgaai-$it", "metadata.csv")) }
        val wikipediaFile = fetch.file("yuewiki", WIKIPEDIA_FILE)

        log("bigrams: counting (${hkcancor.size} HKCanCor utterances, ${commonVoice.size + commonVoiceExtra.size} Common Voice lines, ${zoengjyutgaai.size} zoengjyutgaai clips, Wikipedia from ${wikipediaFile.name})")
        return bzip2Lines(wikipediaFile) { lines ->
            build(CorpusInputs(lines.mapNotNull { CorpusParsers.cirrusArticleText(it) }, hkcancor, commonVoice, commonVoiceExtra, zoengjyutgaai), lexicon, t2hk)
        }
    }
}
