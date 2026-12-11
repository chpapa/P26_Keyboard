package com.passport.dictgen

/** True if [s] is exactly one Unicode code point. */
fun isSingleCodePoint(s: String): Boolean = s.isNotEmpty() && s.codePointCount(0, s.length) == 1

fun codePointString(cp: Int): String = String(Character.toChars(cp))

/** The Unihan fields Stage A uses, keyed by character. */
class UnihanData {
    /** kCangjie, lower case. */
    val cangjie = HashMap<String, String>()
    val hkGlyph = HashSet<String>()
    val bigFive = HashSet<String>()
    /** kTraditionalVariant targets: a character with an entry that does not contain itself is a simplified form. */
    val traditionalVariants = HashMap<String, Set<String>>()

    /** Reads lines of any Unihan_*.txt file: `U+XXXX<TAB>field<TAB>value`. */
    fun addLines(lines: Sequence<String>) {
        for (line in lines) {
            if (line.isEmpty() || line[0] != 'U') continue
            val t1 = line.indexOf('\t')
            val t2 = if (t1 < 0) -1 else line.indexOf('\t', t1 + 1)
            if (t2 < 0) continue
            val field = line.substring(t1 + 1, t2)
            if (field != "kCangjie" && field != "kHKGlyph" && field != "kBigFive" && field != "kTraditionalVariant") continue
            val ch = codePointString(line.substring(2, t1).toInt(16))
            val value = line.substring(t2 + 1).trim()
            when (field) {
                // One code per character today; take the first if a later version lists several.
                "kCangjie" -> {
                    val code = value.split(' ').first().lowercase()
                    if (code.isNotEmpty() && code.all { it in 'a'..'z' }) cangjie[ch] = code
                }
                "kHKGlyph" -> hkGlyph.add(ch)
                "kBigFive" -> bigFive.add(ch)
                "kTraditionalVariant" -> traditionalVariants[ch] = value.split(' ').filter { it.startsWith("U+") }
                    .mapTo(HashSet()) { codePointString(it.substring(2).substringBefore('<').toInt(16)) }
            }
        }
    }
}

class HkscsEntry(val char: String, val version: Int, val cangjie: List<String>)

object HkscsJson {
    private const val RADICALS = "日月金木水火土竹戈十大中一弓人心手口尸廿山女田難卜重"

    /**
     * The Cangjie field is mostly one code (`RAIU`) but also holds alternates (`RHKP, RMKP`) and codes
     * written with the radical names (`口尸卜日`). Returns every well-formed code, lower case.
     */
    fun parseCangjieField(field: String): List<String> {
        val out = ArrayList<String>()
        for (token in field.split(',', '，', '、', '/', ';', ' ', '\t', '　')) {
            if (token.isEmpty()) continue
            val sb = StringBuilder()
            for (c in token) {
                val radical = RADICALS.indexOf(c)
                when {
                    c in 'A'..'Z' -> sb.append(c.lowercaseChar())
                    c in 'a'..'z' -> sb.append(c)
                    radical >= 0 -> sb.append('a' + radical)
                    else -> { sb.setLength(0); break }
                }
            }
            if (sb.isNotEmpty() && sb.length <= 5 && sb.toString() !in out) out.add(sb.toString())
        }
        return out
    }

    /** Parses the official `HKSCS2016.json`: a list of `{codepoint, char, hkscs-ver, cangjie, ...}`. */
    fun parse(text: String): List<HkscsEntry> {
        val root = MiniJson.parse(text) as? List<*> ?: throw IllegalArgumentException("HKSCS JSON: expected a list")
        val out = ArrayList<HkscsEntry>(root.size)
        for (item in root) {
            val o = item as? Map<*, *> ?: throw IllegalArgumentException("HKSCS JSON: expected objects")
            val hex = o["codepoint"] as? String ?: throw IllegalArgumentException("HKSCS JSON: missing codepoint")
            // The code point is authoritative; the "char" member is the same character as text.
            val ch = codePointString(hex.trim().toInt(16))
            val version = (o["hkscs-ver"] as? Number)?.toInt() ?: (o["hkscs-ver"] as? String)?.toIntOrNull() ?: 0
            out.add(HkscsEntry(ch, version, parseCangjieField(o["cangjie"] as? String ?: "")))
        }
        return out
    }
}

/** A code table as `character -> full codes in file order`, lower case, single characters only. */
typealias CodeTable = Map<String, List<String>>

object CinParser {
    /** `.cin`: rows `code<space>character` between `%chardef begin` and `%chardef end`. */
    fun parse(lines: Sequence<String>): CodeTable {
        val out = LinkedHashMap<String, MutableList<String>>()
        var inTable = false
        for (raw in lines) {
            val line = raw.trim()
            if (line.startsWith("%chardef")) { inTable = line.contains("begin"); continue }
            if (!inTable || line.isEmpty() || line.startsWith("#")) continue
            val split = line.indexOfFirst { it == ' ' || it == '\t' }
            if (split <= 0) continue
            addCode(out, line.substring(0, split), line.substring(split + 1).trim())
        }
        return out
    }
}

object IbusTableParser {
    /** ibus-table source: rows `code<TAB>character<TAB>frequency` between `BEGIN_TABLE` and `END_TABLE`. */
    fun parse(lines: Sequence<String>): CodeTable {
        val out = LinkedHashMap<String, MutableList<String>>()
        var inTable = false
        for (raw in lines) {
            val line = raw.trimEnd('\r', '\n')
            if (line == "BEGIN_TABLE") { inTable = true; continue }
            if (line == "END_TABLE") { inTable = false; continue }
            if (!inTable || line.isEmpty() || line.startsWith("###")) continue
            val parts = line.split('\t')
            if (parts.size >= 2) addCode(out, parts[0], parts[1])
        }
        return out
    }

    /** The `LICENSE = ...` line of the table header, for the licence check in Stage A. */
    fun licenceLine(lines: Sequence<String>): String? =
        lines.takeWhile { it.trim() != "BEGIN_TABLE" }.map { it.trim() }
            .firstOrNull { it.startsWith("LICENSE") && it.contains('=') }?.substringAfter('=')?.trim()
}

private fun addCode(out: MutableMap<String, MutableList<String>>, rawCode: String, ch: String) {
    val code = rawCode.lowercase()
    if (code.isEmpty() || !code.all { it in 'a'..'z' } || !isSingleCodePoint(ch)) return
    val list = out.getOrPut(ch) { ArrayList(1) }
    if (code !in list) list.add(code)
}

object CountParsers {
    /** rime essay format: `text<TAB>count`. Other lines are ignored. */
    fun essay(lines: Sequence<String>): List<Pair<String, Long>> {
        val out = ArrayList<Pair<String, Long>>()
        for (raw in lines) {
            val line = raw.trimEnd('\r', '\n')
            val tab = line.indexOf('\t')
            if (tab <= 0 || line.startsWith("#")) continue
            val count = line.substring(tab + 1).trim().toLongOrNull() ?: continue
            if (count > 0) out.add(line.substring(0, tab) to count)
        }
        return out
    }

    /** words.hk analysis CSV: `text,count`, first row `Source,<url>`. */
    fun wordsHk(text: String): List<Pair<String, Long>> {
        val out = ArrayList<Pair<String, Long>>()
        for (row in Csv.parse(text)) {
            if (row.size < 2 || row[0] == "Source") continue
            val count = row[1].trim().toLongOrNull() ?: continue
            if (count > 0 && row[0].isNotEmpty()) out.add(row[0] to count)
        }
        return out
    }

    /** CanCLID `word.csv`: header `char,jyutping`, then one word per row; only the word is used. */
    fun canclidWords(text: String): List<String> {
        val rows = Csv.parse(text)
        require(rows.isNotEmpty() && rows[0].firstOrNull() == "char") { "CanCLID word.csv: unexpected header" }
        return rows.drop(1).mapNotNull { it.firstOrNull()?.trim()?.takeIf { w -> w.isNotEmpty() } }
    }
}
