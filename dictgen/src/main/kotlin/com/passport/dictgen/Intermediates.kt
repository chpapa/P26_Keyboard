package com.passport.dictgen

/**
 * The text intermediates under `data/quick/`. All are UTF-8, tab-separated, with `#` comment lines
 * (the licence header) and LF line ends. Stage A writes the first three; the others are hand-written.
 */

/** One row of `quick-table.tsv`. Codes list the primary code first; later codes are alternates. */
data class CharRow(val char: String, val cj3: List<String>, val cj5: List<String>, val freq: Long, val flags: String) {
    val hkCommon: Boolean get() = FLAG_HK_GLYPH in flags

    companion object {
        /** Listed in Unihan kHKGlyph. */
        const val FLAG_HK_GLYPH = 'h'
        /** Cangjie 3 code corrected by the majority vote (differs from Unihan). */
        const val FLAG_VOTED = 'v'
        /** Cangjie 3 code taken from `cj3-overrides.tsv`. */
        const val FLAG_OVERRIDE = 'o'
        /** No Unihan kCangjie; Cangjie 3 code from the cross-check sources. */
        const val FLAG_NO_UNIHAN = 'u'
        /** Not in the Cangjie 5 table; the Cangjie 3 code is used for both variants. */
        const val FLAG_CJ5_FALLBACK = 'f'
        const val NO_FLAGS = "-"
    }
}

data class WordRow(val word: String, val count: Long)

/** One row of `en-words.tsv`: lower-case letters-only key, rank in the source list, written form. */
data class EnglishRow(val key: String, val rank: Int, val surface: String)

/** One row of `en-hk.tsv`: key, written form, tier 1 (very common) to 3. */
data class EnHkRow(val key: String, val surface: String, val tier: Int)

/** One row of `cj3-overrides.tsv`. */
data class OverrideRow(val char: String, val codes: List<String>, val reason: String)

object Intermediates {
    const val QUICK_TABLE = "quick-table.tsv"
    const val ZH_WORDS = "zh-words.tsv"
    const val EN_WORDS = "en-words.tsv"
    const val EN_HK = "en-hk.tsv"
    const val PARTICLES = "particles.txt"
    const val CJ3_OVERRIDES = "cj3-overrides.tsv"

    private fun dataLines(text: String): List<String> =
        text.removePrefix("﻿").split('\n').map { it.trimEnd('\r') }.filter { it.isNotBlank() && !it.startsWith("#") }

    private fun rows(text: String, name: String, columns: Int): List<List<String>> = dataLines(text).map { line ->
        line.split('\t').also { require(it.size == columns) { "$name: expected $columns columns: $line" } }
    }

    private fun isCode(s: String, max: Int) = s.isNotEmpty() && s.length <= max && s.all { it in 'a'..'z' }

    private fun codes(field: String, name: String): List<String> = field.split(',').also { list ->
        require(list.isNotEmpty() && list.all { isCode(it, 2) } && list.size == list.toSet().size) { "$name: bad code list '$field'" }
    }

    private fun render(header: List<String>, columns: String, lines: Sequence<String>): String {
        val sb = StringBuilder()
        header.forEach { sb.append("# ").append(it).append('\n') }
        sb.append("# columns: ").append(columns).append('\n')
        lines.forEach { sb.append(it).append('\n') }
        return sb.toString()
    }

    fun parseQuickTable(text: String): List<CharRow> {
        val out = rows(text, QUICK_TABLE, 5).map { f ->
            require(isSingleCodePoint(f[0])) { "$QUICK_TABLE: not a single character: ${f[0]}" }
            CharRow(f[0], codes(f[1], QUICK_TABLE), codes(f[2], QUICK_TABLE),
                f[3].toLongOrNull()?.takeIf { it >= 0 } ?: throw IllegalArgumentException("$QUICK_TABLE: bad frequency ${f[3]}"),
                f[4])
        }
        require(out.size == out.mapTo(HashSet()) { it.char }.size) { "$QUICK_TABLE: duplicate characters" }
        return out
    }

    fun renderQuickTable(header: List<String>, rows: List<CharRow>): String =
        render(header, "char\tcj3Quick\tcj5Quick\tfreq\tflags", rows.asSequence().map {
            "${it.char}\t${it.cj3.joinToString(",")}\t${it.cj5.joinToString(",")}\t${it.freq}\t${it.flags}"
        })

    fun parseWords(text: String): List<WordRow> {
        val out = rows(text, ZH_WORDS, 2).map { f ->
            WordRow(f[0], f[1].toLongOrNull()?.takeIf { it > 0 } ?: throw IllegalArgumentException("$ZH_WORDS: bad count ${f[1]}"))
        }
        require(out.size == out.mapTo(HashSet()) { it.word }.size) { "$ZH_WORDS: duplicate words" }
        return out
    }

    fun renderWords(header: List<String>, rows: List<WordRow>): String =
        render(header, "word\tcount", rows.asSequence().map { "${it.word}\t${it.count}" })

    fun parseEnglish(text: String): List<EnglishRow> = rows(text, EN_WORDS, 3).map { f ->
        require(isCode(f[0], 24)) { "$EN_WORDS: key must be 1-24 letters a-z: ${f[0]}" }
        require(isSurface(f[2])) { "$EN_WORDS: bad surface form: ${f[2]}" }
        EnglishRow(f[0], f[1].toIntOrNull()?.takeIf { it > 0 } ?: throw IllegalArgumentException("$EN_WORDS: bad rank ${f[1]}"), f[2])
    }

    fun renderEnglish(header: List<String>, rows: List<EnglishRow>): String =
        render(header, "word\trank\tsurface", rows.asSequence().map { "${it.key}\t${it.rank}\t${it.surface}" })

    fun parseEnHk(text: String): List<EnHkRow> {
        val out = rows(text, EN_HK, 3).map { f ->
            require(isCode(f[0], 24)) { "$EN_HK: key must be 1-24 letters a-z: ${f[0]}" }
            require(isSurface(f[1])) { "$EN_HK: bad surface form: ${f[1]}" }
            require(f[1].filter { it.isLetter() }.lowercase() == f[0]) { "$EN_HK: the key must be the letters of the surface form: ${f[0]} / ${f[1]}" }
            EnHkRow(f[0], f[1], f[2].toIntOrNull()?.takeIf { it in 1..3 } ?: throw IllegalArgumentException("$EN_HK: tier must be 1-3: ${f[2]}"))
        }
        require(out.size == out.mapTo(HashSet()) { it.key }.size) { "$EN_HK: duplicate keys" }
        return out
    }

    /** Printable ASCII without spaces at the ends, at most 255 characters. */
    private fun isSurface(s: String) = s.isNotEmpty() && s.length <= 255 && s.all { it in ' '..'~' } && s.trim() == s

    fun parseParticles(text: String): List<String> = dataLines(text).map { it.trim() }.also {
        require(it.size == it.toSet().size) { "$PARTICLES: duplicate entries" }
    }

    fun parseOverrides(text: String): List<OverrideRow> {
        val out = rows(text, CJ3_OVERRIDES, 3).map { f ->
            require(isSingleCodePoint(f[0])) { "$CJ3_OVERRIDES: not a single character: ${f[0]}" }
            require(f[2].isNotBlank()) { "$CJ3_OVERRIDES: a reason is required for ${f[0]}" }
            OverrideRow(f[0], codes(f[1], CJ3_OVERRIDES), f[2])
        }
        require(out.size == out.mapTo(HashSet()) { it.char }.size) { "$CJ3_OVERRIDES: duplicate characters" }
        return out
    }
}
