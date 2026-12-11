package com.passport.quickcore

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest

/**
 * Read-only view of `quick.bin` (layout in [QuickFormat]).
 *
 * Works over any [ByteBuffer], including a memory-mapped one, and only uses absolute reads on a private
 * duplicate, so one instance can be shared between threads. Nothing is copied to the heap at open time.
 *
 * Word ids index the WORD section. Single characters of the Quick table and multi-character words share
 * the id space. Costs are returned as stored: natural-log cost multiplied by [QuickFormat.COST_SCALE].
 */
class StaticModel private constructor(source: ByteBuffer) {
    private val buf: ByteBuffer = source.duplicate().order(ByteOrder.LITTLE_ENDIAN)

    /** Size of the model in bytes. */
    val sizeBytes: Int = buf.limit()

    val formatVersion: Int
    /** Header flags: [QuickFormat.FLAG_CJ3], [QuickFormat.FLAG_CJ5], [QuickFormat.FLAG_BIGRAMS]. */
    val flags: Int

    private val sectionTags: IntArray
    private val sectionOffsets: IntArray
    private val sectionLengths: IntArray

    private val wordOff: Int
    private val textOff: Int
    private val textUnits: Int
    private val cod3Off: Int
    private val cod5Off: Int
    private val chrsOff: Int
    private val chrsLen: Int
    private val phrkOff: Int
    private val phrvOff: Int
    private val bigoOff: Int
    private val bigoRows: Int
    private val bigrOff: Int
    private val bigrRows: Int
    private val engwOff: Int
    private val engtOff: Int
    private val engtLen: Int
    private val clssOff: Int

    /** Number of entries in the word table (characters and words). */
    val wordCount: Int
    /** Number of rows in the phrase table (all variants). */
    val phraseRowCount: Int
    val englishCount: Int
    val particleCount: Int

    /** Cost of switching from Chinese to English inside a run. */
    val zhToEnCost: Int
    /** Cost of switching from English back to Chinese inside a run. */
    val enToZhCost: Int
    /** Added to the unigram cost when a bigram is not stored. */
    val backoffCost: Int
    /** Unigram cost of an entry without frequency evidence. */
    val unknownCost: Int

    init {
        require(sizeBytes >= QuickFormat.HEADER_SIZE) { "quick.bin: file too short" }
        require(buf.getInt(0) == QuickFormat.MAGIC) { "quick.bin: bad magic" }
        formatVersion = buf.getShort(4).toInt() and 0xFFFF
        require(formatVersion == QuickFormat.FORMAT_VERSION) { "quick.bin: unsupported format version $formatVersion" }
        flags = buf.getShort(6).toInt() and 0xFFFF
        val count = buf.getInt(8)
        require(count in 0..64) { "quick.bin: bad section count" }
        val tableEnd = QuickFormat.HEADER_SIZE + count * QuickFormat.SECTION_ENTRY_SIZE
        require(tableEnd <= sizeBytes) { "quick.bin: truncated section table" }
        sectionTags = IntArray(count)
        sectionOffsets = IntArray(count)
        sectionLengths = IntArray(count)
        for (i in 0 until count) {
            val p = QuickFormat.HEADER_SIZE + i * QuickFormat.SECTION_ENTRY_SIZE
            sectionTags[i] = buf.getInt(p)
            sectionOffsets[i] = buf.getInt(p + 4)
            sectionLengths[i] = buf.getInt(p + 8)
            require(sectionOffsets[i] >= tableEnd && sectionLengths[i] >= 0 &&
                sectionOffsets[i].toLong() + sectionLengths[i] <= sizeBytes) {
                "quick.bin: section ${QuickFormat.tagName(sectionTags[i])} is out of bounds"
            }
        }

        wordOff = offsetOf(QuickFormat.TAG_WORD)
        wordCount = rows(QuickFormat.TAG_WORD, QuickFormat.WORD_ROW_SIZE)
        textOff = offsetOf(QuickFormat.TAG_TEXT)
        textUnits = rows(QuickFormat.TAG_TEXT, 2)
        cod3Off = codeTable(QuickFormat.TAG_COD3, QuickFormat.FLAG_CJ3)
        cod5Off = codeTable(QuickFormat.TAG_COD5, QuickFormat.FLAG_CJ5)
        chrsOff = offsetOf(QuickFormat.TAG_CHRS)
        chrsLen = lengthOf(QuickFormat.TAG_CHRS)
        phrkOff = offsetOf(QuickFormat.TAG_PHRK)
        phraseRowCount = rows(QuickFormat.TAG_PHRK, 8)
        phrvOff = offsetOf(QuickFormat.TAG_PHRV)
        require(rows(QuickFormat.TAG_PHRV, 4) == phraseRowCount) { "quick.bin: PHRK and PHRV differ in length" }
        bigoOff = offsetOf(QuickFormat.TAG_BIGO)
        bigoRows = rows(QuickFormat.TAG_BIGO, QuickFormat.BIGRAM_INDEX_ROW_SIZE)
        bigrOff = offsetOf(QuickFormat.TAG_BIGR)
        bigrRows = rows(QuickFormat.TAG_BIGR, QuickFormat.BIGRAM_ROW_SIZE)
        engwOff = offsetOf(QuickFormat.TAG_ENGW)
        englishCount = rows(QuickFormat.TAG_ENGW, QuickFormat.ENGLISH_ROW_SIZE)
        engtOff = offsetOf(QuickFormat.TAG_ENGT)
        engtLen = lengthOf(QuickFormat.TAG_ENGT)
        clssOff = offsetOf(QuickFormat.TAG_CLSS)
        val clssLen = lengthOf(QuickFormat.TAG_CLSS)
        require(clssLen >= QuickFormat.CLSS_HEADER_SIZE) { "quick.bin: CLSS section missing" }
        zhToEnCost = u8(clssOff)
        enToZhCost = u8(clssOff + 1)
        backoffCost = u8(clssOff + 2)
        unknownCost = u8(clssOff + 3)
        particleCount = buf.getInt(clssOff + 4)
        require(particleCount >= 0 && QuickFormat.CLSS_HEADER_SIZE + particleCount.toLong() * 4 <= clssLen) {
            "quick.bin: CLSS particle list is out of bounds"
        }
    }

    // ---- header ----

    fun hasVariant(variant: QuickVariant): Boolean = flags and variant.headerFlag != 0

    val hasBigrams: Boolean get() = flags and QuickFormat.FLAG_BIGRAMS != 0

    /** Content hash of the file as 32 hex digits; changes whenever any byte of the data changes. */
    val buildId: String get() = hex(QuickFormat.BUILD_ID_OFFSET, QuickFormat.BUILD_ID_SIZE)

    /** SHA-256 of the `sources.lock` the data was prepared from, as 64 hex digits. */
    val sourcesLockHash: String get() = hex(QuickFormat.SOURCES_HASH_OFFSET, QuickFormat.SOURCES_HASH_SIZE)

    /** Recomputes the content hash and compares it with [buildId]. Reads the whole file. */
    fun verifyBuildId(): Boolean {
        val md = MessageDigest.getInstance("SHA-256")
        val chunk = ByteArray(8192)
        var p = 0
        while (p < sizeBytes) {
            val n = minOf(chunk.size, sizeBytes - p)
            for (i in 0 until n) {
                val at = p + i
                chunk[i] = if (at >= QuickFormat.BUILD_ID_OFFSET &&
                    at < QuickFormat.BUILD_ID_OFFSET + QuickFormat.BUILD_ID_SIZE) 0 else buf.get(at)
            }
            md.update(chunk, 0, n)
            p += n
        }
        val digest = md.digest()
        for (i in 0 until QuickFormat.BUILD_ID_SIZE) {
            if (digest[i] != buf.get(QuickFormat.BUILD_ID_OFFSET + i)) return false
        }
        return true
    }

    /** Names of the sections present, in file order. */
    fun sectionNames(): List<String> = sectionTags.map { QuickFormat.tagName(it) }

    /** Length in bytes of the section with this four-character name, or 0 if absent. */
    fun sectionLength(name: String): Int = lengthOf(QuickFormat.tagOf(name))

    // ---- words ----

    /** Text of a word; characters outside the BMP are surrogate pairs. */
    fun wordText(wordId: Int): String {
        val row = wordRow(wordId)
        val start = u24(row)
        val n = u8(row + 3)
        val chars = CharArray(n)
        for (i in 0 until n) chars[i] = buf.getChar(textOff + (start + i) * 2)
        return String(chars)
    }

    /** Length of the word in UTF-16 code units. */
    fun wordLength(wordId: Int): Int = u8(wordRow(wordId) + 3)

    /** Unigram cost of the word, scaled by [QuickFormat.COST_SCALE]. */
    fun unigramCost(wordId: Int): Int = u8(wordRow(wordId) + 4)

    /** [QuickFormat.WORD_FLAG_CHAR], [QuickFormat.WORD_FLAG_HK_COMMON], [QuickFormat.WORD_FLAG_NO_COUNT]. */
    fun wordFlags(wordId: Int): Int = u8(wordRow(wordId) + 5)

    /** Id of the word whose text is exactly `text[start, end)`, or [QuickFormat.NOT_FOUND]. */
    fun wordId(text: CharSequence, start: Int = 0, end: Int = text.length): Int {
        var lo = 0
        var hi = wordCount - 1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val c = compareWord(mid, text, start, end)
            if (c < 0) lo = mid + 1 else if (c > 0) hi = mid - 1 else return mid
        }
        return QuickFormat.NOT_FOUND
    }

    // ---- characters by Quick code ----

    /**
     * Handle of the character list for the one- or two-letter code `code[start, end)` in this variant,
     * or [QuickFormat.NO_LIST]. Use with [charListSize] and [charListWord]; no allocation.
     */
    fun charList(variant: QuickVariant, code: CharSequence, start: Int = 0, end: Int = code.length): Int {
        val table = if (variant == QuickVariant.CJ3) cod3Off else cod5Off
        if (table < 0) return QuickFormat.NO_LIST
        val slot = QuickFormat.codeSlot(code, start, end)
        if (slot < 0) return QuickFormat.NO_LIST
        val off = buf.getInt(table + slot * 4)
        if (off == QuickFormat.NO_LIST) return QuickFormat.NO_LIST
        check(off >= 0 && off + 2 <= chrsLen) { "quick.bin: character list offset out of bounds" }
        return off
    }

    fun charListSize(list: Int): Int =
        if (list == QuickFormat.NO_LIST) 0 else buf.getShort(chrsOff + list).toInt() and 0xFFFF

    /** Word id of the [index]-th character of the list, most frequent first. */
    fun charListWord(list: Int, index: Int): Int {
        if (index < 0 || index >= charListSize(list)) throw IndexOutOfBoundsException("index $index")
        return u24(chrsOff + list + 2 + index * 3)
    }

    /** Word ids of all characters under a one- or two-letter code, most frequent first. */
    fun chars(variant: QuickVariant, code: CharSequence, start: Int = 0, end: Int = code.length): IntArray {
        val list = charList(variant, code, start, end)
        return IntArray(charListSize(list)) { u24(chrsOff + list + 2 + it * 3) }
    }

    // ---- phrases by exact key ----

    /**
     * Word ids of the multi-character words whose code string is exactly `code[start, end)` in this
     * variant, most frequent first. Empty for spans that are not 1..12 lower-case letters.
     */
    fun phrases(variant: QuickVariant, code: CharSequence, start: Int = 0, end: Int = code.length): IntArray {
        val key = QuickFormat.packKey(code, start, end)
        if (key == QuickFormat.NO_KEY) return EMPTY
        val first = phraseLowerBound(key)
        var n = 0
        var row = first
        while (row < phraseRowCount && phraseKeyAt(row) == key) {
            if (phraseFlagsAt(row) and variant.phraseFlag != 0) n++
            row++
        }
        if (n == 0) return EMPTY
        val out = IntArray(n)
        var k = 0
        for (r in first until row) {
            if (phraseFlagsAt(r) and variant.phraseFlag != 0) out[k++] = phraseWordAt(r)
        }
        return out
    }

    /** First row whose key is not below [key] (unsigned order); [phraseRowCount] if there is none. */
    fun phraseLowerBound(key: Long): Int {
        var lo = 0
        var hi = phraseRowCount
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (QuickFormat.compareKeys(phraseKeyAt(mid), key) < 0) lo = mid + 1 else hi = mid
        }
        return lo
    }

    /**
     * Rows whose key starts with the letters `prefix[start, end)`, as a half-open row range packed into a
     * Long: first row in the high 32 bits, end row in the low 32 bits. Rows of both variants are included;
     * filter with [phraseFlagsAt].
     */
    fun phrasePrefixRows(prefix: CharSequence, start: Int = 0, end: Int = prefix.length): Long {
        val key = QuickFormat.packKey(prefix, start, end)
        if (key == QuickFormat.NO_KEY) return 0L
        val first = phraseLowerBound(QuickFormat.prefixLowerBound(key))
        val upper = QuickFormat.prefixUpperBound(key)
        var lo = first
        var hi = phraseRowCount
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (QuickFormat.compareKeys(phraseKeyAt(mid), upper) <= 0) lo = mid + 1 else hi = mid
        }
        return (first.toLong() shl 32) or lo.toLong()
    }

    fun phraseKeyAt(row: Int): Long {
        checkRow(row, phraseRowCount)
        return buf.getLong(phrkOff + row * 8)
    }

    fun phraseWordAt(row: Int): Int {
        checkRow(row, phraseRowCount)
        return buf.getInt(phrvOff + row * 4) and 0xFFFFFF
    }

    /** [QuickFormat.PHRASE_FLAG_CJ3] and/or [QuickFormat.PHRASE_FLAG_CJ5]. */
    fun phraseFlagsAt(row: Int): Int {
        checkRow(row, phraseRowCount)
        return buf.getInt(phrvOff + row * 4) ushr 24
    }

    // ---- bigrams (empty until M4) ----

    /** Number of stored bigram pairs. */
    val bigramCount: Int get() = bigrRows

    /** Cost of [rightWordId] after [leftWordId], or [QuickFormat.NOT_FOUND] if the pair is not stored. */
    fun bigramCost(leftWordId: Int, rightWordId: Int): Int {
        var lo = 0
        var hi = bigoRows - 1
        var index = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val left = buf.getInt(bigoOff + mid * QuickFormat.BIGRAM_INDEX_ROW_SIZE)
            if (left < leftWordId) lo = mid + 1 else if (left > leftWordId) hi = mid - 1 else { index = mid; break }
        }
        if (index < 0) return QuickFormat.NOT_FOUND
        val p = bigoOff + index * QuickFormat.BIGRAM_INDEX_ROW_SIZE
        lo = buf.getInt(p + 4)
        hi = (if (index + 1 < bigoRows) buf.getInt(p + QuickFormat.BIGRAM_INDEX_ROW_SIZE + 4) else bigrRows) - 1
        if (lo < 0 || hi >= bigrRows) throw IllegalStateException("quick.bin: bigram row out of bounds")
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val v = buf.getInt(bigrOff + mid * QuickFormat.BIGRAM_ROW_SIZE)
            val right = v and 0xFFFFFF
            if (right < rightWordId) lo = mid + 1 else if (right > rightWordId) hi = mid - 1 else return v ushr 24
        }
        return QuickFormat.NOT_FOUND
    }

    // ---- English ----

    /**
     * Index of the English word spelled by the letters `word[start, end)`, ignoring ASCII case,
     * or [QuickFormat.NOT_FOUND]. Indexes follow the alphabetical order of the lower-case keys.
     */
    fun englishIndex(word: CharSequence, start: Int = 0, end: Int = word.length): Int {
        var lo = 0
        var hi = englishCount - 1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val c = compareEnglish(mid, word, start, end, false)
            if (c < 0) lo = mid + 1 else if (c > 0) hi = mid - 1 else return mid
        }
        return QuickFormat.NOT_FOUND
    }

    /**
     * English words that start with the letters `prefix[start, end)` (ASCII case ignored), as a half-open
     * index range packed into a Long: first index in the high 32 bits, end index in the low 32 bits.
     */
    fun englishPrefixRange(prefix: CharSequence, start: Int = 0, end: Int = prefix.length): Long {
        var lo = 0
        var hi = englishCount
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (compareEnglish(mid, prefix, start, end, true) < 0) lo = mid + 1 else hi = mid
        }
        val first = lo
        hi = englishCount
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (compareEnglish(mid, prefix, start, end, true) <= 0) lo = mid + 1 else hi = mid
        }
        return (first.toLong() shl 32) or lo.toLong()
    }

    /** Lower-case key (letters a-z only). */
    fun englishKey(index: Int): String {
        val row = englishRow(index)
        return ascii(engtOff + buf.getInt(row), u8(row + 4))
    }

    /** Preferred written form, e.g. `WhatsApp` for `whatsapp`, `don't` for `dont`; the key if none is stored. */
    fun englishSurface(index: Int): String {
        val row = englishRow(index)
        val keyLen = u8(row + 4)
        val surfaceLen = u8(row + 5)
        val off = engtOff + buf.getInt(row)
        return if (surfaceLen == 0) ascii(off, keyLen) else ascii(off + keyLen, surfaceLen)
    }

    /** True if a surface form different from the key is stored. */
    fun englishHasSurface(index: Int): Boolean = u8(englishRow(index) + 5) != 0

    fun englishCost(index: Int): Int = u8(englishRow(index) + 6)

    /** [QuickFormat.ENGLISH_FLAG_HK]. */
    fun englishFlags(index: Int): Int = u8(englishRow(index) + 7)

    // ---- class data ----

    /** Word id of the [index]-th aspect marker or sentence particle, ascending. */
    fun particleAt(index: Int): Int {
        checkRow(index, particleCount)
        return buf.getInt(clssOff + QuickFormat.CLSS_HEADER_SIZE + index * 4)
    }

    fun isParticle(wordId: Int): Boolean {
        var lo = 0
        var hi = particleCount - 1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val v = buf.getInt(clssOff + QuickFormat.CLSS_HEADER_SIZE + mid * 4)
            if (v < wordId) lo = mid + 1 else if (v > wordId) hi = mid - 1 else return true
        }
        return false
    }

    // ---- internals ----

    private fun sectionIndex(tag: Int): Int {
        for (i in sectionTags.indices) if (sectionTags[i] == tag) return i
        return -1
    }

    private fun offsetOf(tag: Int): Int = sectionIndex(tag).let { if (it < 0) 0 else sectionOffsets[it] }

    private fun lengthOf(tag: Int): Int = sectionIndex(tag).let { if (it < 0) 0 else sectionLengths[it] }

    private fun rows(tag: Int, rowSize: Int): Int {
        val length = lengthOf(tag)
        require(length % rowSize == 0) { "quick.bin: section ${QuickFormat.tagName(tag)} has a partial row" }
        return length / rowSize
    }

    private fun codeTable(tag: Int, flag: Int): Int {
        val length = lengthOf(tag)
        if (flags and flag == 0) return -1
        require(length == QuickFormat.CODE_SLOTS * 4) { "quick.bin: section ${QuickFormat.tagName(tag)} has the wrong size" }
        return offsetOf(tag)
    }

    private fun wordRow(wordId: Int): Int {
        checkRow(wordId, wordCount)
        return wordOff + wordId * QuickFormat.WORD_ROW_SIZE
    }

    private fun englishRow(index: Int): Int {
        checkRow(index, englishCount)
        return engwOff + index * QuickFormat.ENGLISH_ROW_SIZE
    }

    private fun checkRow(index: Int, count: Int) {
        if (index < 0 || index >= count) throw IndexOutOfBoundsException("index $index, size $count")
    }

    private fun u8(at: Int): Int = buf.get(at).toInt() and 0xFF

    private fun u24(at: Int): Int =
        u8(at) or (u8(at + 1) shl 8) or (u8(at + 2) shl 16)

    private fun ascii(at: Int, length: Int): String {
        val chars = CharArray(length)
        for (i in 0 until length) chars[i] = (buf.get(at + i).toInt() and 0xFF).toChar()
        return String(chars)
    }

    private fun hex(at: Int, length: Int): String {
        val sb = StringBuilder(length * 2)
        for (i in 0 until length) {
            val v = u8(at + i)
            sb.append(HEX[v ushr 4]).append(HEX[v and 0xF])
        }
        return sb.toString()
    }

    private fun compareWord(wordId: Int, text: CharSequence, start: Int, end: Int): Int {
        val row = wordOff + wordId * QuickFormat.WORD_ROW_SIZE
        val off = textOff + u24(row) * 2
        val n = u8(row + 3)
        val m = end - start
        val common = if (n < m) n else m
        for (i in 0 until common) {
            val d = buf.getChar(off + i * 2) - text[start + i]
            if (d != 0) return d
        }
        return n - m
    }

    /** Compares the stored key with the query; with [prefixOnly], a key that starts with the query is equal. */
    private fun compareEnglish(index: Int, word: CharSequence, start: Int, end: Int, prefixOnly: Boolean): Int {
        val row = engwOff + index * QuickFormat.ENGLISH_ROW_SIZE
        val off = engtOff + buf.getInt(row)
        val n = u8(row + 4)
        val m = end - start
        val common = if (n < m) n else m
        for (i in 0 until common) {
            var c = word[start + i]
            if (c in 'A'..'Z') c += 32
            val d = (buf.get(off + i).toInt() and 0xFF) - c.code
            if (d != 0) return d
        }
        return if (prefixOnly && n >= m) 0 else n - m
    }

    companion object {
        private val EMPTY = IntArray(0)
        private const val HEX = "0123456789abcdef"

        /**
         * Opens a model. The buffer's content from position 0 to its limit must be the whole file; the
         * buffer's own position, limit and byte order are not changed.
         * @throws IllegalArgumentException if the header or the section table is not valid.
         */
        @JvmStatic
        fun open(buffer: ByteBuffer): StaticModel {
            val view = buffer.duplicate()
            view.position(0)
            return StaticModel(view.slice())
        }

        /** First row of a range returned by [phrasePrefixRows] or [englishPrefixRange]. */
        @JvmStatic
        fun rangeStart(range: Long): Int = (range ushr 32).toInt()

        /** End (exclusive) of a range returned by [phrasePrefixRows] or [englishPrefixRange]. */
        @JvmStatic
        fun rangeEnd(range: Long): Int = range.toInt()
    }
}
