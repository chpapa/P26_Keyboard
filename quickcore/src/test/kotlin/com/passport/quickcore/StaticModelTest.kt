package com.passport.quickcore

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * Reads a tiny file built here, byte by byte, from the layout documented in [QuickFormat].
 * The builder is deliberately independent of the writer in `:dictgen`, so the two check each other.
 */
class StaticModelTest {
    private val lift = "𨋢" // 𨋢 U+282E2, an HKSCS character outside the BMP

    private class W(val text: String, val cost: Int, val flags: Int)

    // Sorted by UTF-16 code units, as the format requires; the index is the word id.
    private val words: List<W> = listOf(
        W("你", 30, QuickFormat.WORD_FLAG_CHAR or QuickFormat.WORD_FLAG_HK_COMMON),
        W("你好", 60, 0),
        W("你好嗎", 90, 0),
        W("喺", 41, QuickFormat.WORD_FLAG_CHAR),
        W("嗎", 40, QuickFormat.WORD_FLAG_CHAR),
        W("好", 31, QuickFormat.WORD_FLAG_CHAR),
        W("怎", 50, QuickFormat.WORD_FLAG_CHAR),
        W("怎樣", 70, 0),
        W("搭", 80, QuickFormat.WORD_FLAG_CHAR),
        W("搭$lift", 120, 0),
        W("日", 45, QuickFormat.WORD_FLAG_CHAR),
        W("樣", 55, QuickFormat.WORD_FLAG_CHAR),
        W(lift, 160, QuickFormat.WORD_FLAG_CHAR or QuickFormat.WORD_FLAG_NO_COUNT),
    ).sortedBy { it.text }

    private fun id(text: String): Int = words.indexOfFirst { it.text == text }.also { check(it >= 0) }

    private val shared = mapOf(
        "of" to listOf("你"), "vd" to listOf("好"), "rf" to listOf("嗎", "喺"),
        "do" to listOf("樣"), "qr" to listOf("搭"), "jj" to listOf(lift), "a" to listOf("日"),
    )
    private val cj3 = shared + mapOf("hp" to listOf("怎"))
    private val cj5 = shared + mapOf("op" to listOf("怎"))

    private class P(val code: String, val word: String, val flags: Int)

    private val both = QuickFormat.PHRASE_FLAG_CJ3 or QuickFormat.PHRASE_FLAG_CJ5
    private val phrases = listOf(
        P("ofvd", "你好", both),
        P("ofvdrf", "你好嗎", both),
        P("hpdo", "怎樣", QuickFormat.PHRASE_FLAG_CJ3),
        P("opdo", "怎樣", QuickFormat.PHRASE_FLAG_CJ5),
        P("qrjj", "搭$lift", both),
    )

    private class E(val key: String, val surface: String, val cost: Int, val flags: Int)

    private val english = listOf(
        E("dont", "don't", 50, 0),
        E("hello", "hello", 60, 0),
        E("help", "help", 44, 0),
        E("ok", "OK", 30, QuickFormat.ENGLISH_FLAG_HK),
        E("whatsapp", "WhatsApp", 70, QuickFormat.ENGLISH_FLAG_HK),
    )

    private val sourcesHash = ByteArray(32) { (it + 1).toByte() }

    private fun le(size: Int) = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN)

    private fun u24(out: ByteArrayOutputStream, v: Int) {
        out.write(v and 0xFF); out.write(v ushr 8 and 0xFF); out.write(v ushr 16 and 0xFF)
    }

    private fun buildFixture(
        flags: Int = QuickFormat.FLAG_CJ3 or QuickFormat.FLAG_CJ5 or QuickFormat.FLAG_BIGRAMS,
        withBigrams: Boolean = true,
    ): ByteArray {
        val sections = LinkedHashMap<Int, ByteArray>()

        val text = StringBuilder()
        val wordRows = ByteArrayOutputStream()
        for (w in words) {
            u24(wordRows, text.length)
            wordRows.write(w.text.length); wordRows.write(w.cost); wordRows.write(w.flags)
            text.append(w.text)
        }
        sections[QuickFormat.TAG_WORD] = wordRows.toByteArray()
        sections[QuickFormat.TAG_TEXT] = le(text.length * 2).also { b -> text.forEach { b.putChar(it) } }.array()

        val lists = ByteArrayOutputStream()
        val listOffsets = HashMap<List<String>, Int>()
        fun table(codes: Map<String, List<String>>): ByteArray {
            val t = le(QuickFormat.CODE_SLOTS * 4)
            repeat(QuickFormat.CODE_SLOTS) { t.putInt(QuickFormat.NO_LIST) }
            for ((code, chars) in codes) {
                val off = listOffsets.getOrPut(chars) {
                    val at = lists.size()
                    lists.write(chars.size and 0xFF); lists.write(chars.size ushr 8)
                    chars.forEach { u24(lists, id(it)) }
                    at
                }
                t.putInt(QuickFormat.codeSlot(code) * 4, off)
            }
            return t.array()
        }
        sections[QuickFormat.TAG_COD3] = if (flags and QuickFormat.FLAG_CJ3 != 0) table(cj3) else ByteArray(0)
        sections[QuickFormat.TAG_COD5] = if (flags and QuickFormat.FLAG_CJ5 != 0) table(cj5) else ByteArray(0)
        sections[QuickFormat.TAG_CHRS] = lists.toByteArray()

        val sorted = phrases.sortedWith { a, b ->
            QuickFormat.compareKeys(QuickFormat.packKey(a.code), QuickFormat.packKey(b.code))
        }
        sections[QuickFormat.TAG_PHRK] =
            le(sorted.size * 8).also { b -> sorted.forEach { b.putLong(QuickFormat.packKey(it.code)) } }.array()
        sections[QuickFormat.TAG_PHRV] =
            le(sorted.size * 4).also { b -> sorted.forEach { b.putInt(id(it.word) or (it.flags shl 24)) } }.array()

        if (withBigrams) {
            // left 你 -> (好, 5); left 你好 -> (嗎, 9), (喺, 20). Rows sorted by left id, then right id.
            val rows = listOf(
                Triple(id("你"), id("好"), 5),
                Triple(id("你好"), id("嗎"), 9),
                Triple(id("你好"), id("喺"), 20),
            ).sortedWith(compareBy({ it.first }, { it.second }))
            val index = le(2 * 8)
            val data = le(rows.size * 4)
            var last = -1
            rows.forEachIndexed { i, r ->
                if (r.first != last) { index.putInt(r.first); index.putInt(i); last = r.first }
                data.putInt(r.second or (r.third shl 24))
            }
            sections[QuickFormat.TAG_BIGO] = index.array()
            sections[QuickFormat.TAG_BIGR] = data.array()
        } else {
            sections[QuickFormat.TAG_BIGO] = ByteArray(0)
            sections[QuickFormat.TAG_BIGR] = ByteArray(0)
        }

        val engText = ByteArrayOutputStream()
        val engRows = le(english.size * QuickFormat.ENGLISH_ROW_SIZE)
        for (e in english) {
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

        sections[QuickFormat.TAG_CLSS] = le(8 + 4).also {
            it.put(24); it.put(12); it.put(7); it.put(160.toByte())
            it.putInt(1); it.putInt(id("嗎"))
        }.array()

        val tableEnd = QuickFormat.HEADER_SIZE + sections.size * QuickFormat.SECTION_ENTRY_SIZE
        val file = le(tableEnd + sections.values.sumOf { it.size })
        file.putInt(QuickFormat.MAGIC)
        file.putShort(QuickFormat.FORMAT_VERSION.toShort())
        file.putShort(flags.toShort())
        file.putInt(sections.size)
        file.put(ByteArray(QuickFormat.BUILD_ID_SIZE))
        file.put(sourcesHash)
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

    private fun open(bytes: ByteArray = buildFixture()): StaticModel = StaticModel.open(ByteBuffer.wrap(bytes))

    private fun StaticModel.texts(ids: IntArray): List<String> = ids.map { wordText(it) }

    @Test
    fun tagConstantsSpellTheirNames() {
        val names = listOf("WORD", "TEXT", "COD3", "COD5", "CHRS", "PHRK", "PHRV", "BIGO", "BIGR", "ENGW", "ENGT", "CLSS")
        assertEquals(names, QuickFormat.SECTION_TAGS.map { QuickFormat.tagName(it) })
        names.forEachIndexed { i, n -> assertEquals(QuickFormat.SECTION_TAGS[i], QuickFormat.tagOf(n)) }
        assertEquals(QuickFormat.MAGIC, QuickFormat.tagOf("PQK1"))
    }

    @Test
    fun headerReportsVariantsHashesAndSections() {
        val m = open()
        assertEquals(1, m.formatVersion)
        assertTrue(m.hasVariant(QuickVariant.CJ3))
        assertTrue(m.hasVariant(QuickVariant.CJ5))
        assertTrue(m.hasBigrams)
        assertEquals("0102030405060708090a0b0c0d0e0f101112131415161718191a1b1c1d1e1f20", m.sourcesLockHash)
        assertEquals(32, m.buildId.length)
        assertNotEquals("0".repeat(32), m.buildId)
        assertTrue(m.verifyBuildId())
        assertEquals(12, m.sectionNames().size)
        assertEquals(words.size * 6, m.sectionLength("WORD"))
        assertEquals(0, m.sectionLength("NONE"))
    }

    @Test
    fun aChangedByteFailsTheBuildIdCheck() {
        val bytes = buildFixture()
        bytes[bytes.size - 1] = (bytes[bytes.size - 1] + 1).toByte()
        assertFalse(open(bytes).verifyBuildId())
    }

    @Test
    fun wordsRoundTripIncludingNonBmp() {
        val m = open()
        assertEquals(words.size, m.wordCount)
        words.forEachIndexed { i, w ->
            assertEquals(w.text, m.wordText(i))
            assertEquals(w.text.length, m.wordLength(i))
            assertEquals(w.cost, m.unigramCost(i))
            assertEquals(w.flags, m.wordFlags(i))
            assertEquals(i, m.wordId(w.text))
        }
        val liftId = m.wordId(lift)
        assertEquals(2, m.wordLength(liftId))
        assertEquals(0x282E2, m.wordText(liftId).codePointAt(0))
        assertEquals(1, m.wordText(liftId).codePointCount(0, 2))
        assertTrue(m.wordFlags(liftId) and QuickFormat.WORD_FLAG_NO_COUNT != 0)
        assertEquals(QuickFormat.NOT_FOUND, m.wordId("冇"))
        assertEquals(QuickFormat.NOT_FOUND, m.wordId(""))
        assertEquals(m.wordId("好"), m.wordId("你好嗎", 1, 2))
        // A lone high surrogate is a prefix of the stored pair, not a match.
        assertEquals(QuickFormat.NOT_FOUND, m.wordId(lift, 0, 1))
    }

    @Test
    fun characterLookupByCodeFollowsStoredOrder() {
        val m = open()
        for (v in QuickVariant.values()) {
            assertEquals(listOf("你"), m.texts(m.chars(v, "of")))
            assertEquals(listOf("好"), m.texts(m.chars(v, "vd")))
            assertEquals(listOf("嗎", "喺"), m.texts(m.chars(v, "rf")))
            assertEquals(listOf("日"), m.texts(m.chars(v, "a")))
            assertEquals(listOf(lift), m.texts(m.chars(v, "jj")))
            assertEquals(0, m.chars(v, "zz").size)
            assertEquals(0, m.chars(v, "").size)
            assertEquals(0, m.chars(v, "ofv").size)
            assertEquals(0, m.chars(v, "OF").size)
        }
        val list = m.charList(QuickVariant.CJ3, "xxrfxx", 2, 4)
        assertEquals(2, m.charListSize(list))
        assertEquals("喺", m.wordText(m.charListWord(list, 1)))
        assertEquals(0, m.charListSize(QuickFormat.NO_LIST))
        try {
            m.charListWord(list, 2)
            fail("expected an exception")
        } catch (_: IndexOutOfBoundsException) {
        }
    }

    @Test
    fun variantsHaveTheirOwnCodes() {
        val m = open()
        assertEquals(listOf("怎"), m.texts(m.chars(QuickVariant.CJ3, "hp")))
        assertEquals(0, m.chars(QuickVariant.CJ5, "hp").size)
        assertEquals(listOf("怎"), m.texts(m.chars(QuickVariant.CJ5, "op")))
        assertEquals(0, m.chars(QuickVariant.CJ3, "op").size)

        assertEquals(listOf("怎樣"), m.texts(m.phrases(QuickVariant.CJ3, "hpdo")))
        assertEquals(0, m.phrases(QuickVariant.CJ5, "hpdo").size)
        assertEquals(listOf("怎樣"), m.texts(m.phrases(QuickVariant.CJ5, "opdo")))
        assertEquals(0, m.phrases(QuickVariant.CJ3, "opdo").size)
    }

    @Test
    fun aFileWithOneVariantReportsOnlyThatVariant() {
        val m = open(buildFixture(flags = QuickFormat.FLAG_CJ3, withBigrams = false))
        assertTrue(m.hasVariant(QuickVariant.CJ3))
        assertFalse(m.hasVariant(QuickVariant.CJ5))
        assertFalse(m.hasBigrams)
        assertEquals(listOf("你"), m.texts(m.chars(QuickVariant.CJ3, "of")))
        assertEquals(0, m.chars(QuickVariant.CJ5, "of").size)
        assertEquals(0, m.bigramCount)
        assertEquals(QuickFormat.NOT_FOUND, m.bigramCost(m.wordId("你"), m.wordId("好")))
    }

    @Test
    fun phraseLookupByExactKey() {
        val m = open()
        for (v in QuickVariant.values()) {
            assertEquals(listOf("你好"), m.texts(m.phrases(v, "ofvd")))
            assertEquals(listOf("你好嗎"), m.texts(m.phrases(v, "ofvdrf")))
            assertEquals(listOf("搭$lift"), m.texts(m.phrases(v, "qrjj")))
            assertEquals(listOf("你好嗎"), m.texts(m.phrases(v, "ofvdrfhello", 0, 6)))
            assertEquals(0, m.phrases(v, "ofv").size)
            assertEquals(0, m.phrases(v, "").size)
            assertEquals(0, m.phrases(v, "abcdefghijklm").size)
            assertEquals(0, m.phrases(v, "Ofvd").size)
        }
        assertEquals(phrases.size, m.phraseRowCount)
    }

    @Test
    fun phrasePrefixRowsCoverEveryKeyWithThePrefix() {
        val m = open()
        fun codes(range: Long) = (StaticModel.rangeStart(range) until StaticModel.rangeEnd(range))
            .map { QuickFormat.unpackKey(m.phraseKeyAt(it)) + ":" + m.wordText(m.phraseWordAt(it)) }
        assertEquals(listOf("ofvd:你好", "ofvdrf:你好嗎"), codes(m.phrasePrefixRows("of")))
        assertEquals(listOf("ofvd:你好", "ofvdrf:你好嗎"), codes(m.phrasePrefixRows("ofvd")))
        assertEquals(listOf("ofvdrf:你好嗎"), codes(m.phrasePrefixRows("ofvdr")))
        assertEquals(emptyList<String>(), codes(m.phrasePrefixRows("og")))
        assertEquals(listOf("qrjj:搭$lift"), codes(m.phrasePrefixRows("q")))
        val row = StaticModel.rangeStart(m.phrasePrefixRows("hp"))
        assertEquals(QuickFormat.PHRASE_FLAG_CJ3, m.phraseFlagsAt(row))
    }

    @Test
    fun keysPackFiveBitsPerLetterAndSortByPrefix() {
        val key = QuickFormat.packKey("ofvdrf")
        assertEquals(6, QuickFormat.keyLength(key))
        assertEquals("ofvdrf", QuickFormat.unpackKey(key))
        assertEquals("zzzzzzzzzzzz", QuickFormat.unpackKey(QuickFormat.packKey("zzzzzzzzzzzz")))
        assertEquals(QuickFormat.NO_KEY, QuickFormat.packKey("zzzzzzzzzzzzz"))
        assertEquals(QuickFormat.NO_KEY, QuickFormat.packKey("a1"))
        assertTrue(QuickFormat.compareKeys(QuickFormat.packKey("a"), QuickFormat.packKey("z")) < 0)
        assertTrue(QuickFormat.compareKeys(QuickFormat.packKey("of"), QuickFormat.packKey("ofa")) < 0)
        assertTrue(QuickFormat.compareKeys(QuickFormat.packKey("ofz"), QuickFormat.packKey("og")) < 0)
        assertTrue(QuickFormat.compareKeys(QuickFormat.packKey("yzzzzzzzzzzz"), QuickFormat.packKey("z")) < 0)
        assertEquals(0, QuickFormat.codeSlot("a"))
        assertEquals(1, QuickFormat.codeSlot("aa"))
        assertEquals(QuickFormat.CODE_SLOTS - 1, QuickFormat.codeSlot("zz"))
        assertEquals("of", QuickFormat.slotCode(QuickFormat.codeSlot("of")))
        assertEquals("x", QuickFormat.slotCode(QuickFormat.codeSlot("x")))
        assertEquals(-1, QuickFormat.codeSlot("abc"))
        assertEquals(255, QuickFormat.quantizeCost(40.0))
        assertEquals(20, QuickFormat.quantizeCost(2.5))
    }

    @Test
    fun englishWordsAndSurfaceForms() {
        val m = open()
        assertEquals(english.size, m.englishCount)
        val ok = m.englishIndex("ok")
        assertEquals("ok", m.englishKey(ok))
        assertEquals("OK", m.englishSurface(ok))
        assertTrue(m.englishHasSurface(ok))
        assertEquals(30, m.englishCost(ok))
        assertEquals(QuickFormat.ENGLISH_FLAG_HK, m.englishFlags(ok))
        assertEquals(ok, m.englishIndex("OK"))
        assertEquals(ok, m.englishIndex("Ok"))

        val hello = m.englishIndex("ofvdrfhello", 6, 11)
        assertEquals("hello", m.englishSurface(hello))
        assertFalse(m.englishHasSurface(hello))
        assertEquals("don't", m.englishSurface(m.englishIndex("dont")))
        assertEquals("WhatsApp", m.englishSurface(m.englishIndex("WHATSAPP")))
        assertEquals(QuickFormat.NOT_FOUND, m.englishIndex("hell"))
        assertEquals(QuickFormat.NOT_FOUND, m.englishIndex("hellos"))
        assertEquals(QuickFormat.NOT_FOUND, m.englishIndex(""))

        fun keys(range: Long) =
            (StaticModel.rangeStart(range) until StaticModel.rangeEnd(range)).map { m.englishKey(it) }
        assertEquals(listOf("hello", "help"), keys(m.englishPrefixRange("hel")))
        assertEquals(listOf("hello", "help"), keys(m.englishPrefixRange("HEL")))
        assertEquals(listOf("hello"), keys(m.englishPrefixRange("hello")))
        assertEquals(emptyList<String>(), keys(m.englishPrefixRange("hex")))
        assertEquals(english.map { it.key }, keys(m.englishPrefixRange("")))
    }

    @Test
    fun bigramsAndClassData() {
        val m = open()
        assertEquals(3, m.bigramCount)
        assertEquals(5, m.bigramCost(m.wordId("你"), m.wordId("好")))
        assertEquals(9, m.bigramCost(m.wordId("你好"), m.wordId("嗎")))
        assertEquals(20, m.bigramCost(m.wordId("你好"), m.wordId("喺")))
        assertEquals(QuickFormat.NOT_FOUND, m.bigramCost(m.wordId("你"), m.wordId("嗎")))
        assertEquals(QuickFormat.NOT_FOUND, m.bigramCost(m.wordId("好"), m.wordId("嗎")))

        assertEquals(24, m.zhToEnCost)
        assertEquals(12, m.enToZhCost)
        assertEquals(7, m.backoffCost)
        assertEquals(160, m.unknownCost)
        assertEquals(1, m.particleCount)
        assertEquals("嗎", m.wordText(m.particleAt(0)))
        assertTrue(m.isParticle(m.wordId("嗎")))
        assertFalse(m.isParticle(m.wordId("好")))
    }

    @Test
    fun worksOnADirectBufferAndLeavesTheCallersBufferAlone() {
        val bytes = buildFixture()
        val direct = ByteBuffer.allocateDirect(bytes.size)
        direct.put(bytes)
        direct.flip()
        direct.position(7)
        val m = StaticModel.open(direct)
        assertEquals(7, direct.position())
        assertEquals(ByteOrder.BIG_ENDIAN, direct.order())
        assertEquals(bytes.size, m.sizeBytes)
        assertEquals(listOf("你好嗎"), m.texts(m.phrases(QuickVariant.CJ3, "ofvdrf")))
    }

    @Test
    fun rejectsDamagedFiles() {
        val good = buildFixture()
        fun rejected(change: (ByteArray) -> ByteArray) {
            try {
                open(change(good.copyOf()))
                fail("expected the file to be rejected")
            } catch (_: IllegalArgumentException) {
            }
        }
        rejected { it[0] = 'X'.code.toByte(); it }
        rejected { it[4] = 9; it }
        rejected { it.copyOf(20) }
        rejected { it.copyOf(it.size - 1) }
        assertArrayEquals(good, buildFixture())
    }
}
