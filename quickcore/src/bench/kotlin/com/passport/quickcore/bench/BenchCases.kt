package com.passport.quickcore.bench

import com.passport.quickcore.QuickVariant

class BenchFormatException(message: String) : IllegalArgumentException(message)

/** Primary 速成 code and frequency of every character, read from `quick-table.tsv`. */
class CodeTable(val variant: QuickVariant, val codeOf: Map<String, String>, val freqOf: Map<String, Long>) {
    companion object {
        /** Columns: char, cj3 codes, cj5 codes, frequency, flags; the first code of a list is the primary one. */
        fun parse(tsv: String, variant: QuickVariant): CodeTable {
            val codes = HashMap<String, String>()
            val freq = HashMap<String, Long>()
            for (line in tsv.lineSequence()) {
                if (line.isEmpty() || line.startsWith("#")) continue
                val f = line.split('\t')
                if (f.size < 4) throw BenchFormatException("quick-table.tsv: bad row '$line'")
                val code = f[if (variant == QuickVariant.CJ3) 1 else 2].substringBefore(',')
                codes[f[0]] = code
                freq[f[0]] = f[3].toLong()
            }
            return CodeTable(variant, codes, freq)
        }
    }
}

/**
 * One line of a case file:
 *
 * ```
 * keys-template <TAB> expected text <TAB> tags <TAB> optional left context
 * ```
 *
 * The template is one run of letters. Chinese is written as characters in braces and typed with
 * the codes of the table under test, so a case survives a table or variant change. Letters outside
 * braces are typed as they are, capitals included.
 */
class BenchCase(
    val set: String,
    val line: Int,
    val template: String,
    val expected: String,
    val tags: List<String>,
    val leftContext: String?,
) {
    val id: String get() = if (leftContext == null) template else "$template after $leftContext"
    override fun toString(): String = "$set:$line $template"
}

/** A part of the expected text and the letters that type it. */
class BenchUnit(val start: Int, val end: Int, val text: String, val chinese: Boolean)

class EncodedCase(val case: BenchCase, val raw: String, val units: List<BenchUnit>)

object BenchCases {
    fun parse(set: String, text: String): List<BenchCase> {
        val out = ArrayList<BenchCase>()
        text.lineSequence().forEachIndexed { index, line ->
            if (line.isBlank() || line.startsWith("#")) return@forEachIndexed
            val f = line.split('\t')
            if (f.size < 3 || f.size > 4) throw BenchFormatException("$set:${index + 1}: expected 3 or 4 tab-separated fields")
            val tags = f[2].split(',').map { it.trim() }.filter { it.isNotEmpty() }
            out.add(BenchCase(set, index + 1, f[0], f[1], tags, f.getOrNull(3)?.takeIf { it.isNotEmpty() }))
        }
        val seen = HashSet<String>()
        for (c in out) if (!seen.add(c.id)) throw BenchFormatException("$c: duplicate case")
        return out
    }

    /** Types the template with [table] and aligns the expected text with the letters. */
    fun encode(case: BenchCase, table: CodeTable): EncodedCase {
        class Part(val chinese: Boolean, val text: String)
        val parts = ArrayList<Part>()
        val t = case.template
        var i = 0
        val letters = StringBuilder()
        fun flush() { if (letters.isNotEmpty()) { parts.add(Part(false, letters.toString())); letters.setLength(0) } }
        while (i < t.length) {
            val c = t[i]
            if (c == '{') {
                flush()
                val close = t.indexOf('}', i)
                if (close < 0) throw BenchFormatException("$case: unclosed brace")
                var p = i + 1
                while (p < close) {
                    val n = Character.charCount(t.codePointAt(p))
                    parts.add(Part(true, t.substring(p, p + n)))
                    p += n
                }
                i = close + 1
            } else if (c in 'a'..'z' || c in 'A'..'Z') {
                letters.append(c)
                i++
            } else {
                throw BenchFormatException("$case: '$c' is not a letter; a case is one run of letters")
            }
        }
        flush()
        if (parts.isEmpty()) throw BenchFormatException("$case: empty template")

        val raw = StringBuilder()
        val units = ArrayList<BenchUnit>()
        var at = 0 // position in the expected text
        val expected = case.expected
        for ((index, part) in parts.withIndex()) {
            val start = raw.length
            if (part.chinese) {
                val code = table.codeOf[part.text]
                    ?: throw BenchFormatException("$case: ${part.text} is not in the ${table.variant.id} table")
                if (!expected.startsWith(part.text, at)) throw BenchFormatException("$case: expected text does not continue with ${part.text}")
                raw.append(code)
                at += part.text.length
                units.add(BenchUnit(start, raw.length, part.text, true))
            } else {
                // The written form of the English part runs up to the next Chinese character.
                val next = parts.getOrNull(index + 1)
                val end = if (next == null) expected.length else expected.indexOf(next.text, at)
                if (end < at) throw BenchFormatException("$case: cannot align '${part.text}' with the expected text")
                val written = expected.substring(at, end)
                val bare = written.filter { it in 'a'..'z' || it in 'A'..'Z' }
                if (!bare.equals(part.text, ignoreCase = true)) {
                    throw BenchFormatException("$case: '${part.text}' does not spell '$written'")
                }
                raw.append(part.text)
                at = end
                units.add(BenchUnit(start, raw.length, written, false))
            }
        }
        if (at != expected.length) throw BenchFormatException("$case: expected text has more than the template types")
        return EncodedCase(case, raw.toString(), units)
    }
}
