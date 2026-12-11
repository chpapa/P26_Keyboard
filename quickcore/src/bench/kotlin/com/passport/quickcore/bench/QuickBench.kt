package com.passport.quickcore.bench

import com.passport.quickcore.Candidate
import com.passport.quickcore.QuickDecoder
import com.passport.quickcore.QuickEngine
import com.passport.quickcore.QuickLearning
import com.passport.quickcore.QuickVariant
import com.passport.quickcore.StaticModel
import java.util.Locale

/** What happened to one case. */
class CaseResult(
    val case: EncodedCase,
    /** 1-based position of the expected whole-run text in the candidate list, 0 if it is not offered. */
    val rank: Int,
    /** The first candidates, as `text/consumed`. */
    val shown: List<String>,
    val picks: Int,
    val pageTurns: Int,
    /** Times the simulated user committed raw letters with Enter. */
    val rawCommits: Int,
    /** The simulated user could not produce the expected text. */
    val failed: Boolean,
    val keys: Int,
    val classicKeys: Int,
    val chars: Int,
    val trace: String,
)

class SetResult(val set: String, val variant: QuickVariant, val cases: List<CaseResult>) {
    private fun share(n: Int) = if (cases.isEmpty()) 0.0 else 100.0 * n / cases.size
    val top1: Double get() = share(cases.count { it.rank == 1 })
    val firstPage: Double get() = share(cases.count { it.rank in 1..QuickBench.PAGE })
    val failures: Int get() = cases.count { it.failed }
    val picksPerSentence: Double get() = cases.filter { !it.failed }.let { ok -> if (ok.isEmpty()) 0.0 else ok.sumOf { it.picks }.toDouble() / ok.size }
    val pageTurnsPerSentence: Double get() = cases.filter { !it.failed }.let { ok -> if (ok.isEmpty()) 0.0 else ok.sumOf { it.pageTurns }.toDouble() / ok.size }
    val kspc: Double get() = cases.filter { !it.failed }.let { ok -> ok.sumOf { it.keys }.toDouble() / ok.sumOf { it.chars }.coerceAtLeast(1) }
    val classicKspc: Double get() = cases.filter { !it.failed }.let { ok -> ok.sumOf { it.classicKeys }.toDouble() / ok.sumOf { it.chars }.coerceAtLeast(1) }

    /** The metrics that are stored in the baseline, in a fixed order. */
    fun metrics(): List<Pair<String, Double>> = listOf(
        "top1" to top1,
        "firstPage" to firstPage,
        "picksPerSentence" to picksPerSentence,
        "pageTurnsPerSentence" to pageTurnsPerSentence,
        "kspc" to kspc,
        "classicKspc" to classicKspc,
        "failures" to failures.toDouble(),
    )
}

class CharAccuracy(val top1: Double, val firstPage: Double, val characters: Int)

/**
 * The generated collision check: frequent Chinese words and English words typed alone.
 * [first] and [firstPage] are frequency-weighted shares in percent; [otherLanguageFirst] is the share
 * where the first candidate is a reading in the other language.
 */
class IsolatedAccuracy(val items: Int, val first: Double, val firstPage: Double, val otherLanguageFirst: Double)

class Latency(val samples: Int, val p50Micros: Double, val p95Micros: Double, val maxMicros: Double)

class Baseline(val ranks: Map<String, Int>, val metrics: Map<String, Double>) {
    companion object {
        fun key(variant: QuickVariant, set: String, case: BenchCase) = "${variant.id}\t$set\t${case.template}\t${case.leftContext ?: ""}"
        fun metricKey(variant: QuickVariant, set: String, name: String) = "${variant.id}\t$set\t$name"

        fun parse(text: String): Baseline {
            val ranks = HashMap<String, Int>()
            val metrics = HashMap<String, Double>()
            for (line in text.lineSequence()) {
                if (line.isBlank() || line.startsWith("#")) continue
                val f = line.split('\t')
                if (f[0] == "=" && f.size == 5) {
                    metrics["${f[1]}\t${f[2]}\t${f[3]}"] = f[4].toDouble()
                } else if (f.size == 5) {
                    ranks["${f[0]}\t${f[1]}\t${f[2]}\t${f[3]}"] = f[4].toInt()
                } else {
                    throw BenchFormatException("baseline: bad row '$line'")
                }
            }
            return Baseline(ranks, metrics)
        }

        fun render(results: List<SetResult>): String {
            val sb = StringBuilder()
            sb.append("# Benchmark baseline of the 速成 decoder. Licence of this file: CC0-1.0.\n")
            sb.append("# Written by ./gradlew :quickcore:quickBench -PquickBenchUpdateBaseline. Do not edit by hand.\n")
            sb.append("# The core set gates the build: a case may not fall into a worse class than recorded here\n")
            sb.append("# (first candidate, first page, listed later, not offered).\n")
            sb.append("# metric rows: =\tvariant\tset\tmetric\tvalue\n")
            sb.append("# case rows: variant\tset\ttemplate\tleft context\trank of the expected text (0 = not offered)\n")
            for (r in results) for ((name, value) in r.metrics()) {
                sb.append("=\t${r.variant.id}\t${r.set}\t$name\t${QuickBench.fmt(value)}\n")
            }
            for (r in results) for (c in r.cases) {
                sb.append(key(r.variant, r.set, c.case.case)).append('\t').append(c.rank).append('\n')
            }
            return sb.toString()
        }
    }
}

object QuickBench {
    /** Candidates on one page of the strip; Z+Q…O pick them. */
    const val PAGE = 9
    /** A pick is the chord Z + key; so is a page turn (Z+P). A raw commit is Enter. */
    const val KEYS_PER_PICK = 2
    const val KEYS_PER_PAGE_TURN = 2
    const val KEYS_PER_RAW_COMMIT = 1

    const val CORE_SET = "core"

    fun fmt(v: Double): String = String.format(Locale.ROOT, "%.3f", v)

    fun engine(model: StaticModel, variant: QuickVariant, tuning: QuickDecoder.Tuning? = null): QuickEngine =
        QuickEngine(model, variant, QuickLearning.None, tuning ?: QuickDecoder.Tuning.of(model))

    fun runSet(model: StaticModel, table: CodeTable, set: String, cases: List<BenchCase>, tuning: QuickDecoder.Tuning? = null): SetResult {
        val engine = engine(model, table.variant, tuning)
        return SetResult(set, table.variant, cases.map { runCase(model, engine, BenchCases.encode(it, table)) })
    }

    private fun label(c: Candidate) = "${c.text}/${c.consumed}"

    /** With [learn], the simulated user's picks and raw commits are reported to the engine's learning hooks. */
    fun runCase(model: StaticModel, engine: QuickEngine, case: EncodedCase, learn: Boolean = false): CaseResult {
        val raw = case.raw
        val context = case.case.leftContext
        val all = engine.candidates(raw, context)
        val rank = all.indexOfFirst { it.consumed == raw.length && it.text == case.case.expected } + 1
        val shown = all.take(5).map(::label)

        // The simulated user: on the first page that has a correct candidate, pick the one that
        // covers the most; letters that are already what is wanted are committed as they are.
        var unit = 0
        var offset = 0
        var left = context
        var picks = 0
        var pageTurns = 0
        var rawCommits = 0
        var failed = false
        val trace = StringBuilder()
        val units = case.units
        while (unit < units.size) {
            val rest = raw.substring(offset)
            if (unit == units.size - 1 && !units[unit].chinese && units[unit].text == rest) {
                rawCommits++
                if (learn) engine.onRawCommitted(rest)
                trace.append("[Enter ").append(rest).append("] ")
                break
            }
            val list = if (offset == 0) all else engine.candidates(rest, left)
            // What is correct for each number of consumed letters.
            val wanted = HashMap<Int, String>()
            val text = StringBuilder()
            for (v in unit until units.size) {
                text.append(units[v].text)
                wanted[units[v].end - offset] = text.toString()
            }
            var bestIndex = -1
            var page = 0
            while (page * PAGE < list.size && bestIndex < 0) {
                for (i in page * PAGE until minOf(list.size, (page + 1) * PAGE)) {
                    val c = list[i]
                    if (wanted[c.consumed] == c.text && (bestIndex < 0 || c.consumed > list[bestIndex].consumed)) bestIndex = i
                }
                if (bestIndex < 0) page++
            }
            if (bestIndex >= 0) {
                val c = list[bestIndex]
                if (learn) engine.onPicked(rest, c, left)
                picks++
                pageTurns += page
                trace.append('[').append(c.text).append(" #").append(bestIndex + 1).append("] ")
                left = (left ?: "") + c.text
                offset += c.consumed
                while (unit < units.size && units[unit].end <= offset) unit++
            } else if (!units[unit].chinese && units[unit].text == raw.substring(units[unit].start, units[unit].end)) {
                // English that no candidate offers: typed as its own run and committed with Enter.
                rawCommits++
                if (learn) engine.onRawCommitted(units[unit].text)
                trace.append("[Enter ").append(units[unit].text).append("] ")
                left = (left ?: "") + units[unit].text
                offset = units[unit].end
                unit++
            } else {
                failed = true
                trace.append("[no candidate for ").append(units[unit].text).append("] ")
                break
            }
        }

        // Classic one-character 速成 with the same table: code, page keys, one selection key.
        var classic = 0
        var chars = 0
        for (u in units) {
            chars += u.text.codePointCount(0, u.text.length)
            if (!u.chinese) {
                classic += u.end - u.start
                continue
            }
            val list = model.chars(engine.variant, raw, u.start, u.end)
            val at = list.indexOfFirst { model.wordText(it) == u.text }
            classic += (u.end - u.start) + 1 + (if (at < 0) 0 else at / PAGE)
        }
        val keys = raw.length + picks * KEYS_PER_PICK + pageTurns * KEYS_PER_PAGE_TURN + rawCommits * KEYS_PER_RAW_COMMIT
        return CaseResult(case, rank, shown, picks, pageTurns, rawCommits, failed, keys, classic, chars, trace.toString().trim())
    }

    /** Every character with a frequency typed alone by its primary code. */
    fun charAccuracy(model: StaticModel, table: CodeTable, tuning: QuickDecoder.Tuning? = null): CharAccuracy {
        val engine = engine(model, table.variant, tuning)
        var total = 0.0
        var first = 0.0
        var page = 0.0
        var n = 0
        for ((ch, freq) in table.freqOf) {
            if (freq <= 0) continue
            val code = table.codeOf.getValue(ch)
            val list = engine.candidates(code, null)
            val at = list.indexOfFirst { it.consumed == code.length && it.text == ch }
            total += freq
            n++
            if (at == 0) first += freq
            if (at in 0 until PAGE) page += freq
        }
        return CharAccuracy(100.0 * first / total, 100.0 * page / total, n)
    }

    /** The [limit] most frequent words of `zh-words.tsv` (word, count), each typed alone. */
    fun chineseWords(model: StaticModel, table: CodeTable, words: List<Pair<String, Long>>, limit: Int, tuning: QuickDecoder.Tuning? = null): IsolatedAccuracy {
        val engine = engine(model, table.variant, tuning)
        var total = 0.0
        var first = 0.0
        var page = 0.0
        var other = 0.0
        var n = 0
        for ((word, count) in words.sortedWith(compareBy({ -it.second }, { it.first })).take(limit)) {
            val code = StringBuilder()
            var i = 0
            while (i < word.length) {
                val len = Character.charCount(word.codePointAt(i))
                code.append(table.codeOf[word.substring(i, i + len)] ?: break)
                i += len
            }
            if (i < word.length) continue
            val list = engine.candidates(code.toString(), null)
            val at = list.indexOfFirst { it.consumed == code.length && it.text == word }
            total += count
            n++
            if (at == 0) first += count
            if (at in 0 until PAGE) page += count
            if (list.isNotEmpty() && list[0].segments.any { it.lang == com.passport.quickcore.Segment.Lang.EN }) other += count
        }
        return IsolatedAccuracy(n, 100.0 * first / total, 100.0 * page / total, 100.0 * other / total)
    }

    /** Every English word of the model up to [maxCost], typed alone in lower case; weighted by its probability. */
    fun englishWords(model: StaticModel, variant: QuickVariant, maxCost: Int, tuning: QuickDecoder.Tuning? = null): IsolatedAccuracy {
        val engine = engine(model, variant, tuning)
        var total = 0.0
        var first = 0.0
        var page = 0.0
        var other = 0.0
        var n = 0
        for (index in 0 until model.englishCount) {
            val cost = model.englishCost(index)
            if (cost > maxCost) continue
            val key = model.englishKey(index)
            if (key.length < 2) continue
            val surface = model.englishSurface(index)
            val list = engine.candidates(key, null)
            val at = list.indexOfFirst { it.consumed == key.length && it.text == surface }
            val weight = Math.exp(-cost / 8.0)
            total += weight
            n++
            if (at == 0) first += weight
            if (at in 0 until PAGE) page += weight
            if (list.isNotEmpty() && list[0].segments.all { it.lang == com.passport.quickcore.Segment.Lang.ZH }) other += weight
        }
        return IsolatedAccuracy(n, 100.0 * first / total, 100.0 * page / total, 100.0 * other / total)
    }

    /**
     * Time of `candidates()` for every keystroke of every case, typed letter by letter on one engine
     * (the columns are reused, as in the app). [warmups] untimed rounds come first.
     */
    fun latency(model: StaticModel, table: CodeTable, cases: List<BenchCase>, tuning: QuickDecoder.Tuning? = null, warmups: Int = 5): Latency {
        val encoded = cases.map { BenchCases.encode(it, table) }
        return time(engine(model, table.variant, tuning), encoded.map { it.raw to it.case.leftContext }, warmups)
    }

    /**
     * The same for runs at the 48-letter cap: the letters of the cases joined end to end and cut
     * into runs of [length] letters.
     */
    fun latencyLongRuns(model: StaticModel, table: CodeTable, cases: List<BenchCase>, length: Int = 48, warmups: Int = 5): Latency {
        val all = cases.joinToString("") { BenchCases.encode(it, table).raw }
        val runs = all.chunked(length).filter { it.length == length }
        return time(engine(model, table.variant), runs.map { it to null }, warmups)
    }

    /** One `candidates()` call for a whole run of [length] letters on an engine that has nothing cached. */
    fun latencyFullDecode(model: StaticModel, table: CodeTable, cases: List<BenchCase>, length: Int = 48, warmups: Int = 5): Latency {
        val all = cases.joinToString("") { BenchCases.encode(it, table).raw }
        val runs = all.chunked(length).filter { it.length == length }
        val engine = engine(model, table.variant)
        val samples = ArrayList<Long>()
        repeat(warmups + 1) { round ->
            for (run in runs) {
                engine.decoder.reset()
                val t0 = System.nanoTime()
                engine.candidates(run, null)
                val t1 = System.nanoTime()
                if (round == warmups) samples.add(t1 - t0)
            }
        }
        return summarize(samples)
    }

    private fun time(engine: QuickEngine, runs: List<Pair<String, String?>>, warmups: Int): Latency {
        val samples = ArrayList<Long>()
        repeat(warmups + 1) { round ->
            for ((raw, context) in runs) {
                for (len in 1..raw.length) {
                    val prefix = raw.substring(0, len)
                    val t0 = System.nanoTime()
                    engine.candidates(prefix, context)
                    val t1 = System.nanoTime()
                    if (round == warmups) samples.add(t1 - t0)
                }
            }
        }
        return summarize(samples)
    }

    private fun summarize(samples: MutableList<Long>): Latency {
        samples.sort()
        fun at(q: Double) = if (samples.isEmpty()) 0.0 else samples[minOf(samples.size - 1, (q * samples.size).toInt())] / 1000.0
        return Latency(samples.size, at(0.50), at(0.95), if (samples.isEmpty()) 0.0 else samples.last() / 1000.0)
    }

    // ---- gate ----

    /** 0 first candidate, 1 first page, 2 listed later, 3 not offered. */
    fun rankClass(rank: Int): Int = when {
        rank == 1 -> 0
        rank in 2..PAGE -> 1
        rank > PAGE -> 2
        else -> 3
    }

    private val CLASS_NAMES = listOf("first candidate", "first page", "listed after the first page", "not offered")

    /** One message per case of [result] that is in a worse class than the baseline records. */
    fun regressions(result: SetResult, baseline: Baseline): List<String> {
        val out = ArrayList<String>()
        for (c in result.cases) {
            val before = baseline.ranks[Baseline.key(result.variant, result.set, c.case.case)] ?: continue
            if (rankClass(c.rank) > rankClass(before)) {
                out.add(
                    "benchmark ${result.set} (${result.variant.id}): ${c.case.case.id} -> ${c.case.case.expected} was " +
                        "${CLASS_NAMES[rankClass(before)]} (rank $before), now ${CLASS_NAMES[rankClass(c.rank)]} (rank ${c.rank}); shows ${c.shown.joinToString(" ")}",
                )
            }
        }
        return out
    }

    /**
     * Runs the core set for every variant and compares it with the baseline. Used by the JUnit gate
     * and by Stage B of the data build.
     */
    fun coreGate(model: StaticModel, tables: List<CodeTable>, coreCases: String, baselineText: String): List<String> {
        val cases = BenchCases.parse(CORE_SET, coreCases)
        val baseline = Baseline.parse(baselineText)
        val out = ArrayList<String>()
        for (table in tables) {
            if (!model.hasVariant(table.variant)) continue
            val result = runSet(model, table, CORE_SET, cases)
            if (cases.none { Baseline.key(table.variant, CORE_SET, it) in baseline.ranks }) {
                out.add("benchmark core (${table.variant.id}): the baseline has no row for this variant")
            }
            out.addAll(regressions(result, baseline))
        }
        return out
    }

    // ---- report ----

    class VariantRun(
        val variant: QuickVariant,
        val sets: List<SetResult>,
        val chars: CharAccuracy?,
        val latency: Latency?,
        val chineseWords: IsolatedAccuracy? = null,
        val englishWords: IsolatedAccuracy? = null,
        val latencyLongRuns: Latency? = null,
        val latencyFullDecode: Latency? = null,
    )

    fun report(model: StaticModel, tuning: QuickDecoder.Tuning, runs: List<VariantRun>, baseline: Baseline?): String {
        val sb = StringBuilder()
        sb.append("# 速成 decoder benchmark\n\n")
        sb.append("model build id: ${model.buildId}; bigram pairs: ${model.bigramCount}\n\n")
        sb.append("tuning: $tuning\n\n")
        sb.append("Keys: a pick and a page turn count as $KEYS_PER_PICK key presses (Z + key), committing raw letters as $KEYS_PER_RAW_COMMIT (Enter).\n")
        sb.append("Classic 速成: per character its code, one selection key and one key per page turn; English letters as typed, no mode-switch keys.\n\n")
        sb.append("## Metrics\n\n")
        sb.append("| variant | set | cases | whole-run top-1 % | first page % | picks/sentence | page turns/sentence | keys/char | classic keys/char | failures |\n")
        sb.append("|---|---|---|---|---|---|---|---|---|---|\n")
        for (run in runs) for (r in run.sets) {
            fun cell(name: String, value: Double): String {
                val old = baseline?.metrics?.get(Baseline.metricKey(r.variant, r.set, name))
                val v = if (name == "failures") value.toInt().toString() else String.format(Locale.ROOT, if (name == "top1" || name == "firstPage") "%.1f" else "%.3f", value)
                if (old == null || Math.abs(old - value) < 0.0005) return v
                return v + String.format(Locale.ROOT, " (%+.3f)", value - old)
            }
            sb.append("| ${r.variant.id} | ${r.set} | ${r.cases.size} | ${cell("top1", r.top1)} | ${cell("firstPage", r.firstPage)} | ")
                .append("${cell("picksPerSentence", r.picksPerSentence)} | ${cell("pageTurnsPerSentence", r.pageTurnsPerSentence)} | ")
                .append("${cell("kspc", r.kspc)} | ${cell("classicKspc", r.classicKspc)} | ${cell("failures", r.failures.toDouble())} |\n")
        }
        sb.append("\nA value in brackets is the change against the committed baseline.\n\n")
        for (run in runs) {
            run.chars?.let {
                sb.append(String.format(Locale.ROOT, "%s single codes, frequency-weighted over %d characters: first candidate %.1f%%, first page %.1f%%\n\n", run.variant.id, it.characters, it.top1, it.firstPage))
            }
            run.chineseWords?.let {
                sb.append(String.format(Locale.ROOT, "%s the %d most frequent Chinese words typed alone, frequency-weighted: first candidate %.1f%%, first page %.1f%%, an English reading first %.2f%%\n\n", run.variant.id, it.items, it.first, it.firstPage, it.otherLanguageFirst))
            }
            run.englishWords?.let {
                sb.append(String.format(Locale.ROOT, "%s %d English words (two letters or more) typed alone, weighted by rank: first candidate %.1f%%, first page %.1f%%, a Chinese reading first %.2f%%\n\n", run.variant.id, it.items, it.first, it.firstPage, it.otherLanguageFirst))
            }
            fun latencyLine(what: String, l: Latency?) {
                if (l == null) return
                sb.append(String.format(Locale.ROOT, "%s latency of candidates(), %s, %d samples: p50 %.0f µs, p95 %.0f µs, max %.0f µs\n\n", run.variant.id, what, l.samples, l.p50Micros, l.p95Micros, l.maxMicros))
            }
            latencyLine("per keystroke over the case files", run.latency)
            latencyLine("per keystroke in 48-letter runs", run.latencyLongRuns)
            latencyLine("one call for a whole 48-letter run with nothing cached", run.latencyFullDecode)
        }
        sb.append("## Footprint\n\n")
        sb.append("quick.bin: ${model.sizeBytes} bytes; sections: ")
            .append(model.sectionNames().joinToString(", ") { "$it ${model.sectionLength(it)}" }).append("\n\n")

        sb.append("## Whole-run top-1 by tag\n\n| variant | set | tag | cases | top-1 % | first page % |\n|---|---|---|---|---|---|\n")
        for (run in runs) for (r in run.sets) {
            val tags = r.cases.flatMap { it.case.case.tags }.distinct().sorted()
            for (tag in tags) {
                val of = r.cases.filter { tag in it.case.case.tags }
                sb.append(String.format(Locale.ROOT, "| %s | %s | %s | %d | %.1f | %.1f |\n", r.variant.id, r.set, tag, of.size,
                    100.0 * of.count { it.rank == 1 } / of.size, 100.0 * of.count { it.rank in 1..PAGE } / of.size))
            }
        }

        if (baseline != null) {
            sb.append("\n## Changes against the baseline\n\n")
            var any = false
            for (run in runs) for (r in run.sets) for (c in r.cases) {
                val before = baseline.ranks[Baseline.key(r.variant, r.set, c.case.case)]
                if (before == c.rank) continue
                any = true
                val what = when {
                    before == null -> "new"
                    rankClass(c.rank) > rankClass(before) -> "WORSE"
                    rankClass(c.rank) < rankClass(before) -> "better"
                    else -> "moved"
                }
                sb.append("- $what: ${r.variant.id} ${r.set} `${c.case.case.id}` → ${c.case.case.expected}: rank ${before ?: "-"} → ${c.rank}; shows ${c.shown.joinToString(" ")}\n")
            }
            if (!any) sb.append("none\n")
        }

        sb.append("\n## Cases where the expected text is not the first candidate\n\n")
        for (run in runs) for (r in run.sets) {
            sb.append("### ${r.variant.id} ${r.set}\n\n")
            for (c in r.cases.filter { it.rank != 1 }.sortedWith(compareBy({ -rankClass(it.rank) }, { -it.rank }))) {
                sb.append("- `${c.case.case.id}` (${c.case.raw}) → ${c.case.case.expected} [${c.case.case.tags.joinToString(",")}]: rank ${c.rank}; shows ${c.shown.joinToString(" ")}; user: ${c.trace}\n")
            }
            sb.append('\n')
        }
        return sb.toString()
    }
}
