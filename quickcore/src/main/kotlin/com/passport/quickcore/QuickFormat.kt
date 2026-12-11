package com.passport.quickcore

/**
 * Layout constants of `quick.bin`, shared by the reader ([StaticModel]) and the writer in `:dictgen`.
 *
 * All integers are little-endian. "u24" is three bytes, least significant first.
 *
 * ```
 * Header (60 bytes + section table)
 *    0  magic "PQK1"
 *    4  formatVersion u16
 *    6  flags u16                FLAG_CJ3 | FLAG_CJ5 | FLAG_BIGRAMS
 *    8  sectionCount u32
 *   12  buildId, 16 bytes        first 16 bytes of SHA-256 over the file with this field zeroed
 *   28  sourcesLockHash, 32 bytes SHA-256 of data/quick/sources.lock (LF line ends)
 *   60  sectionCount x { tag u32, offset u32, length u32 }
 *
 * WORD  per wordId (ids follow UTF-16 code unit order of the text):
 *         textOffset u24 (UTF-16 units into TEXT), textLength u8 (UTF-16 units), unigramCost u8, flags u8
 * TEXT  UTF-16LE text of all words; characters outside the BMP are surrogate pairs
 * COD3  702 x u32: byte offset into CHRS for each Cangjie 3 Quick code slot, NO_LIST if empty
 * COD5  the same for Cangjie 5 (identical lists are stored once and shared)
 * CHRS  lists: count u16, then count x wordId u24, most frequent first
 * PHRK  phrase keys, sorted unsigned: u64 = letters 5 bits each from bit 63 down, length in bits 0-3
 * PHRV  parallel to PHRK: u32 = wordId | flags << 24 (PHRASE_FLAG_CJ3 | PHRASE_FLAG_CJ5);
 *       rows with the same key are adjacent, most frequent first
 * BIGO  bigram row index, sorted by left word: { leftWordId u32, firstRow u32 }
 * BIGR  bigram rows, sorted by right word inside each left word: u32 = rightWordId | cost << 24
 * ENGW  English words sorted by key: { textOffset u32, keyLength u8, surfaceLength u8, cost u8, flags u8 }
 * ENGT  ASCII: the lower-case key (a-z), followed by the preferred surface form when surfaceLength > 0
 * CLSS  zhToEnCost u8, enToZhCost u8, backoffCost u8, unknownCost u8, particleCount u32,
 *       then particleCount x wordId u32, ascending
 * ```
 *
 * Costs are natural-log costs multiplied by [COST_SCALE] and stored in one byte.
 */
object QuickFormat {
    const val MAGIC: Int = 0x314B5150 // "PQK1" read as a little-endian u32
    const val FORMAT_VERSION: Int = 1

    const val FLAG_CJ3: Int = 0x1
    const val FLAG_CJ5: Int = 0x2
    const val FLAG_BIGRAMS: Int = 0x4

    const val BUILD_ID_OFFSET: Int = 12
    const val BUILD_ID_SIZE: Int = 16
    const val SOURCES_HASH_OFFSET: Int = 28
    const val SOURCES_HASH_SIZE: Int = 32
    const val HEADER_SIZE: Int = 60
    const val SECTION_ENTRY_SIZE: Int = 12

    const val TAG_WORD: Int = 0x44524F57
    const val TAG_TEXT: Int = 0x54584554
    const val TAG_COD3: Int = 0x33444F43
    const val TAG_COD5: Int = 0x35444F43
    const val TAG_CHRS: Int = 0x53524843
    const val TAG_PHRK: Int = 0x4B524850
    const val TAG_PHRV: Int = 0x56524850
    const val TAG_BIGO: Int = 0x4F474942
    const val TAG_BIGR: Int = 0x52474942
    const val TAG_ENGW: Int = 0x57474E45
    const val TAG_ENGT: Int = 0x54474E45
    const val TAG_CLSS: Int = 0x53534C43

    /** Section order in the file. */
    val SECTION_TAGS: IntArray = intArrayOf(
        TAG_WORD, TAG_TEXT, TAG_COD3, TAG_COD5, TAG_CHRS, TAG_PHRK, TAG_PHRV,
        TAG_BIGO, TAG_BIGR, TAG_ENGW, TAG_ENGT, TAG_CLSS,
    )

    const val WORD_ROW_SIZE: Int = 6
    const val MAX_WORD_ID: Int = 0xFFFFFF
    const val MAX_WORD_UNITS: Int = 255
    /** The word is a single character of the Quick table. */
    const val WORD_FLAG_CHAR: Int = 0x1
    /** Single character listed in Unihan kHKGlyph (常用字字形表). */
    const val WORD_FLAG_HK_COMMON: Int = 0x2
    /** No frequency evidence; the cost is the floor. */
    const val WORD_FLAG_NO_COUNT: Int = 0x4

    /** 26 first letters x (no second letter + 26 second letters). */
    const val CODE_SLOTS: Int = 26 * 27
    const val NO_LIST: Int = -1

    const val MAX_KEY_LETTERS: Int = 12
    const val NO_KEY: Long = 0L
    const val PHRASE_FLAG_CJ3: Int = 0x1
    const val PHRASE_FLAG_CJ5: Int = 0x2

    const val BIGRAM_INDEX_ROW_SIZE: Int = 8
    const val BIGRAM_ROW_SIZE: Int = 4

    const val ENGLISH_ROW_SIZE: Int = 8
    const val MAX_ENGLISH_LETTERS: Int = 24
    /** From the hand-written Hong Kong list (`en-hk.tsv`). */
    const val ENGLISH_FLAG_HK: Int = 0x1

    const val CLSS_HEADER_SIZE: Int = 8

    const val COST_SCALE: Int = 8
    const val MAX_COST: Int = 255
    const val NOT_FOUND: Int = -1

    fun tagName(tag: Int): String = String(
        charArrayOf(
            (tag and 0xFF).toChar(), (tag ushr 8 and 0xFF).toChar(),
            (tag ushr 16 and 0xFF).toChar(), (tag ushr 24 and 0xFF).toChar(),
        ),
    )

    fun tagOf(name: String): Int {
        require(name.length == 4) { "section tag must have four characters: $name" }
        return name[0].code or (name[1].code shl 8) or (name[2].code shl 16) or (name[3].code shl 24)
    }

    /** Natural-log cost to the stored byte value. */
    fun quantizeCost(nats: Double): Int {
        val q = Math.round(nats * COST_SCALE).toInt()
        return if (q < 0) 0 else if (q > MAX_COST) MAX_COST else q
    }

    /** Slot of a one- or two-letter lower-case code in `code[start, end)`, or -1 if it is not one. */
    fun codeSlot(code: CharSequence, start: Int = 0, end: Int = code.length): Int {
        val n = end - start
        if (n != 1 && n != 2) return -1
        val a = code[start] - 'a'
        if (a < 0 || a > 25) return -1
        if (n == 1) return a * 27
        val b = code[start + 1] - 'a'
        if (b < 0 || b > 25) return -1
        return a * 27 + b + 1
    }

    fun slotCode(slot: Int): String {
        val a = 'a' + slot / 27
        val b = slot % 27
        return if (b == 0) a.toString() else a.toString() + ('a' + (b - 1))
    }

    /**
     * Packs the lower-case letters `code[start, end)` into a phrase key.
     * Returns [NO_KEY] for an empty span, more than [MAX_KEY_LETTERS] letters, or any character outside a-z.
     */
    fun packKey(code: CharSequence, start: Int = 0, end: Int = code.length): Long {
        val n = end - start
        if (n < 1 || n > MAX_KEY_LETTERS) return NO_KEY
        var key = 0L
        for (i in 0 until n) {
            val v = code[start + i] - 'a'
            if (v < 0 || v > 25) return NO_KEY
            key = key or ((v + 1).toLong() shl (59 - 5 * i))
        }
        return key or n.toLong()
    }

    fun keyLength(key: Long): Int = (key and 0xF).toInt()

    fun unpackKey(key: Long): String {
        val n = keyLength(key)
        val sb = StringBuilder(n)
        for (i in 0 until n) sb.append('a' + ((key ushr (59 - 5 * i)) and 0x1F).toInt() - 1)
        return sb.toString()
    }

    /** Smallest key (unsigned) that starts with the letters of [prefixKey]. */
    fun prefixLowerBound(prefixKey: Long): Long = prefixKey and 0xFL.inv()

    /** Largest key (unsigned) that starts with the letters of [prefixKey]. */
    fun prefixUpperBound(prefixKey: Long): Long {
        val n = keyLength(prefixKey)
        val freeBits = 64 - 5 * n
        val mask = if (freeBits >= 64) -1L else (1L shl freeBits) - 1
        return prefixKey or mask
    }

    /** Unsigned 64-bit comparison (no java.lang.Long.compareUnsigned: the app's minSdk is 23). */
    fun compareKeys(a: Long, b: Long): Int {
        val x = a xor Long.MIN_VALUE
        val y = b xor Long.MIN_VALUE
        return if (x < y) -1 else if (x == y) 0 else 1
    }
}
