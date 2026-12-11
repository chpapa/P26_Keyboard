package com.passport.dictgen

import java.io.ByteArrayInputStream
import java.io.File
import java.util.zip.ZipInputStream

/** Tunable constants of Stage A. Changing one changes the committed intermediates. */
class StageAParams(
    /** Source weights of the mixed frequency; they sum to 1. */
    val weightEssayCantonese: Double = 0.45,
    val weightRimeEssay: Double = 0.15,
    val weightWordsHk: Double = 0.40,
    /** Selection bonus for words attested in a Cantonese lexicon (CanCLID word.csv or words.hk). */
    val lexiconBonus: Double = 3.0,
    /**
     * Words that only essay-cantonese knows (not in rime-essay, CanCLID or words.hk) are mostly given
     * names and fragments from one fiction-like source; their count is multiplied by this.
     */
    val unattestedDamp: Double = 0.05,
    /**
     * OpenCC's Hong Kong table follows the government's reference glyph list, which for some pairs is
     * not what Hong Kong people type (揾 for 搵, 説 for 說, 衞 for 衛). A pair is turned round when the
     * words.hk character counts, which are written in Hong Kong usage, show the OpenCC source form at
     * least [variantMinCount] times and at least [variantUsageRatio] times as often as the target form.
     */
    val variantMinCount: Long = 20,
    val variantUsageRatio: Double = 2.0,
    /** Words taken by frequency before lexicon-only words fill the rest. */
    val frequencyWordBudget: Int = 90_000,
    val maxWords: Int = 100_000,
    /** Phrase keys hold at most 12 letters; longer words are composed by the decoder. */
    val maxKeyLetters: Int = 12,
)

/** Parsed upstream data, independent of where it came from, so tests can build it from fixtures. */
class StageAInputs(
    val unihan: UnihanData,
    val hkscs: List<HkscsEntry>,
    /** cin-tables `cangjie.cin` (CNS 11643 conventions), cross-check only. */
    val cnsCangjie: CodeTable,
    /** ibus-table-chinese `cangjie3.txt`, cross-check only. */
    val ibusCangjie3: CodeTable,
    /** ibus-table-chinese `cangjie5.txt`, the Cangjie 5 source. */
    val ibusCangjie5: CodeTable,
    val hkVariants: Map<String, String>,
    val hkVariantsPhrases: Map<String, String>,
    val essayCantonese: List<Pair<String, Long>>,
    val rimeEssay: List<Pair<String, Long>>,
    val wordsHkCharCount: List<Pair<String, Long>>,
    val wordsHkWordCount: List<Pair<String, Long>>,
    val canclidWords: List<String>,
    val overrides: List<OverrideRow>,
    /** Lines of the app's `EnglishWords.txt`, most frequent first. */
    val englishWords: List<String>,
)

class StageAResult(
    val chars: List<CharRow>,
    val words: List<WordRow>,
    val english: List<EnglishRow>,
    val report: String,
)

object StageA {
    private const val PPB = 1e9

    fun build(inputs: StageAInputs, params: StageAParams = StageAParams()): StageAResult {
        val report = StringBuilder()
        val codes = buildCodes(inputs, report)
        val t2hk = T2Hk(inputs.hkVariantsPhrases, usageCheckedVariants(inputs, params, report))
        val table = codes.associateBy { it.char }

        // ---- frequencies on one scale (steps 5-7) ----
        fun counts(name: String, rows: List<Pair<String, Long>>, singleOnly: Boolean = false, multiOnly: Boolean = false): Map<String, Long> {
            val out = HashMap<String, Long>()
            var outside = 0L
            val examples = ArrayList<Pair<String, Long>>()
            for ((raw, count) in rows) {
                val text = t2hk.convert(raw.trim())
                if (text.isEmpty()) continue
                val single = isSingleCodePoint(text)
                if ((singleOnly && !single) || (multiOnly && single)) continue
                if (!allInTable(text, table)) {
                    outside++
                    if (!single) examples.add(text to count)
                    continue
                }
                out.merge(text, count, Long::plus)
            }
            report.append("$name: ${rows.size} rows, ${out.size} usable entries after t2hk, $outside dropped (characters outside the table)\n")
            if (examples.isNotEmpty()) {
                report.append("  dropped words, highest count first: ")
                    .append(examples.sortedWith(compareBy({ -it.second }, { it.first })).take(40).joinToString(" ") { "${it.first}(${it.second})" })
                    .append('\n')
            }
            return out
        }
        report.append("\n== Frequency sources ==\n")
        val ec = counts("essay-cantonese", inputs.essayCantonese)
        val re = counts("rime-essay", inputs.rimeEssay)
        val whk = HashMap<String, Long>().apply {
            putAll(counts("words.hk charcount", inputs.wordsHkCharCount, singleOnly = true))
            putAll(counts("words.hk existingwordcount (multi-character rows)", inputs.wordsHkWordCount, multiOnly = true))
        }
        val canclid = HashSet<String>()
        var canclidOutside = 0
        for (raw in inputs.canclidWords) {
            val text = t2hk.convert(raw.trim())
            if (isSingleCodePoint(text) || text.isEmpty()) continue
            if (allInTable(text, table)) canclid.add(text) else canclidOutside++
        }
        report.append("CanCLID word.csv: ${inputs.canclidWords.size} rows, ${canclid.size} usable words, $canclidOutside dropped (characters outside the table)\n")

        val nEc = ec.values.sum().toDouble().coerceAtLeast(1.0)
        val nRe = re.values.sum().toDouble().coerceAtLeast(1.0)
        val nWhk = whk.values.sum().toDouble().coerceAtLeast(1.0)
        fun ppb(text: String): Double = PPB * (
            params.weightEssayCantonese * (ec[text] ?: 0L) / nEc +
                params.weightRimeEssay * (re[text] ?: 0L) / nRe +
                params.weightWordsHk * (whk[text] ?: 0L) / nWhk
            )

        val chars = codes.map { row ->
            val p = ppb(row.char)
            row.copy(freq = if (p > 0) Math.round(p).coerceAtLeast(1) else 0)
        }
        report.append("characters with a frequency: ${chars.count { it.freq > 0 }} of ${chars.size}\n")

        // ---- word selection (step 7) ----
        class Scored(val word: String, val count: Long, val score: Double)
        val scored = ArrayList<Scored>()
        var tooLong = 0
        val candidates = HashSet<String>()
        for (source in listOf(ec.keys, re.keys, whk.keys, canclid)) for (w in source) if (!isSingleCodePoint(w)) candidates.add(w)
        val lexiconOnly = ArrayList<String>()
        var damped = 0
        for (w in candidates) {
            if (keyLetters(w, table, cj5 = false) > params.maxKeyLetters || keyLetters(w, table, cj5 = true) > params.maxKeyLetters) {
                tooLong++
                continue
            }
            val p = ppb(w)
            if (p <= 0.0) { lexiconOnly.add(w); continue }
            val attested = w in canclid || w in whk
            val damp = if (!attested && w in ec && w !in re) { damped++; params.unattestedDamp } else 1.0
            val count = Math.round(p * damp).coerceAtLeast(1)
            scored.add(Scored(w, count, p * damp * (if (attested) params.lexiconBonus else 1.0)))
        }
        scored.sortWith(compareBy<Scored>({ -it.score }, { it.word }))
        val kept = scored.take(params.frequencyWordBudget)
        // No frequency of their own: prefer the words made of common characters.
        val charFreq = chars.associate { it.char to it.freq }
        fun rarestChar(word: String): Long {
            var min = Long.MAX_VALUE
            var i = 0
            while (i < word.length) {
                val n = Character.charCount(word.codePointAt(i))
                min = minOf(min, charFreq.getValue(word.substring(i, i + n)))
                i += n
            }
            return min
        }
        val rarest = lexiconOnly.associateWith { rarestChar(it) }
        lexiconOnly.sortWith(compareBy<String>({ -rarest.getValue(it) }, { it }))
        val floorWords = lexiconOnly.take((params.maxWords - kept.size).coerceAtLeast(0))
        val words = (kept.map { WordRow(it.word, it.count) } + floorWords.map { WordRow(it, 1) }).sortedBy { it.word }

        report.append("\n== Words ==\n")
        report.append("candidate words (2+ characters, all characters in the table): ${candidates.size}\n")
        report.append("dropped, code longer than ${params.maxKeyLetters} letters: $tooLong\n")
        report.append("with a frequency: ${scored.size}, kept ${kept.size}, dropped ${scored.size - kept.size}")
        if (scored.size > kept.size) report.append(" (lowest kept count ${kept.last().count}; first dropped: ${scored[kept.size].word})")
        report.append('\n')
        report.append("essay-cantonese-only, unattested words damped x${params.unattestedDamp}: $damped\n")
        report.append("lexicon-only (CanCLID, no frequency anywhere): ${lexiconOnly.size}, kept ${floorWords.size} at count 1 (those whose rarest character is most frequent), dropped ${lexiconOnly.size - floorWords.size}\n")
        report.append("zh-words.tsv rows: ${words.size}\n")

        val english = buildEnglish(inputs.englishWords, report)
        return StageAResult(chars, words, english, report.toString())
    }

    /**
     * The character table of `t2hk` with the pairs turned round where Hong Kong usage goes the other
     * way (see [StageAParams.variantUsageRatio]). The phrase table is used as it is.
     */
    fun usageCheckedVariants(inputs: StageAInputs, params: StageAParams, report: StringBuilder = StringBuilder()): Map<String, String> {
        val usage = HashMap<String, Long>()
        for ((text, count) in inputs.wordsHkCharCount) usage.merge(text.trim(), count, Long::plus)
        val out = LinkedHashMap(inputs.hkVariants)
        val turned = ArrayList<String>()
        for ((from, to) in inputs.hkVariants) {
            if (from == to || !isSingleCodePoint(from) || !isSingleCodePoint(to)) continue
            val a = usage[from] ?: 0L
            val b = usage[to] ?: 0L
            if (a < params.variantMinCount || a < params.variantUsageRatio * b) continue
            // Another pair may already map to the same target; only the pair itself is turned.
            out.remove(from)
            if (to !in inputs.hkVariants) out[to] = from
            turned.add("$to→$from($a:$b)")
        }
        report.append("\n== Hong Kong variants ==\n")
        report.append("OpenCC HKVariants pairs: ${inputs.hkVariants.size}; turned round by words.hk usage: ${turned.size}\n")
        if (turned.isNotEmpty()) report.append("  ").append(turned.joinToString(" ")).append('\n')
        return out
    }

    private fun allInTable(text: String, table: Map<String, CharRow>): Boolean {
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            val n = Character.charCount(cp)
            if (text.substring(i, i + n) !in table) return false
            i += n
        }
        return true
    }

    private fun keyLetters(word: String, table: Map<String, CharRow>, cj5: Boolean): Int {
        var letters = 0
        var i = 0
        while (i < word.length) {
            val n = Character.charCount(word.codePointAt(i))
            val row = table.getValue(word.substring(i, i + n))
            letters += (if (cj5) row.cj5 else row.cj3)[0].length
            i += n
        }
        return letters
    }

    /** Steps 1-4: character set, Cangjie 3 vote and overrides, Cangjie 5, Quick reduction. Frequencies are 0 here. */
    fun buildCodes(inputs: StageAInputs, report: StringBuilder = StringBuilder()): List<CharRow> {
        val unihan = inputs.unihan
        val hkscsCodes = HashMap<String, List<String>>()
        for (e in inputs.hkscs) if (e.cangjie.isNotEmpty()) hkscsCodes[e.char] = e.cangjie
        val hkForms = inputs.hkVariants.values.filterTo(HashSet()) { isSingleCodePoint(it) }
        val dropped = LinkedHashMap<String, QuickCodes.Drop>()
        val charset = QuickCodes.characterSet(
            unihan.bigFive, inputs.hkscs.map { it.char }, unihan.hkGlyph, unihan.traditionalVariants, hkForms, dropped,
        )
        report.append("== Character set ==\n")
        report.append("Big5 (Unihan kBigFive): ${unihan.bigFive.size}; HKSCS-2016 entries: ${inputs.hkscs.size}\n")
        for (reason in QuickCodes.Drop.values()) {
            val list = dropped.filterValues { it == reason }.keys
            report.append("dropped $reason: ${list.size}")
            if (reason != QuickCodes.Drop.NOT_IDEOGRAPH) report.append("  ").append(list.sortedBy { it.codePointAt(0) }.joinToString(""))
            report.append('\n')
        }

        val overrides = inputs.overrides.associateBy { it.char }
        val rows = ArrayList<CharRow>(charset.size)
        val noCode = ArrayList<String>()
        val voted = ArrayList<String>()
        val noUnihan = ArrayList<String>()
        val disputed = ArrayList<String>()
        var cj5Fallback = 0
        var cj5Alternates = 0
        for (ch in charset) {
            val unihanFull = unihan.cangjie[ch]
            val unihanQuick = unihanFull?.let { QuickCodes.quickOf(it) }
            val named = listOf(
                "hkscs" to hkscsCodes[ch],
                "ibus-cangjie3" to inputs.ibusCangjie3[ch]?.filterNot { it.length > 1 && it[0] == 'z' },
                "cin-cangjie" to inputs.cnsCangjie[ch],
            ).filter { !it.second.isNullOrEmpty() }
            val others = named.map { QuickCodes.quickSet(it.second!!) }
            val decision = QuickCodes.voteCj3(unihanQuick, others)
            val detail = "$ch U+%04X unihan=${unihanFull ?: "-"} ".format(ch.codePointAt(0)) +
                named.joinToString(" ") { "${it.first}=${it.second!!.joinToString("/")}" }
            val flags = StringBuilder()
            if (ch in unihan.hkGlyph) flags.append(CharRow.FLAG_HK_GLYPH)
            val override = overrides[ch]
            val cj3: List<String> = when {
                override != null -> {
                    flags.append(CharRow.FLAG_OVERRIDE)
                    override.codes
                }
                decision == null -> { noCode.add(ch); continue }
                else -> {
                    when (decision.status) {
                        QuickCodes.Cj3Status.VOTED -> { flags.append(CharRow.FLAG_VOTED); voted.add("$detail => ${decision.code}") }
                        QuickCodes.Cj3Status.NO_UNIHAN -> { flags.append(CharRow.FLAG_NO_UNIHAN); noUnihan.add("$detail => ${decision.code}") }
                        QuickCodes.Cj3Status.UNIHAN -> if (others.any { unihanQuick !in it }) disputed.add("$detail => ${decision.code} (kept)")
                    }
                    listOf(decision.code)
                }
            }
            var cj5 = QuickCodes.cj5QuickCodes(inputs.ibusCangjie5[ch] ?: emptyList(), cj3[0])
            if (cj5.isEmpty()) {
                cj5 = cj3
                flags.append(CharRow.FLAG_CJ5_FALLBACK)
                cj5Fallback++
            } else if (cj5.size > 1) {
                cj5Alternates++
            }
            rows.add(CharRow(ch, cj3, cj5, 0, if (flags.isEmpty()) CharRow.NO_FLAGS else flags.toString()))
        }
        for (o in inputs.overrides) require(rows.any { it.char == o.char }) { "cj3-overrides.tsv: ${o.char} is not in the character set" }

        report.append("characters in the table: ${rows.size}\n")
        report.append("dropped, no Cangjie code in any source: ${noCode.size}  ${noCode.joinToString("")}\n")
        report.append("\n== Cangjie 3 ==\n")
        report.append("overrides applied (cj3-overrides.tsv): ${inputs.overrides.size}\n")
        inputs.overrides.forEach { report.append("  ${it.char}\t${it.codes.joinToString(",")}\t${it.reason}\n") }
        report.append("corrected by majority vote (Unihan outvoted): ${voted.size}\n")
        voted.forEach { report.append("  ").append(it).append('\n') }
        report.append("no Unihan kCangjie, code from the cross-check sources: ${noUnihan.size}\n")
        noUnihan.forEach { report.append("  ").append(it).append('\n') }
        report.append("Unihan kept although a source disagrees at Quick level: ${disputed.size}\n")
        disputed.forEach { report.append("  ").append(it).append('\n') }
        report.append("\n== Cangjie 5 ==\n")
        report.append("not in the Cangjie 5 table, Cangjie 3 code used: $cj5Fallback\n")
        report.append("characters with alternate Cangjie 5 Quick codes: $cj5Alternates\n")
        report.append("primary Quick code differs between Cangjie 3 and 5: ${rows.count { it.cj3[0] != it.cj5[0] }}\n")
        return rows
    }

    /**
     * English keys are letters only, because only letters can be composed. A word with an apostrophe
     * keeps its spelling as the surface form (`dont` -> `don't`) unless the bare letters are a word of
     * their own (`its`, `well`, `id`). `i` and its contractions get a capital.
     */
    fun buildEnglish(lines: List<String>, report: StringBuilder = StringBuilder()): List<EnglishRow> {
        val wordsInOrder = lines.map { it.trim() }.filter { it.isNotEmpty() }
        val plain = wordsInOrder.filterTo(HashSet()) { '\'' !in it }
        val seen = HashSet<String>()
        val out = ArrayList<EnglishRow>()
        var skippedShape = 0
        var skippedClash = 0
        wordsInOrder.forEachIndexed { index, word ->
            val key = word.replace("'", "")
            if (key.isEmpty() || key.length > 24 || !key.all { it in 'a'..'z' }) { skippedShape++; return@forEachIndexed }
            if (key != word && key in plain) { skippedClash++; return@forEachIndexed }
            if (!seen.add(key)) { skippedClash++; return@forEachIndexed }
            val surface = if (word == "i" || word.startsWith("i'")) "I" + word.substring(1) else word
            out.add(EnglishRow(key, index + 1, surface))
        }
        report.append("\n== English ==\n")
        report.append("EnglishWords.txt: ${wordsInOrder.size} words, kept ${out.size}, skipped $skippedShape (not letters) and $skippedClash (same letters as another word)\n")
        report.append("with a surface form: ${out.count { it.surface != it.key }}\n")
        return out
    }

    // ---- file handling ----

    private const val ENGLISH_URL = "repo:app/src/main/assets/EnglishWords.txt"

    fun run(cacheDir: File, dataDir: File, englishWords: File, reportFile: File, updateLock: Boolean, log: (String) -> Unit) {
        val lockFile = File(dataDir, SourcesLock.FILE_NAME)
        var lock = SourcesLock.read(lockFile)
        val fetch = SourceFetcher(lock, cacheDir, mapOf(ENGLISH_URL to englishWords), updateLock, log)

        val unihan = UnihanData()
        ZipInputStream(ByteArrayInputStream(fetch.bytes("unihan", "Unihan.zip"))).use { zip ->
            val wanted = setOf("Unihan_DictionaryLikeData.txt", "Unihan_OtherMappings.txt", "Unihan_Variants.txt")
            val found = HashSet<String>()
            while (true) {
                val entry = zip.nextEntry ?: break
                if (entry.name in wanted) {
                    found.add(entry.name)
                    unihan.addLines(String(zip.readBytes(), Charsets.UTF_8).lineSequence())
                }
            }
            check(found == wanted) { "Unihan.zip: missing ${wanted - found}" }
        }
        fun lines(id: String, file: String) = fetch.text(id, file).lineSequence()

        // Licence statements carried by the files themselves; stop if one no longer says what NOTICE.md records.
        fun requireLicence(what: String, ok: Boolean) =
            check(ok) { "$what: the licence statement in the file is not the one recorded in NOTICE.md. Stop and review before using it." }
        for (file in listOf("cangjie3.txt", "cangjie5.txt")) {
            val licence = IbusTableParser.licenceLine(lines("ibus-table-chinese", file))
            requireLicence("ibus-table-chinese/$file", licence?.contains("Freely redistributable without restriction", ignoreCase = true) == true)
        }
        requireLicence("cin-tables/cangjie.cin",
            lines("cin-tables", "cangjie.cin").takeWhile { !it.startsWith("%chardef") }.any { it.contains("Open Government Data License") })
        for (file in listOf("HKVariants.txt", "HKVariantsPhrases.txt")) {
            requireLicence("opencc/$file", lines("opencc", file).takeWhile { it.startsWith("#") }.any { it.contains("License: Apache-2.0") })
        }

        val overridesText = File(dataDir, Intermediates.CJ3_OVERRIDES).readText(Charsets.UTF_8)
        val inputs = StageAInputs(
            unihan = unihan,
            hkscs = HkscsJson.parse(fetch.text("hkscs2016", "HKSCS2016.json")),
            cnsCangjie = CinParser.parse(lines("cin-tables", "cangjie.cin")),
            ibusCangjie3 = IbusTableParser.parse(lines("ibus-table-chinese", "cangjie3.txt")),
            ibusCangjie5 = IbusTableParser.parse(lines("ibus-table-chinese", "cangjie5.txt")),
            hkVariants = T2Hk.parseTable(lines("opencc", "HKVariants.txt")),
            hkVariantsPhrases = T2Hk.parseTable(lines("opencc", "HKVariantsPhrases.txt")),
            essayCantonese = CountParsers.essay(lines("rime-cantonese", "essay-cantonese.txt")),
            rimeEssay = CountParsers.essay(lines("rime-essay", "essay.txt")),
            wordsHkCharCount = CountParsers.wordsHk(fetch.text("wordshk", "charcount.csv")),
            wordsHkWordCount = CountParsers.wordsHk(fetch.text("wordshk", "existingwordcount.csv")),
            canclidWords = CountParsers.canclidWords(fetch.text("canclid", "word.csv")),
            overrides = Intermediates.parseOverrides(overridesText),
            englishWords = fetch.text("english-words", "EnglishWords.txt").lines(),
        )

        val result = build(inputs)
        // Steps 8 and 9: the corpora are segmented with the word list just built.
        val bigrams = BigramStage.run(
            fetch, Lexicon(result.chars, result.words),
            T2Hk(inputs.hkVariantsPhrases, usageCheckedVariants(inputs, StageAParams())), log,
        )

        if (fetch.newHashes.isNotEmpty()) {
            lock = lock.withHashes(fetch.newHashes)
            lockFile.writeText(lock.text(), Charsets.UTF_8)
            log("sources.lock updated: ${fetch.newHashes.size} hash(es)")
        }
        val provenance = "Generated by ./gradlew :dictgen:prepareQuickData from the files pinned in sources.lock. Do not edit by hand."
        File(dataDir, Intermediates.QUICK_TABLE).writeText(Intermediates.renderQuickTable(Headers.quickTable(provenance), result.chars), Charsets.UTF_8)
        File(dataDir, Intermediates.ZH_WORDS).writeText(Intermediates.renderWords(Headers.zhWords(provenance), result.words), Charsets.UTF_8)
        File(dataDir, Intermediates.EN_WORDS).writeText(Intermediates.renderEnglish(Headers.enWords(provenance), result.english), Charsets.UTF_8)
        File(dataDir, BigramFile.NAME).writeBytes(BigramFile.render(Headers.zhBigrams(provenance), bigrams.table))
        File(File(dataDir, HeldOutFile.DIR), HeldOutFile.NAME).writeText(HeldOutFile.render(Headers.heldOut(provenance), bigrams.heldOut), Charsets.UTF_8)

        val sources = StringBuilder("== Sources (sources.lock sha256 ${sha256Hex(lock.text().toByteArray(Charsets.UTF_8))}) ==\n")
        lock.entries.forEach { sources.append("${it.id}/${it.file}\t${it.pin}\t${it.sha256}\n") }
        reportFile.parentFile.mkdirs()
        reportFile.writeText(sources.toString() + "\n" + result.report + bigrams.report, Charsets.UTF_8)
        log("wrote ${result.chars.size} characters, ${result.words.size} words, ${result.english.size} English words, " +
            "${bigrams.table.pairs.size} bigram pairs and ${bigrams.heldOut.size} held-out cases to $dataDir")
        log("report: $reportFile")
    }
}

/** Licence headers of the generated intermediates. The full notices are in `data/quick/NOTICE.md`. */
object Headers {
    fun quickTable(provenance: String) = listOf(
        "Quick (速成) code table for the Hong Kong character set: Big5 + HKSCS-2016.",
        provenance,
        "Licence: this file combines data under the following terms; see NOTICE.md in this directory.",
        "  Codes (Cangjie 3): Unicode Han Database kCangjie, Unicode License v3 (c) Unicode, Inc.;",
        "    cross-checked against HKSCS-2016 (HKSAR Government, DATA.GOV.HK terms), cin-tables cangjie.cin",
        "    (CC0 / Open Government Data License, Taiwan) and ibus-table-chinese cangjie3.txt",
        "    (\"Freely redistributable without restriction\").",
        "  Codes (Cangjie 5): ibus-table-chinese cangjie5.txt (\"Freely redistributable without restriction\").",
        "  Character set and flags: Unihan kBigFive, kHKGlyph (Unicode License v3); HKSCS-2016.",
        "  Frequencies: words.hk analysis data (public domain, credit to words.hk); rime-cantonese",
        "    essay-cantonese.txt (CC BY 4.0, derived from LGPL-3.0 rime-essay); rime-essay (LGPL-3.0);",
        "    normalised with OpenCC tables (Apache-2.0).",
        "freq is parts per 1e9 of the mixed frequency, on the same scale as zh-words.tsv; 0 = no evidence.",
        "flags: h = Unihan kHKGlyph, v = Cangjie 3 code corrected by majority vote, o = from cj3-overrides.tsv,",
        "  u = no Unihan kCangjie, f = not in the Cangjie 5 table (Cangjie 3 code used), - = none.",
        "Codes: the first is the primary code; codes after a comma are alternates (character lookup only).",
    )

    fun zhWords(provenance: String) = listOf(
        "Chinese word list with mixed frequencies, normalised to Hong Kong character forms.",
        provenance,
        "Licence: the word weights derive from rime-essay (LGPL-3.0) and rime-cantonese essay-cantonese.txt",
        "  (CC BY 4.0, itself derived from rime-essay), the word list also from CanCLID rime-cantonese-upstream",
        "  word.csv (CC BY 4.0) and the words.hk analysis data (public domain, credit to words.hk).",
        "  This file is therefore offered under LGPL-3.0 and CC BY 4.0 as applicable to its parts; see NOTICE.md.",
        "count is parts per 1e9 of the mixed frequency; 1 marks lexicon-only entries without a frequency.",
    )

    fun enWords(provenance: String) = listOf(
        "English words from app/src/main/assets/EnglishWords.txt, most frequent first.",
        provenance,
        "Licence: a modified subset of the SymSpell v6.7.3 English frequency dictionary (MIT, (c) 2018 Wolf Garbe),",
        "  which derives from Google Books Ngram data (CC BY 3.0) and SCOWL. The full notices are in",
        "  app/src/main/assets/EnglishWords-NOTICE.txt and apply to this file.",
        "Changes: apostrophes removed from the key (kept in the surface form), entries whose letters equal",
        "  another word dropped, \"i\" forms capitalised in the surface form.",
    )

    fun zhBigrams(provenance: String, params: BigramParams = BigramParams()) = listOf(
        "Word bigram counts for the Hong Kong 速成 decoder: pairs of adjacent words of zh-words.tsv / quick-table.tsv.",
        provenance,
        "Licence: CC BY-SA 4.0 (https://creativecommons.org/licenses/by-sa/4.0/). The counts are derived from",
        "  Cantonese Wikipedia (zh-yue.wikipedia.org, CC BY-SA 4.0, (c) its contributors), which makes this file an",
        "  adaptation under the same licence; from the Hong Kong Cantonese Corpus (HKCanCor, K. K. Luke and",
        "  M. L. Y. Wong, CC BY 4.0); and from Common Voice zh-HK / yue sentences and the zoengjyutgaai",
        "  transcripts (CanCLID), both CC0-1.0. The word list used for the segmentation is zh-words.tsv",
        "  (LGPL-3.0 and CC BY 4.0 parts). See NOTICE.md in this directory.",
        "Changes: text normalised to Hong Kong character forms, segmented by unigram Viterbi, adjacent pairs counted",
        "  with a weight per source and pruned. 1 line in ${params.heldOutModulus} of Common Voice and HKCanCor was held out first",
        "  (bench/heldout.tsv) and is not counted.",
        "count is in units: one occurrence is ${params.weightWikipedia} units in Wikipedia, ${params.weightHkcancor} in HKCanCor, " +
            "${params.weightCommonVoice} in Common Voice, ${params.weightZoengjyutgaai} in zoengjyutgaai.",
        "<en> stands for any English word before a Chinese word. A row with w2 = * gives the total count of w1",
        "  as the left word of a pair, over all pairs including the ones pruned from this file.",
    )

    fun heldOut(provenance: String) = listOf(
        "Held-out sentence set of the 速成 decoder benchmark: stretches of lines that were reserved before the",
        "bigram counts were made, so the model has not seen them. Reported by :quickcore:quickBench; does not gate the build.",
        provenance,
        "Licence: rows tagged common-voice are from the Common Voice zh-HK and yue sentence files (Mozilla Common",
        "  Voice contributors), CC0-1.0. Rows tagged hkcancor are from the Hong Kong Cantonese Corpus (HKCanCor),",
        "  K. K. Luke and May L. Y. Wong (2015), The Hong Kong Cantonese Corpus: Design and Uses, Journal of Chinese",
        "  Linguistics Monograph Series 25, https://github.com/fcbond/hkcancor, licensed under CC BY 4.0",
        "  (https://creativecommons.org/licenses/by/4.0/). Changes: one stretch without punctuation was cut from",
        "  each line, its words joined and its characters normalised to Hong Kong forms.",
        "Same format as core.tsv.",
    )
}

/** `data/quick/bench/heldout.tsv`. */
object HeldOutFile {
    const val DIR = "bench"
    const val NAME = "heldout.tsv"

    fun render(header: List<String>, cases: List<HeldOutCase>): String {
        val sb = StringBuilder()
        header.forEach { sb.append("# ").append(it).append('\n') }
        sb.append("# columns (tab-separated): keys-template\texpected text\ttags\toptional left context\n")
        for (c in cases) sb.append(c.template).append('\t').append(c.expected).append('\t').append(c.tags).append('\n')
        return sb.toString()
    }
}
