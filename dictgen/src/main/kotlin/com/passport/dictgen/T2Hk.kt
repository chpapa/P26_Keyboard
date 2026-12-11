package com.passport.dictgen

import java.text.Normalizer

/**
 * OpenCC `t2hk` (OpenCC-standard Traditional to Hong Kong variants), implemented from the OpenCC table
 * files so that no OpenCC binary is needed.
 *
 * `t2hk.json` defines one conversion step over the group [HKVariantsPhrases, HKVariants]: at each
 * position the longest matching key wins and is replaced by its first value; a character without a
 * match is copied. A phrase entry that maps to itself therefore protects its characters.
 * Text is NFC-normalised first, which also folds CJK compatibility ideographs as OpenCC does.
 */
class T2Hk(phrases: Map<String, String>, variants: Map<String, String>) {
    private val table: Map<String, String> = HashMap(variants).apply { putAll(phrases) }
    private val maxKeyUnits: Int = table.keys.maxOfOrNull { it.length } ?: 1
    // Only start a lookup at characters that begin some key.
    private val firstUnits: Set<Char> = table.keys.mapTo(HashSet()) { it[0] }

    fun convert(input: String): String {
        val s = if (Normalizer.isNormalized(input, Normalizer.Form.NFC)) input
        else Normalizer.normalize(input, Normalizer.Form.NFC)
        var out: StringBuilder? = null
        var i = 0
        while (i < s.length) {
            var matched = 0
            if (s[i] in firstUnits) {
                var n = minOf(maxKeyUnits, s.length - i)
                while (n >= 1) {
                    val replacement = table[s.substring(i, i + n)]
                    if (replacement != null) {
                        if (out == null) out = StringBuilder(s.length).append(s, 0, i)
                        out.append(replacement)
                        matched = n
                        break
                    }
                    n--
                }
            }
            if (matched == 0) {
                out?.append(s[i])
                i++
            } else {
                i += matched
            }
        }
        return out?.toString() ?: s
    }

    companion object {
        /** Parses an OpenCC text dictionary: `key<TAB>value1 value2 ...`; the first value is used. */
        fun parseTable(lines: Sequence<String>): Map<String, String> {
            val out = LinkedHashMap<String, String>()
            for (raw in lines) {
                val line = raw.trimEnd('\r', '\n')
                if (line.isBlank() || line.startsWith("#")) continue
                val tab = line.indexOf('\t')
                require(tab > 0) { "OpenCC table: no tab in '$line'" }
                val first = line.substring(tab + 1).trim().split(' ').first()
                require(first.isNotEmpty()) { "OpenCC table: empty value in '$line'" }
                out[line.substring(0, tab)] = first
            }
            return out
        }
    }
}
