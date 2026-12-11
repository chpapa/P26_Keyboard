package com.passport.dictgen

import com.passport.quickcore.QuickFormat
import com.passport.quickcore.QuickVariant
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest

/** Everything that goes into `quick.bin`. Word ids are indexes into [words]. */
class QuickBinContent(
    /** Sorted by text (UTF-16 code unit order), no duplicates. */
    val words: List<Word>,
    /** Per variant: code (1-2 letters) to word ids, in display order. A missing variant is not written. */
    val codeLists: Map<QuickVariant, Map<String, IntArray>>,
    /** Any order; rows with the same key keep their relative order. */
    val phrases: List<Phrase>,
    val bigrams: List<Bigram>,
    /** Sorted by key, no duplicates. */
    val english: List<English>,
    val zhToEnCost: Int,
    val enToZhCost: Int,
    val backoffCost: Int,
    val unknownCost: Int,
    val particles: IntArray,
    /** SHA-256 of sources.lock. */
    val sourcesLockHash: ByteArray,
) {
    class Word(val text: String, val cost: Int, val flags: Int)
    class Phrase(val code: String, val wordId: Int, val flags: Int)
    class Bigram(val left: Int, val right: Int, val cost: Int)
    class English(val key: String, val surface: String, val cost: Int, val flags: Int)
}

/** Writes the layout documented in [QuickFormat]. The output depends only on the content. */
object QuickBinWriter {
    private fun le(size: Int): ByteBuffer = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN)

    private fun ByteArrayOutputStream.u24(v: Int) {
        write(v and 0xFF); write(v ushr 8 and 0xFF); write(v ushr 16 and 0xFF)
    }

    private fun byte(value: Int, what: String): Int {
        require(value in 0..255) { "$what out of range: $value" }
        return value
    }

    fun write(c: QuickBinContent): ByteArray {
        val wordCount = c.words.size
        require(wordCount <= QuickFormat.MAX_WORD_ID + 1) { "too many words: $wordCount" }
        require(c.sourcesLockHash.size == QuickFormat.SOURCES_HASH_SIZE) { "sources.lock hash must be 32 bytes" }
        fun checkId(id: Int) = require(id in 0 until wordCount) { "word id out of range: $id" }

        val sections = LinkedHashMap<Int, ByteArray>()

        // WORD + TEXT
        val text = StringBuilder()
        val wordRows = ByteArrayOutputStream(wordCount * QuickFormat.WORD_ROW_SIZE)
        var previous: String? = null
        for (w in c.words) {
            require(w.text.isNotEmpty() && w.text.length <= QuickFormat.MAX_WORD_UNITS) { "bad word length: ${w.text}" }
            require(previous == null || previous!! < w.text) { "words must be sorted and unique: $previous, ${w.text}" }
            previous = w.text
            require(text.length <= 0xFFFFFF) { "TEXT section too large" }
            wordRows.u24(text.length)
            wordRows.write(w.text.length)
            wordRows.write(byte(w.cost, "word cost"))
            wordRows.write(byte(w.flags, "word flags"))
            text.append(w.text)
        }
        sections[QuickFormat.TAG_WORD] = wordRows.toByteArray()
        sections[QuickFormat.TAG_TEXT] = le(text.length * 2).also { b -> for (ch in text) b.putChar(ch) }.array()

        // COD3 / COD5 / CHRS, identical lists stored once
        val lists = ByteArrayOutputStream()
        val listOffsets = HashMap<List<Int>, Int>()
        var flags = 0
        for (variant in QuickVariant.values()) {
            val codes = c.codeLists[variant]
            val tag = if (variant == QuickVariant.CJ3) QuickFormat.TAG_COD3 else QuickFormat.TAG_COD5
            if (codes == null) { sections[tag] = ByteArray(0); continue }
            flags = flags or variant.headerFlag
            val table = le(QuickFormat.CODE_SLOTS * 4)
            repeat(QuickFormat.CODE_SLOTS) { table.putInt(QuickFormat.NO_LIST) }
            for (code in codes.keys.sorted()) {
                val ids = codes.getValue(code)
                val slot = QuickFormat.codeSlot(code)
                require(slot >= 0) { "not a Quick code: $code" }
                if (ids.isEmpty()) continue
                require(ids.size <= 0xFFFF) { "too many characters under $code" }
                ids.forEach { checkId(it) }
                val offset = listOffsets.getOrPut(ids.toList()) {
                    val at = lists.size()
                    lists.write(ids.size and 0xFF)
                    lists.write(ids.size ushr 8)
                    ids.forEach { lists.u24(it) }
                    at
                }
                table.putInt(slot * 4, offset)
            }
            sections[tag] = table.array()
        }
        // Keep section order fixed: COD3, COD5, then CHRS.
        val cod3 = sections.remove(QuickFormat.TAG_COD3)!!
        val cod5 = sections.remove(QuickFormat.TAG_COD5)!!
        sections[QuickFormat.TAG_COD3] = cod3
        sections[QuickFormat.TAG_COD5] = cod5
        sections[QuickFormat.TAG_CHRS] = lists.toByteArray()

        // PHRK / PHRV
        class Row(val key: Long, val value: Int)
        val rows = c.phrases.map { p ->
            val key = QuickFormat.packKey(p.code)
            require(key != QuickFormat.NO_KEY) { "not a phrase key: ${p.code}" }
            checkId(p.wordId)
            require(p.flags != 0 && p.flags and (QuickFormat.PHRASE_FLAG_CJ3 or QuickFormat.PHRASE_FLAG_CJ5).inv() == 0) { "bad phrase flags" }
            Row(key, p.wordId or (p.flags shl 24))
        }.sortedWith { a, b -> QuickFormat.compareKeys(a.key, b.key) } // stable
        sections[QuickFormat.TAG_PHRK] = le(rows.size * 8).also { b -> rows.forEach { b.putLong(it.key) } }.array()
        sections[QuickFormat.TAG_PHRV] = le(rows.size * 4).also { b -> rows.forEach { b.putInt(it.value) } }.array()

        // BIGO / BIGR
        val bigrams = c.bigrams.sortedWith(compareBy({ it.left }, { it.right }))
        val index = ByteArrayOutputStream()
        val bigramRows = le(bigrams.size * QuickFormat.BIGRAM_ROW_SIZE)
        var lastLeft = -1
        var lastRight = -1
        bigrams.forEachIndexed { i, b ->
            checkId(b.left); checkId(b.right)
            if (b.left != lastLeft) {
                index.write(le(8).putInt(b.left).putInt(i).array())
                lastLeft = b.left
            } else {
                require(b.right != lastRight) { "duplicate bigram" }
            }
            lastRight = b.right
            bigramRows.putInt(b.right or (byte(b.cost, "bigram cost") shl 24))
        }
        if (bigrams.isNotEmpty()) flags = flags or QuickFormat.FLAG_BIGRAMS
        sections[QuickFormat.TAG_BIGO] = index.toByteArray()
        sections[QuickFormat.TAG_BIGR] = bigramRows.array()

        // ENGW / ENGT
        val englishText = ByteArrayOutputStream()
        val englishRows = le(c.english.size * QuickFormat.ENGLISH_ROW_SIZE)
        var previousKey: String? = null
        for (e in c.english) {
            require(e.key.isNotEmpty() && e.key.length <= QuickFormat.MAX_ENGLISH_LETTERS && e.key.all { it in 'a'..'z' }) { "bad English key: ${e.key}" }
            require(previousKey == null || previousKey!! < e.key) { "English keys must be sorted and unique: ${e.key}" }
            previousKey = e.key
            val surface = if (e.surface == e.key) "" else e.surface
            require(surface.length <= 255 && surface.all { it in ' '..'~' }) { "bad English surface form: ${e.surface}" }
            englishRows.putInt(englishText.size())
            englishRows.put(e.key.length.toByte())
            englishRows.put(surface.length.toByte())
            englishRows.put(byte(e.cost, "English cost").toByte())
            englishRows.put(byte(e.flags, "English flags").toByte())
            englishText.write(e.key.toByteArray(Charsets.US_ASCII))
            englishText.write(surface.toByteArray(Charsets.US_ASCII))
        }
        sections[QuickFormat.TAG_ENGW] = englishRows.array()
        sections[QuickFormat.TAG_ENGT] = englishText.toByteArray()

        // CLSS
        val particles = c.particles.sortedArray()
        particles.forEach { checkId(it) }
        require(particles.toSet().size == particles.size) { "duplicate particles" }
        sections[QuickFormat.TAG_CLSS] = le(QuickFormat.CLSS_HEADER_SIZE + particles.size * 4).also { b ->
            b.put(byte(c.zhToEnCost, "switch cost").toByte())
            b.put(byte(c.enToZhCost, "switch cost").toByte())
            b.put(byte(c.backoffCost, "backoff cost").toByte())
            b.put(byte(c.unknownCost, "unknown cost").toByte())
            b.putInt(particles.size)
            particles.forEach { b.putInt(it) }
        }.array()

        check(sections.keys.toIntArray().contentEquals(QuickFormat.SECTION_TAGS)) { "section order differs from QuickFormat.SECTION_TAGS" }

        val tableEnd = QuickFormat.HEADER_SIZE + sections.size * QuickFormat.SECTION_ENTRY_SIZE
        val total = tableEnd.toLong() + sections.values.sumOf { it.size.toLong() }
        require(total <= Int.MAX_VALUE) { "file too large" }
        val file = le(total.toInt())
        file.putInt(QuickFormat.MAGIC)
        file.putShort(QuickFormat.FORMAT_VERSION.toShort())
        file.putShort(flags.toShort())
        file.putInt(sections.size)
        file.put(ByteArray(QuickFormat.BUILD_ID_SIZE))
        file.put(c.sourcesLockHash)
        var offset = tableEnd
        for ((tag, bytes) in sections) {
            file.putInt(tag); file.putInt(offset); file.putInt(bytes.size)
            offset += bytes.size
        }
        sections.values.forEach { file.put(it) }
        val bytes = file.array()
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        System.arraycopy(digest, 0, bytes, QuickFormat.BUILD_ID_OFFSET, QuickFormat.BUILD_ID_SIZE)
        return bytes
    }
}
