package com.passport.dictgen

/**
 * Parsers of the text corpora behind the bigram counts (plan section 3.2 step 8). Each returns plain
 * lines; nothing here knows about words.
 */
object CorpusParsers {
    /**
     * One line of a CirrusSearch dump (Elasticsearch bulk format: an `{"index":...}` line, then the
     * document). Returns the plain text of an article, or null for index lines, other namespaces,
     * pages that are not wikitext, and empty pages.
     */
    fun cirrusArticleText(line: String): String? {
        if (line.isBlank() || line.startsWith("{\"index\"")) return null
        val doc = MiniJson.parse(line) as? Map<*, *> ?: return null
        if (doc.containsKey("index") && !doc.containsKey("text")) return null
        if ((doc["namespace"] as? Number)?.toInt() != 0) return null
        val model = doc["content_model"]
        if (model != null && model != "wikitext") return null
        return (doc["text"] as? String)?.takeIf { it.isNotBlank() }
    }

    /**
     * One HKCanCor transcript: the words of every utterance, in order. A word is the text before the
     * first `/` of a `word/tag/jyutping/` line inside `<sent_tag>`; punctuation marks are words too.
     */
    fun hkcancor(text: String): List<List<String>> {
        val out = ArrayList<List<String>>()
        var current: ArrayList<String>? = null
        for (raw in text.lineSequence()) {
            val line = raw.trim()
            when {
                line == "<sent_tag>" -> current = ArrayList()
                line == "</sent_tag>" -> {
                    if (!current.isNullOrEmpty()) out.add(current)
                    current = null
                }
                current != null && line.isNotEmpty() -> {
                    val slash = line.indexOf('/')
                    val word = if (slash < 0) line else line.substring(0, slash)
                    if (word.isNotEmpty()) current.add(word)
                }
            }
        }
        return out
    }

    /** Common Voice sentence file: one sentence per line. */
    fun commonVoice(text: String): List<String> =
        text.removePrefix("﻿").lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()

    /** zoengjyutgaai `metadata.csv`: header with a `transcription` column, one clip per row. */
    fun zoengjyutgaai(text: String): List<String> {
        val rows = Csv.parse(text)
        require(rows.isNotEmpty()) { "zoengjyutgaai metadata.csv: empty file" }
        val column = rows[0].indexOf("transcription")
        require(column >= 0) { "zoengjyutgaai metadata.csv: no 'transcription' column in ${rows[0]}" }
        return rows.drop(1).mapNotNull { it.getOrNull(column)?.trim()?.takeIf { t -> t.isNotEmpty() } }
    }
}

/** A growable list of ints. */
class IntList(capacity: Int = 16) {
    var items = IntArray(capacity)
        private set
    var size = 0
        private set

    fun add(v: Int) {
        if (size == items.size) items = items.copyOf(size * 2)
        items[size++] = v
    }

    operator fun get(i: Int): Int = items[i]
    fun clear() { size = 0 }
    fun toList(): List<Int> = items.take(size)
}

/**
 * Unigram Viterbi segmentation over the [Lexicon]: the split of a run of table characters into
 * vocabulary entries with the lowest total unigram cost. Every character of the table is an entry,
 * so every run has a split.
 */
class Segmenter(private val lexicon: Lexicon) {
    private val maxUnits: Int = lexicon.texts.maxOfOrNull { it.length } ?: 1
    /** Every entry and every prefix of an entry, so that the search stops early. */
    private val prefixes = HashSet<String>(lexicon.size * 2)
    private var best = DoubleArray(64)
    private var from = IntArray(64)
    private var word = IntArray(64)

    init {
        for (text in lexicon.texts) {
            var i = 0
            while (i < text.length) {
                i += Character.charCount(text.codePointAt(i))
                prefixes.add(text.substring(0, i))
            }
        }
    }

    /** Appends the entry ids of the best split of `text[start, end)` to [out]. The span must hold table characters only. */
    fun segment(text: String, start: Int, end: Int, out: IntList) {
        val n = end - start
        if (n <= 0) return
        if (best.size < n + 1) {
            best = DoubleArray(n + 1); from = IntArray(n + 1); word = IntArray(n + 1)
        }
        java.util.Arrays.fill(best, 0, n + 1, Double.POSITIVE_INFINITY)
        best[0] = 0.0
        var i = 0
        while (i < n) {
            if (best[i].isInfinite()) { i++; continue } // inside a surrogate pair
            var j = i
            while (j < n && j - i < maxUnits) {
                j += Character.charCount(text.codePointAt(start + j))
                val piece = text.substring(start + i, start + j)
                if (piece !in prefixes) break
                val id = lexicon.id(piece)
                if (id < 0) continue
                val c = best[i] + lexicon.nats(id)
                if (c < best[j]) { best[j] = c; from[j] = i; word[j] = id }
            }
            i++
        }
        check(!best[n].isInfinite()) { "no segmentation for '${text.substring(start, end)}'" }
        val first = out.size
        var at = n
        while (at > 0) { out.add(word[at]); at = from[at] }
        // The ids were appended last word first.
        var a = first
        var b = out.size - 1
        val items = out.items
        while (a < b) { val t = items[a]; items[a] = items[b]; items[b] = t; a++; b-- }
    }
}

/**
 * Turns a line of normalised text into chains of tokens. A token is a vocabulary id or [enToken],
 * the `<en>` class: a run of ASCII letters and digits with at least one letter. A chain continues
 * across one ASCII space and across [WORD_BREAK] (a word boundary given by the corpus); anything
 * else (punctuation, digits alone, a character outside the table, a line break) ends it.
 * Adjacent tokens of a chain are what the bigram counts count.
 */
class CorpusTokenizer(private val lexicon: Lexicon) {
    private val segmenter = Segmenter(lexicon)
    val enToken: Int = lexicon.size
    private val tableChars = HashSet<Int>(lexicon.chars.size * 2).apply { lexicon.chars.forEach { add(it.char.codePointAt(0)) } }
    private val chain = IntList(64)

    fun isTableChar(codePoint: Int): Boolean = codePoint in tableChars

    /** Calls [sink] with the tokens of every chain of [text] that has at least one token. The list is reused. */
    fun chains(text: String, sink: (IntList) -> Unit) {
        chain.clear()
        var spaces = 0
        var i = 0
        val n = text.length
        fun flush() {
            if (chain.size > 0) sink(chain)
            chain.clear()
            spaces = 0
        }
        while (i < n) {
            val cp = text.codePointAt(i)
            when {
                cp in tableChars -> {
                    var j = i
                    while (j < n) {
                        val c = text.codePointAt(j)
                        if (c !in tableChars) break
                        j += Character.charCount(c)
                    }
                    if (spaces > 1) flush()
                    spaces = 0
                    segmenter.segment(text, i, j, chain)
                    i = j
                }
                isAsciiAlnum(cp) -> {
                    var j = i
                    var letters = false
                    while (j < n && isAsciiAlnum(text[j].code)) {
                        if (isAsciiLetter(text[j].code)) letters = true
                        j++
                    }
                    if (!letters) {
                        flush()
                    } else {
                        if (spaces > 1) flush()
                        spaces = 0
                        chain.add(enToken)
                    }
                    i = j
                }
                cp == ' '.code -> { spaces++; i++ }
                cp == WORD_BREAK.code -> i++
                else -> { flush(); i += Character.charCount(cp) }
            }
        }
        flush()
    }

    /** The tokens of [text] as strings, chains separated by `|`; for tests and reports. */
    fun describe(text: String): String {
        val out = ArrayList<String>()
        chains(text) { c -> out.add((0 until c.size).joinToString(" ") { if (c[it] == enToken) EN_CLASS else lexicon.texts[c[it]] }) }
        return out.joinToString(" | ")
    }

    companion object {
        /** Separates two words that the corpus gives as separate words; never part of real text. */
        const val WORD_BREAK = '\u0001'
        /** Class token for an English word inside Chinese text. */
        const val EN_CLASS = com.passport.quickcore.QuickDecoder.EN_CLASS

        fun isAsciiLetter(c: Int) = c in 'a'.code..'z'.code || c in 'A'.code..'Z'.code
        fun isAsciiAlnum(c: Int) = isAsciiLetter(c) || c in '0'.code..'9'.code
    }
}

/** One benchmark case taken from a reserved line. */
data class HeldOutCase(val template: String, val expected: String, val tags: String)

/**
 * The held-out split (plan section 3.2 step 9). A line of Common Voice or an utterance of HKCanCor is
 * reserved when a hash of its normalised text falls into one residue class, so the decision depends
 * on the text alone: the same sentence is reserved wherever it occurs, and a run with the same
 * sources reserves the same lines. Reserved lines are never counted.
 */
class HeldOut(
    private val tokenizer: CorpusTokenizer,
    private val codeLetters: (String) -> Int,
    private val modulus: Int = 50,
) {
    fun isReserved(normalisedLine: String): Boolean = java.lang.Long.remainderUnsigned(hash(normalisedLine), modulus.toLong()) == 0L

    /**
     * The benchmark case of a reserved line: its longest stretch of table characters and ASCII letters
     * (one run of keys, as the case format wants) with [MIN_CHARS] to [MAX_CHARS] characters, at most
     * [MAX_KEYS] keys and at least two Chinese characters. Null if the line has no such stretch.
     */
    fun caseOf(normalisedLine: String, tags: String): HeldOutCase? {
        var best: String? = null
        var bestChars = 0
        var i = 0
        val n = normalisedLine.length
        while (i < n) {
            var j = i
            var chars = 0
            var han = 0
            var keys = 0
            var english = false
            while (j < n) {
                val cp = normalisedLine.codePointAt(j)
                if (tokenizer.isTableChar(cp)) {
                    han++
                    chars++
                    keys += codeLetters(String(Character.toChars(cp)))
                } else if (CorpusTokenizer.isAsciiLetter(cp)) {
                    english = true
                    keys++
                    // A run of letters counts as one character of the stretch.
                    if (j == i || !CorpusTokenizer.isAsciiLetter(normalisedLine[j - 1].code)) chars++
                } else {
                    break
                }
                j += Character.charCount(cp)
            }
            if (j > i) {
                if (chars in MIN_CHARS..MAX_CHARS && keys <= MAX_KEYS && han >= 2 && chars > bestChars) {
                    best = normalisedLine.substring(i, j)
                    bestChars = chars
                }
                i = j
            } else {
                i += Character.charCount(normalisedLine.codePointAt(i))
            }
        }
        val text = best ?: return null
        // Chinese in braces, letters as written.
        val template = StringBuilder()
        var open = false
        var mixed = false
        var k = 0
        while (k < text.length) {
            val cp = text.codePointAt(k)
            val han = tokenizer.isTableChar(cp)
            if (han && !open) { template.append('{'); open = true }
            if (!han && open) { template.append('}'); open = false }
            if (!han) mixed = true
            template.appendCodePoint(cp)
            k += Character.charCount(cp)
        }
        if (open) template.append('}')
        return HeldOutCase(template.toString(), text, if (mixed) "$tags,mixed" else tags)
    }

    companion object {
        const val MIN_CHARS = 4
        const val MAX_CHARS = 16
        const val MAX_KEYS = 40

        /** FNV-1a over the UTF-16 units, then a 64-bit finaliser; fixed, so the split is reproducible. */
        fun hash(text: String): Long {
            var h = -0x340d631b7bdddcdbL // FNV offset basis 0xcbf29ce484222325
            for (ch in text) {
                h = h xor (ch.code and 0xFF).toLong()
                h *= 0x100000001b3L
                h = h xor (ch.code ushr 8).toLong()
                h *= 0x100000001b3L
            }
            h = h xor (h ushr 33)
            h *= -0xae502812aa7333L // 0xff51afd7ed558ccd
            h = h xor (h ushr 33)
            h *= -0x3b314601e57a13adL // 0xc4ceb9fe1a85ec53
            h = h xor (h ushr 33)
            return h
        }
    }
}
