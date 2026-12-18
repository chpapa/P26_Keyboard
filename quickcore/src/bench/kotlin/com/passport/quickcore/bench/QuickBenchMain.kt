package com.passport.quickcore.bench

import com.passport.quickcore.QuickDecoder
import com.passport.quickcore.QuickVariant
import com.passport.quickcore.StaticModel
import java.io.File
import java.io.RandomAccessFile
import java.nio.channels.FileChannel
import java.util.Locale
import kotlin.system.exitProcess

/**
 * `./gradlew :quickcore:quickBench`
 *
 * ```
 * --model <quick.bin> --table <quick-table.tsv> --cases <dir> --baseline <file> --report <file>
 *   [--update-baseline] [--variant cj3|cj5] [--tuning name=value,...]... [--quiet]
 *   [--explain "letters|left context"] [--words <zh-words.tsv>]
 * ```
 *
 * Every `*.tsv` in the case directory except the baseline is a set, named after the file. With
 * `--tuning` (repeatable) only a one-line summary per setting is printed; this is the tuning loop.
 */
object QuickBenchMain {
    /** Size of the generated collision check: the most frequent Chinese words, and English words up to about rank 5000. */
    private const val CHINESE_WORDS = 20000
    private const val ENGLISH_MAX_COST = 88

    private fun fail(message: String): Nothing {
        System.err.println("quickBench: $message")
        exitProcess(2)
    }

    fun openModel(file: File): StaticModel = RandomAccessFile(file, "r").use { f ->
        StaticModel.open(f.channel.map(FileChannel.MapMode.READ_ONLY, 0, f.length()))
    }

    fun applyTuning(base: QuickDecoder.Tuning, spec: String): QuickDecoder.Tuning {
        var t = base
        for (pair in spec.split(',')) {
            if (pair.isBlank()) continue
            val name = pair.substringBefore('=').trim()
            val v = pair.substringAfter('=').trim().toInt()
            t = when (name) {
                "zhToEn" -> t.copy(zhToEn = v)
                "enToZh" -> t.copy(enToZh = v)
                "backoff" -> t.copy(backoff = v)
                "enToEn" -> t.copy(enToEn = v)
                "splitPenalty" -> t.copy(splitPenalty = v)
                "literalBase" -> t.copy(literalBase = v)
                "literalPerLetter" -> t.copy(literalPerLetter = v)
                "shortEnglish1" -> t.copy(shortEnglish1 = v)
                "shortEnglish2" -> t.copy(shortEnglish2 = v)
                "shortEnglish3" -> t.copy(shortEnglish3 = v)
                "innerCapital" -> t.copy(innerCapital = v)
                "rawEcho" -> t.copy(rawEcho = v)
                "knownEnglishLead" -> t.copy(knownEnglishLead = v)
                "knownEnglishLetters" -> t.copy(knownEnglishLetters = v)
                "usedEnglishLead" -> t.copy(usedEnglishLead = v)
                "wholeRunReadings" -> t.copy(wholeRunReadings = v)
                "wholeRunWords" -> t.copy(wholeRunWords = v)
                "prefixWords" -> t.copy(prefixWords = v)
                "nBestMargin" -> t.copy(nBestMargin = v)
                "beam" -> t.copy(beam = v)
                "backPointers" -> t.copy(backPointers = v)
                "charArcs" -> t.copy(charArcs = v)
                "wordArcs" -> t.copy(wordArcs = v)
                else -> fail("unknown tuning name '$name'")
            }
        }
        return t
    }

    @JvmStatic
    fun main(args: Array<String>) {
        val options = HashMap<String, String>()
        val tunings = ArrayList<String>()
        var update = false
        var quiet = false
        var i = 0
        while (i < args.size) {
            when (val a = args[i]) {
                "--update-baseline" -> { update = true; i++ }
                "--quiet" -> { quiet = true; i++ }
                "--tuning" -> { tunings.add(args.getOrNull(i + 1) ?: fail("--tuning needs a value")); i += 2 }
                else -> {
                    if (!a.startsWith("--") || i + 1 >= args.size) fail("bad argument '$a'")
                    options[a] = args[i + 1]
                    i += 2
                }
            }
        }
        fun file(name: String) = File(options[name] ?: fail("missing $name"))
        val model = openModel(file("--model"))
        val tableText = file("--table").readText(Charsets.UTF_8)
        val baselineFile = file("--baseline")
        val variants = options["--variant"]?.let { listOf(QuickVariant.fromId(it) ?: fail("unknown variant $it")) } ?: QuickVariant.values().toList()
        val sets = (file("--cases").listFiles() ?: fail("no case directory"))
            .filter { it.name.endsWith(".tsv") && it.name != baselineFile.name }
            .sortedBy { if (it.nameWithoutExtension == QuickBench.CORE_SET) "" else it.name }
            .map { it.nameWithoutExtension to BenchCases.parse(it.nameWithoutExtension, it.readText(Charsets.UTF_8)) }
        if (sets.isEmpty()) fail("no case files in ${file("--cases")}")
        val tables = variants.map { CodeTable.parse(tableText, it) }
        val defaults = QuickDecoder.Tuning.of(model)
        // Optional: zh-words.tsv (word, count) for the generated collision check.
        val words = options["--words"]?.let { path ->
            File(path).readLines(Charsets.UTF_8).filter { it.isNotEmpty() && !it.startsWith("#") }
                .map { it.substringBefore('\t') to it.substringAfter('\t').toLong() }
        }

        options["--explain"]?.let { spec ->
            // --explain "<letters>[|<left context>]"  (with at most one --tuning)
            val tuning = applyTuning(defaults, tunings.firstOrNull() ?: "")
            for (table in tables) {
                val raw = spec.substringBefore('|')
                val context = spec.substringAfter('|', "").ifEmpty { null }
                val engine = QuickBench.engine(model, table.variant, tuning)
                println("${table.variant.id} $raw" + (context?.let { " after $it" } ?: ""))
                engine.candidates(raw, context).take(12).forEachIndexed { index, c ->
                    println("  ${index + 1}. ${c.text}/${c.consumed} ${c.kind} " + c.segments.joinToString(" ") { "${it.text}[${it.start},${it.end})" })
                }
                for (end in 1..engine.decoder.decodedLength) {
                    val list = engine.decoder.nBest(end, 4, Int.MAX_VALUE / 4)
                    println("  [0,$end): " + list.joinToString("  ") { r -> String.format(Locale.ROOT, "%.2f ", r.cost / 8.0) + r.segments.joinToString("+") { it.text } })
                }
            }
            return
        }

        if (tunings.isNotEmpty()) {
            for (spec in tunings) {
                val tuning = applyTuning(defaults, spec)
                val line = StringBuilder(String.format(Locale.ROOT, "%-44s", spec.ifEmpty { "(defaults)" }))
                for (table in tables) for ((name, cases) in sets) {
                    val r = QuickBench.runSet(model, table, name, cases, tuning)
                    line.append(String.format(Locale.ROOT, " | %s %s top1 %5.1f page %5.1f picks %.3f turns %.3f kspc %.3f classic %.3f fail %d",
                        table.variant.id, name, r.top1, r.firstPage, r.picksPerSentence, r.pageTurnsPerSentence, r.kspc, r.classicKspc, r.failures))
                }
                for (table in tables) {
                    val ch = QuickBench.charAccuracy(model, table, tuning)
                    line.append(String.format(Locale.ROOT, " | %s chars top1 %.2f page %.2f", table.variant.id, ch.top1, ch.firstPage))
                }
                if (words != null) for (table in tables) {
                    val zh = QuickBench.chineseWords(model, table, words, CHINESE_WORDS, tuning)
                    val en = QuickBench.englishWords(model, table.variant, ENGLISH_MAX_COST, tuning)
                    line.append(String.format(Locale.ROOT, " | %s zh-words top1 %.2f en-first %.2f | en-words top1 %.1f zh-first %.1f",
                        table.variant.id, zh.first, zh.otherLanguageFirst, en.first, en.otherLanguageFirst))
                }
                println(line)
            }
            return
        }

        val baseline = if (baselineFile.isFile) Baseline.parse(baselineFile.readText(Charsets.UTF_8)) else null
        val runs = tables.map { table ->
            QuickBench.VariantRun(
                table.variant,
                sets.map { (name, cases) -> QuickBench.runSet(model, table, name, cases) },
                QuickBench.charAccuracy(model, table),
                QuickBench.latency(model, table, sets.flatMap { it.second }),
                words?.let { QuickBench.chineseWords(model, table, it, CHINESE_WORDS) },
                words?.let { QuickBench.englishWords(model, table.variant, ENGLISH_MAX_COST) },
                QuickBench.latencyLongRuns(model, table, sets.flatMap { it.second }),
                QuickBench.latencyFullDecode(model, table, sets.flatMap { it.second }),
            )
        }
        val report = QuickBench.report(model, defaults, runs, baseline)
        val reportFile = file("--report")
        reportFile.parentFile?.mkdirs()
        reportFile.writeText(report, Charsets.UTF_8)
        if (!quiet) println(report.substringBefore("## Whole-run top-1 by tag").trim())
        println("report: $reportFile")

        val all = runs.flatMap { it.sets }
        if (update) {
            baselineFile.writeText(Baseline.render(all), Charsets.UTF_8)
            println("baseline rewritten: $baselineFile")
            return
        }
        if (baseline == null) fail("no baseline at $baselineFile; run with -PquickBenchUpdateBaseline to create it")
        val regressions = all.filter { it.set == QuickBench.CORE_SET }.flatMap { QuickBench.regressions(it, baseline) }
        if (regressions.isNotEmpty()) {
            System.err.println("quickBench: the core set regressed against the baseline:")
            regressions.forEach { System.err.println("  $it") }
            exitProcess(1)
        }
    }
}
