package com.passport.quickcore

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest

/**
 * Builds a small `quick.bin` in memory for tests, straight from the layout in [QuickFormat].
 * Test-only: the real writer lives in `:dictgen`, which this module must not depend on.
 */
internal class FixtureModel {
    private class Ch(val text: String, val cj3: String, val cj5: String, val cost: Int)
    private class Word(val text: String, val cost: Int)
    private class Eng(val key: String, val surface: String, val cost: Int, val flags: Int)

    private val chars = ArrayList<Ch>()
    private val words = ArrayList<Word>()
    private val english = ArrayList<Eng>()
    private val bigrams = ArrayList<Triple<String, String, Int>>()
    private val particles = ArrayList<String>()

    var zhToEn = 24
    var enToZh = 12
    var backoff = 7
    var unknown = 170

    /** A character under [code] in both variants, or under [cj5] in the Cangjie 5 variant. */
    fun char(text: String, code: String, cost: Int, cj5: String = code) = apply { chars.add(Ch(text, code, cj5, cost)) }

    /** A multi-character word; its key is the codes of its characters. */
    fun word(text: String, cost: Int) = apply { words.add(Word(text, cost)) }

    fun english(key: String, cost: Int, surface: String = key, hk: Boolean = false) =
        apply { english.add(Eng(key, surface, cost, if (hk) QuickFormat.ENGLISH_FLAG_HK else 0)) }

    fun bigram(left: String, right: String, cost: Int) = apply { bigrams.add(Triple(left, right, cost)) }

    fun particle(text: String) = apply { particles.add(text) }

    private fun le(size: Int) = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN)

    private fun u24(out: ByteArrayOutputStream, v: Int) {
        out.write(v and 0xFF); out.write(v ushr 8 and 0xFF); out.write(v ushr 16 and 0xFF)
    }

    fun build(): StaticModel {
        class Entry(val text: String, val cost: Int, val flags: Int)
        val entries = (chars.map { Entry(it.text, it.cost, QuickFormat.WORD_FLAG_CHAR) } + words.map { Entry(it.text, it.cost, 0) })
            .sortedBy { it.text }
        val ids = HashMap<String, Int>()
        entries.forEachIndexed { i, e -> check(ids.put(e.text, i) == null) { "duplicate entry ${e.text}" } }
        fun id(text: String) = ids[text] ?: error("unknown fixture entry $text")

        val sections = LinkedHashMap<Int, ByteArray>()
        val text = StringBuilder()
        val wordRows = ByteArrayOutputStream()
        for (e in entries) {
            u24(wordRows, text.length)
            wordRows.write(e.text.length); wordRows.write(e.cost); wordRows.write(e.flags)
            text.append(e.text)
        }
        sections[QuickFormat.TAG_WORD] = wordRows.toByteArray()
        sections[QuickFormat.TAG_TEXT] = le(text.length * 2).also { b -> text.forEach { b.putChar(it) } }.array()

        val lists = ByteArrayOutputStream()
        fun table(code: (Ch) -> String): ByteArray {
            val t = le(QuickFormat.CODE_SLOTS * 4)
            repeat(QuickFormat.CODE_SLOTS) { t.putInt(QuickFormat.NO_LIST) }
            for ((key, group) in chars.groupBy(code)) {
                val at = lists.size()
                val sorted = group.sortedWith(compareBy({ it.cost }, { it.text }))
                lists.write(sorted.size and 0xFF); lists.write(sorted.size ushr 8)
                sorted.forEach { u24(lists, id(it.text)) }
                t.putInt(QuickFormat.codeSlot(key) * 4, at)
            }
            return t.array()
        }
        sections[QuickFormat.TAG_COD3] = table { it.cj3 }
        sections[QuickFormat.TAG_COD5] = table { it.cj5 }
        sections[QuickFormat.TAG_CHRS] = lists.toByteArray()

        class Row(val key: Long, val value: Int, val cost: Int)
        val byText = chars.associateBy { it.text }
        fun key(word: String, code: (Ch) -> String): String {
            val sb = StringBuilder()
            var i = 0
            while (i < word.length) {
                val n = Character.charCount(word.codePointAt(i))
                sb.append(code(byText[word.substring(i, i + n)] ?: error("no character ${word.substring(i, i + n)}")))
                i += n
            }
            return sb.toString()
        }
        val rows = ArrayList<Row>()
        for (w in words) {
            val k3 = key(w.text) { it.cj3 }
            val k5 = key(w.text) { it.cj5 }
            if (k3 == k5) {
                rows.add(Row(QuickFormat.packKey(k3), id(w.text) or ((QuickFormat.PHRASE_FLAG_CJ3 or QuickFormat.PHRASE_FLAG_CJ5) shl 24), w.cost))
            } else {
                rows.add(Row(QuickFormat.packKey(k3), id(w.text) or (QuickFormat.PHRASE_FLAG_CJ3 shl 24), w.cost))
                rows.add(Row(QuickFormat.packKey(k5), id(w.text) or (QuickFormat.PHRASE_FLAG_CJ5 shl 24), w.cost))
            }
        }
        rows.sortWith { a, b ->
            val c = QuickFormat.compareKeys(a.key, b.key)
            if (c != 0) c else a.cost.compareTo(b.cost)
        }
        sections[QuickFormat.TAG_PHRK] = le(rows.size * 8).also { b -> rows.forEach { b.putLong(it.key) } }.array()
        sections[QuickFormat.TAG_PHRV] = le(rows.size * 4).also { b -> rows.forEach { b.putInt(it.value) } }.array()

        val pairs = bigrams.map { Triple(id(it.first), id(it.second), it.third) }.sortedWith(compareBy({ it.first }, { it.second }))
        val index = ByteArrayOutputStream()
        val data = le(pairs.size * QuickFormat.BIGRAM_ROW_SIZE)
        var last = -1
        pairs.forEachIndexed { i, p ->
            if (p.first != last) { index.write(le(8).putInt(p.first).putInt(i).array()); last = p.first }
            data.putInt(p.second or (p.third shl 24))
        }
        sections[QuickFormat.TAG_BIGO] = index.toByteArray()
        sections[QuickFormat.TAG_BIGR] = data.array()

        val engText = ByteArrayOutputStream()
        val sortedEnglish = english.sortedBy { it.key }
        val engRows = le(sortedEnglish.size * QuickFormat.ENGLISH_ROW_SIZE)
        for (e in sortedEnglish) {
            engRows.putInt(engText.size())
            engRows.put(e.key.length.toByte())
            engRows.put((if (e.surface == e.key) 0 else e.surface.length).toByte())
            engRows.put(e.cost.toByte())
            engRows.put(e.flags.toByte())
            engText.write(e.key.toByteArray(Charsets.US_ASCII))
            if (e.surface != e.key) engText.write(e.surface.toByteArray(Charsets.US_ASCII))
        }
        sections[QuickFormat.TAG_ENGW] = engRows.array()
        sections[QuickFormat.TAG_ENGT] = engText.toByteArray()

        val particleIds = particles.map { id(it) }.sorted()
        sections[QuickFormat.TAG_CLSS] = le(QuickFormat.CLSS_HEADER_SIZE + particleIds.size * 4).also {
            it.put(zhToEn.toByte()); it.put(enToZh.toByte()); it.put(backoff.toByte()); it.put(unknown.toByte())
            it.putInt(particleIds.size)
            particleIds.forEach { p -> it.putInt(p) }
        }.array()

        var flags = QuickFormat.FLAG_CJ3 or QuickFormat.FLAG_CJ5
        if (pairs.isNotEmpty()) flags = flags or QuickFormat.FLAG_BIGRAMS
        val tableEnd = QuickFormat.HEADER_SIZE + sections.size * QuickFormat.SECTION_ENTRY_SIZE
        val file = le(tableEnd + sections.values.sumOf { it.size })
        file.putInt(QuickFormat.MAGIC)
        file.putShort(QuickFormat.FORMAT_VERSION.toShort())
        file.putShort(flags.toShort())
        file.putInt(sections.size)
        file.put(ByteArray(QuickFormat.BUILD_ID_SIZE))
        file.put(ByteArray(QuickFormat.SOURCES_HASH_SIZE))
        var offset = tableEnd
        for ((tag, bytes) in sections) {
            file.putInt(tag); file.putInt(offset); file.putInt(bytes.size)
            offset += bytes.size
        }
        sections.values.forEach { file.put(it) }
        val bytes = file.array()
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        System.arraycopy(digest, 0, bytes, QuickFormat.BUILD_ID_OFFSET, QuickFormat.BUILD_ID_SIZE)
        return StaticModel.open(ByteBuffer.wrap(bytes))
    }
}
