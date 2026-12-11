package com.passport.dictgen

import com.passport.quickcore.QuickFormat
import com.passport.quickcore.QuickVariant
import com.passport.quickcore.StaticModel
import java.io.File
import java.nio.ByteBuffer
import java.nio.file.Files
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class DictgenTest {
    private val lift = "𨋢" // 𨋢 U+282E2

    private inline fun <reified T : Throwable> assertThrows(block: () -> Unit): T {
        try {
            block()
        } catch (e: Throwable) {
            if (e is T) return e
            throw e
        }
        fail("expected ${T::class.java.simpleName}")
        throw AssertionError()
    }

    // ---- source parsers ----

    @Test
    fun miniJsonReadsNestedValuesAndEscapes() {
        val v = MiniJson.parse("﻿ {\"a\": [1, -2.5, true, null], \"b\": {\"c\": \"x\\n\\u4f60\\\"\"}, \"d\": \"\"}\r\n") as Map<*, *>
        assertEquals(listOf(1L, -2.5, true, null), v["a"])
        assertEquals("x\n你\"", (v["b"] as Map<*, *>)["c"])
        assertEquals("", v["d"])
        assertThrows<IllegalArgumentException> { MiniJson.parse("[1,") }
        assertThrows<IllegalArgumentException> { MiniJson.parse("{} x") }
    }

    @Test
    fun hkscsJsonUsesCodePointsAndParsesCangjieDefensively() {
        val json = "﻿[{\"codepoint\":\"00A8\",\"char\":\"¨\",\"hkscs-ver\":1999,\"cangjie\":\"\",\"cantonese\":\"\",\"H-Source\":\"H-C6D8\"},\r\n" +
            "{\"codepoint\":\"35CE\",\"char\":\"㗎\",\"hkscs-ver\":1999,\"cangjie\":\"RKSR\",\"cantonese\":\"gaa3\",\"H-Source\":\"H-9D67\"},\r\n" +
            "{\"codepoint\":\"35AD\",\"char\":\"㖭\",\"hkscs-ver\":2001,\"cangjie\":\"RHKP, RMKP\",\"cantonese\":\"\",\"H-Source\":\"\"},\r\n" +
            "{\"codepoint\":\"35E9\",\"char\":\"㗩\",\"hkscs-ver\":2004,\"cangjie\":\"口尸卜日\",\"cantonese\":\"\",\"H-Source\":\"\"},\r\n" +
            "{\"codepoint\":\"282E2\",\"char\":\"$lift\",\"hkscs-ver\":2016,\"cangjie\":\"JJQMT\",\"cantonese\":\"lip1\",\"H-Source\":\"\"}]"
        val entries = HkscsJson.parse(json)
        assertEquals(listOf("¨", "㗎", "㖭", "㗩", lift), entries.map { it.char })
        assertEquals(listOf(1999, 1999, 2001, 2004, 2016), entries.map { it.version })
        assertEquals(emptyList<String>(), entries[0].cangjie)
        assertEquals(listOf("rksr"), entries[1].cangjie)
        assertEquals(listOf("rhkp", "rmkp"), entries[2].cangjie)
        assertEquals(listOf("rsya"), entries[3].cangjie)
        assertEquals(listOf("jjqmt"), entries[4].cangjie)
        assertEquals(2, entries[4].char.length)
    }

    @Test
    fun hkscsCangjieFieldIgnoresWhatItCannotRead() {
        assertEquals(listOf("fke", "vihe", "ivke"), HkscsJson.parseCangjieField("FKE,VIHE,IVKE"))
        assertEquals(listOf("by", "blm"), HkscsJson.parseCangjieField("BY，BLM"))
        assertEquals(emptyList<String>(), HkscsJson.parseCangjieField("（無）"))
        assertEquals(listOf("ab"), HkscsJson.parseCangjieField("AB, A?B, ABCDEF"))
        assertEquals(listOf("x", "z"), HkscsJson.parseCangjieField("難 重"))
    }

    @Test
    fun unihanParserKeepsOnlyTheFieldsItNeeds() {
        val u = UnihanData()
        u.addLines(
            """
            # Unihan_DictionaryLikeData.txt
            U+4F60	kCangjie	ONF
            U+4F60	kHKGlyph	0114
            U+4F60	kBigFive	A741
            U+4F60	kTotalStrokes	7
            U+7172	kCangjie	FWB
            U+282E2	kCangjie	JJQMT
            U+56FD	kTraditionalVariant	U+570B
            U+53F0	kTraditionalVariant	U+53F0 U+6AAF<kFenn U+81FA
            U+9999	kCangjie	12
            """.trimIndent().lineSequence(),
        )
        assertEquals(mapOf("你" to "onf", "煲" to "fwb", lift to "jjqmt"), u.cangjie)
        assertEquals(setOf("你"), u.hkGlyph)
        assertEquals(setOf("你"), u.bigFive)
        assertEquals(setOf("國"), u.traditionalVariants["国"])
        assertEquals(setOf("台", "檯", "臺"), u.traditionalVariants["台"])
    }

    @Test
    fun cinParserReadsTheChardefBlock() {
        val table = CinParser.parse(
            """
            #授權方式: Open Government Data License
            %ename Cangjie
            %keyname begin
            a 日
            %keyname end
            %chardef begin
            ONF 你
            odf	煲
            wml 曱
            al 曱
            al 曱
            a1 壞
            ab 兩字
            %chardef end
            zz 外
            """.trimIndent().lineSequence(),
        )
        assertEquals(mapOf("你" to listOf("onf"), "煲" to listOf("odf"), "曱" to listOf("wml", "al")), table)
    }

    @Test
    fun ibusParserReadsTheTableBlockAndTheLicenceLine() {
        val text = """
            ### CangJie Input Method the 5th Generation
            SCIM_Generic_Table_Phrase_Library_TEXT
            BEGIN_DEFINITION
            ### License
            LICENSE =  Freely redistributable without restriction
            END_DEFINITION
            BEGIN_TABLE
            "	“	949	### U+201C
            osp	怎	1000
            pn	乜	700
            ps	乜	800
            xpn	乜	800
            ### a comment
            jjqmt	$lift	500
            END_TABLE
            ab	外	1
        """.trimIndent()
        val table = IbusTableParser.parse(text.lineSequence())
        assertEquals(mapOf("怎" to listOf("osp"), "乜" to listOf("pn", "ps", "xpn"), lift to listOf("jjqmt")), table)
        assertEquals("Freely redistributable without restriction", IbusTableParser.licenceLine(text.lineSequence()))
        assertNull(IbusTableParser.licenceLine("BEGIN_TABLE\nLICENSE = GPL\n".lineSequence()))
    }

    @Test
    fun csvHandlesQuotesAndEmbeddedLineBreaks() {
        val rows = Csv.parse("Source,https://example.invalid/\r\n\"\n\",102830\r\n\"\"\"\",549\r\n係,63081\r\n\"a,b\",2\nlast,1")
        assertEquals(
            listOf(listOf("Source", "https://example.invalid/"), listOf("\n", "102830"), listOf("\"", "549"),
                listOf("係", "63081"), listOf("a,b", "2"), listOf("last", "1")),
            rows,
        )
    }

    @Test
    fun countParsersSkipHeadersAndBadRows() {
        assertEquals(
            listOf("係" to 63081L, "K歌" to 6L),
            CountParsers.wordsHk("Source,https://example.invalid/\r\n係,63081\r\nK歌,6\r\n零,0\r\nbad,x\r\n"),
        )
        assertEquals(
            listOf("你好" to 21493L, "爲" to 5L),
            CountParsers.essay("你好\t21493\n爲\t5\n㐀\t0\nno tab\n# c\t1\n".lineSequence()),
        )
        assertEquals(listOf("㓟皮", "唔該"), CountParsers.canclidWords("char,jyutping\n㓟皮,pai1 pei4\n唔該,m4 goi1\n"))
        assertThrows<IllegalArgumentException> { CountParsers.canclidWords("word,jp\n唔該,m4 goi1\n") }
    }

    // ---- t2hk ----

    private val variantTable = "# Open Chinese Convert (OpenCC) Dictionary\n# License: Apache-2.0 (see LICENSE)\n" +
        "爲\t為\n啓\t啓 啟\n臺\t台\n線\t線 綫\n說\t説\n衆\t眾\n"
    private val phraseTable = "# License: Apache-2.0 (see LICENSE)\n利舞台廣場\t利舞臺廣場\n利舞臺廣場\t利舞臺廣場\n北港島線\t北港島綫\n"

    private fun t2hk() = T2Hk(T2Hk.parseTable(phraseTable.lineSequence()), T2Hk.parseTable(variantTable.lineSequence()))

    @Test
    fun t2hkTablesTakeTheFirstValue() {
        val table = T2Hk.parseTable(variantTable.lineSequence())
        assertEquals("為", table["爲"])
        assertEquals("啓", table["啓"])
        assertEquals("線", table["線"])
        assertEquals(6, table.size)
        assertThrows<IllegalArgumentException> { T2Hk.parseTable(sequenceOf("no-tab-here")) }
    }

    @Test
    fun t2hkConvertsCharactersAndLetsPhrasesWin() {
        val c = t2hk()
        assertEquals("為什麼", c.convert("爲什麼"))
        assertEquals("大眾説台", c.convert("大衆說臺"))
        // The phrase entry maps to itself and protects 臺 from the character table.
        assertEquals("去利舞臺廣場睇戲", c.convert("去利舞臺廣場睇戲"))
        assertEquals("利舞臺廣場", c.convert("利舞台廣場"))
        assertEquals("北港島綫同東涌線", c.convert("北港島線同東涌線"))
        assertEquals("", c.convert(""))
        assertEquals("abc 你好", c.convert("abc 你好"))
        // NFC folds a CJK compatibility ideograph (U+F967 -> 不) before conversion.
        assertEquals("不", c.convert("不"))
        assertEquals("$lift 為", c.convert("$lift 爲"))
    }

    // ---- Quick codes ----

    @Test
    fun quickReductionKeepsFirstAndLastLetter() {
        assertEquals("of", QuickCodes.quickOf("onf"))
        assertEquals("rf", QuickCodes.quickOf("rsqf"))
        assertEquals("mm", QuickCodes.quickOf("mbrrm"))
        assertEquals("a", QuickCodes.quickOf("a"))
        assertEquals("he", QuickCodes.quickOf("he"))
        assertEquals(setOf("al", "wl"), QuickCodes.quickSet(listOf("al", "wml", "wmll")))
    }

    @Test
    fun cj3VoteKeepsUnihanUnlessOutvoted() {
        fun vote(unihan: String?, vararg others: Set<String>) = QuickCodes.voteCj3(unihan, others.toList())!!
        // 煲: every other source says "of".
        vote("fb", setOf("of"), setOf("of")).let {
            assertEquals("of", it.code); assertEquals(QuickCodes.Cj3Status.VOTED, it.status)
        }
        // One dissenter (Taiwan convention) does not outvote Unihan.
        vote("vi", setOf("vi"), setOf("vo")).let {
            assertEquals("vi", it.code); assertEquals(QuickCodes.Cj3Status.UNIHAN, it.status)
        }
        // A single rival is not a majority even without support for Unihan.
        assertEquals("ea", vote("ea", setOf("eg"), setOf("ec")).code)
        // 啓: HKSCS lists both, so it is a 2-2 tie and Unihan stays.
        assertEquals("ir", vote("ir", setOf("ir", "hr"), setOf("hr")).code)
        assertEquals("hr", vote("ir", setOf("hr"), setOf("hr")).code)
        assertEquals("of", vote("of").code)
        vote(null, setOf("on"), setOf("om"), setOf("om")).let {
            assertEquals("om", it.code); assertEquals(QuickCodes.Cj3Status.NO_UNIHAN, it.status)
        }
        // Tie without Unihan: the earlier source wins.
        assertEquals("mi", vote(null, setOf("mi"), setOf("mc")).code)
        assertNull(QuickCodes.voteCj3(null, emptyList()))
    }

    @Test
    fun cj5DropsXAndZCodesAndPrefersTheSharedCode() {
        assertEquals(listOf("op"), QuickCodes.cj5QuickCodes(listOf("osp"), "hp"))
        assertEquals(listOf("pn", "ps"), QuickCodes.cj5QuickCodes(listOf("pn", "ps", "xpn"), "pn"))
        assertEquals(listOf("rc", "rd"), QuickCodes.cj5QuickCodes(listOf("ridd", "rijc"), "rc"))
        assertEquals(listOf("rd", "rc"), QuickCodes.cj5QuickCodes(listOf("ridd", "rijc"), "zz"))
        assertEquals(emptyList<String>(), QuickCodes.cj5QuickCodes(listOf("xabkq", "zxct"), "ab"))
        // A bare "x" is the 難 key itself, not a prefix.
        assertEquals(listOf("x"), QuickCodes.cj5QuickCodes(listOf("x"), null))
        assertTrue(QuickCodes.isCj5SpecialCode("xa"))
        assertFalse(QuickCodes.isCj5SpecialCode("ax"))
    }

    @Test
    fun characterSetDropsSymbolsAndSimplifiedOnlyForms() {
        val dropped = HashMap<String, QuickCodes.Drop>()
        val set = QuickCodes.characterSet(
            bigFive = setOf("你", "台", "兀"),
            hkscs = listOf("¨", "国", "税", "悦", lift, "㗎"),
            hkGlyph = setOf("悦"),
            traditionalVariants = mapOf("国" to setOf("國"), "税" to setOf("稅"), "悦" to setOf("悅"), "台" to setOf("台", "臺")),
            hkForms = setOf("税"),
            dropped = dropped,
        )
        assertEquals(listOf("㗎", "你", "台", "悦", "税", lift), set.toList())
        assertEquals(QuickCodes.Drop.NOT_IDEOGRAPH, dropped["¨"])
        assertEquals(QuickCodes.Drop.NOT_IDEOGRAPH, dropped["兀"])
        assertEquals(QuickCodes.Drop.SIMPLIFIED_ONLY, dropped["国"])
        assertEquals(3, dropped.size)
    }

    // ---- Stage A on a small fixture ----

    private fun unihan(vararg lines: String) = UnihanData().apply { addLines(lines.asSequence()) }

    private fun fixtureInputs(
        overrides: List<OverrideRow> = listOf(OverrideRow("煲", listOf("of"), "test")),
        wordsHkCharCount: List<Pair<String, Long>> = listOf("係" to 600L, "你" to 300L, " " to 99L),
    ): StageAInputs {
        val big5 = "你好嗎怎煲爲為我日説台係唔該香港"
        val cj = mapOf(
            "你" to "ONF", "好" to "VND", "嗎" to "RSQF", "怎" to "HSP", "煲" to "FWB", "爲" to "BHNF", "為" to "IKNF",
            "我" to "HQI", "日" to "A", "説" to "YRCRU", "台" to "IR", "係" to "OHVF", "唔" to "RMMR", "該" to "YRYVO",
            "香" to "HDA", "港" to "ETCU", "喺" to "RHYJ", "鋼" to "CAPP",
        )
        val lines = ArrayList<String>()
        big5.forEach { lines.add("U+%04X\tkBigFive\tA440".format(it.code)) }
        lines.add("U+92FC\tkBigFive\tBFFB")
        cj.forEach { (ch, code) -> lines.add("U+%04X\tkCangjie\t$code".format(ch.codePointAt(0))) }
        "你好我日係".forEach { lines.add("U+%04X\tkHKGlyph\t0001".format(it.code)) }
        lines.add("U+56FD\tkTraditionalVariant\tU+570B")
        return StageAInputs(
            unihan = unihan(*lines.toTypedArray()),
            hkscs = listOf(
                HkscsEntry("喺", 1999, listOf("rhyj")),
                HkscsEntry(lift, 2016, listOf("jjqmt")),
                HkscsEntry("国", 1999, listOf("wmgi")),
                HkscsEntry("¨", 1999, emptyList()),
            ),
            cnsCangjie = mapOf("煲" to listOf("odf"), "鋼" to listOf("cbtu"), "我" to listOf("hqi"), lift to listOf("jjqmt")),
            ibusCangjie3 = mapOf("煲" to listOf("odf"), "鋼" to listOf("cbtu"), "我" to listOf("hqi"), "怎" to listOf("hsp")),
            ibusCangjie5 = mapOf(
                "你" to listOf("onf"), "好" to listOf("vnd"), "嗎" to listOf("rsqf"), "怎" to listOf("osp"),
                "煲" to listOf("odf"), "為" to listOf("iknf", "xbhnf"), "我" to listOf("hqi"), "日" to listOf("a"),
                "説" to listOf("yrcru"), "台" to listOf("ir"), "係" to listOf("ohvf"), "唔" to listOf("rmmr"),
                "該" to listOf("yryvo"), "香" to listOf("hda"), "港" to listOf("etcu"), "喺" to listOf("rhyj", "rkld"),
                "鋼" to listOf("cbtu"), "爲" to listOf("bhnf"),
            ),
            hkVariants = mapOf("爲" to "為", "說" to "説", "臺" to "台"),
            hkVariantsPhrases = emptyMap(),
            essayCantonese = listOf("你" to 900L, "好" to 800L, "你好" to 200L, "你好嗎" to 20L, "爲" to 50L, "為" to 5L,
                "係" to 1000L, "唔該" to 300L, "T恤" to 40L, "俊俊" to 100L, "好好" to 400L, "香港" to 100L),
            rimeEssay = listOf("你" to 500L, "你好" to 200L, "爲" to 500L, "你好嗎" to 20L, "香港" to 100L, "国" to 9L),
            wordsHkCharCount = wordsHkCharCount,
            wordsHkWordCount = listOf("唔該" to 100L, "係" to 600L, "ok" to 50L),
            canclidWords = listOf("唔該", "好日", "香港", "喺"),
            overrides = overrides,
            englishWords = listOf("the", "i", "its", "it's", "don't", "i'm", "can't", "cant", "o'clock", "", "the"),
        )
    }

    @Test
    fun stageABuildsCodesWithVariantsVotesOverridesAndFlags() {
        val result = StageA.build(fixtureInputs())
        val t = result.chars.associateBy { it.char }
        // Characters in code point order; ¨ and the simplified-only 国 are gone; 𨋢 has no Unihan code here.
        assertEquals(result.chars.map { it.char.codePointAt(0) }.sorted(), result.chars.map { it.char.codePointAt(0) })
        assertNull(t["国"])
        assertNull(t["¨"])
        assertEquals(listOf("of"), t.getValue("你").cj3)
        assertEquals("h", t.getValue("你").flags)
        // Cangjie 3 / 5 difference.
        assertEquals(listOf("hp"), t.getValue("怎").cj3)
        assertEquals(listOf("op"), t.getValue("怎").cj5)
        // Override beats the (also winning) vote; vote alone fixes 鋼.
        assertEquals(listOf("of"), t.getValue("煲").cj3)
        assertEquals("o", t.getValue("煲").flags)
        assertEquals(listOf("cu"), t.getValue("鋼").cj3)
        assertEquals("v", t.getValue("鋼").flags)
        // No Unihan code: taken from HKSCS and cin-tables; not in the Cangjie 5 table: falls back.
        assertEquals(listOf("jt"), t.getValue(lift).cj3)
        assertEquals(listOf("jt"), t.getValue(lift).cj5)
        assertEquals("uf", t.getValue(lift).flags)
        // Cangjie 5 alternates: x-prefixed dropped, shared code first.
        assertEquals(listOf("if"), t.getValue("為").cj5)
        assertEquals(listOf("rj", "rd"), t.getValue("喺").cj5)
        assertEquals("-", t.getValue("喺").flags)
        assertTrue(result.report.contains("corrected by majority vote (Unihan outvoted): 1"))
        assertTrue(result.report.contains("primary Quick code differs between Cangjie 3 and 5: 1"))
    }

    @Test
    fun stageAWithoutTheOverrideStillFixesByVote() {
        val t = StageA.build(fixtureInputs(overrides = emptyList())).chars.associateBy { it.char }
        assertEquals(listOf("of"), t.getValue("煲").cj3)
        assertEquals("v", t.getValue("煲").flags)
        assertThrows<IllegalArgumentException> {
            StageA.build(fixtureInputs(overrides = listOf(OverrideRow("国", listOf("wi"), "not in the set"))))
        }
    }

    @Test
    fun stageAMixesFrequenciesAfterNormalisation() {
        val result = StageA.build(fixtureInputs())
        val t = result.chars.associateBy { it.char }
        // 爲 is folded into 為 by t2hk, so the HK form carries the count and the other form has none.
        assertEquals(0L, t.getValue("爲").freq)
        assertTrue(t.getValue("為").freq > 0)
        assertTrue(t.getValue("係").freq > t.getValue("你").freq)
        assertTrue(t.getValue("你").freq > t.getValue("好").freq)
        assertEquals(0L, t.getValue("日").freq)

        val words = result.words.associate { it.word to it.count }
        assertEquals(result.words.map { it.word }.sorted(), result.words.map { it.word })
        assertTrue(words.getValue("你好") > words.getValue("你好嗎"))
        assertNotNull(words["唔該"])
        // Lexicon-only word enters at the floor count; words with characters outside the table are dropped.
        assertEquals(1L, words["好日"])
        assertNull(words["T恤"])
        assertNull(words["俊俊"])
        assertNull(words["喺"])
        // 好好 is known only to essay-cantonese: kept, but damped below its raw share.
        val raw = words.getValue("香港")
        assertTrue(words.getValue("好好") < raw)
        assertTrue(result.report.contains("T恤(40)"))
    }

    @Test
    fun stageARespectsTheWordBudget() {
        val params = StageAParams(frequencyWordBudget = 2, maxWords = 3)
        val words = StageA.build(fixtureInputs(), params).words.map { it.word }.toSet()
        // The two best-supported frequency words, then one lexicon-only word.
        // 香港 outranks 你好 here because it is attested in a lexicon (CanCLID).
        assertEquals(setOf("唔該", "香港", "好日"), words)
        assertEquals(setOf("唔該", "香港"), StageA.build(fixtureInputs(), StageAParams(frequencyWordBudget = 2, maxWords = 2)).words.map { it.word }.toSet())
    }

    @Test
    fun englishKeysAreLettersOnly() {
        val rows = StageA.buildEnglish(listOf("the", "i", "its", "it's", "don't", "i'm", "can't", "cant", "o'clock", "", "the", "naïve"))
        assertEquals(
            listOf(
                EnglishRow("the", 1, "the"), EnglishRow("i", 2, "I"), EnglishRow("its", 3, "its"),
                EnglishRow("dont", 5, "don't"), EnglishRow("im", 6, "I'm"), EnglishRow("cant", 8, "cant"),
                EnglishRow("oclock", 9, "o'clock"),
            ),
            rows,
        )
    }

    // ---- sources.lock and the fetcher ----

    private val lockText = "# comment\n" +
        "a\tone.txt\thttps://example.invalid/one.txt\tcommit abc\t-\tCC0-1.0\n" +
        "\n" +
        "b\ttwo.txt\trepo:app/two.txt\tlocal\t${sha256Hex("two".toByteArray())}\tMIT\n"

    @Test
    fun sourcesLockParsesUpdatesAndHashesWithLfLineEnds() {
        val lock = SourcesLock.parse(lockText)
        assertEquals(2, lock.entries.size)
        assertEquals("https://example.invalid/one.txt", lock.entry("a", "one.txt").url)
        assertEquals(lockText, lock.text())
        assertArrayEquals(lock.hash(), SourcesLock.parse(lockText.replace("\n", "\r\n")).hash())
        val updated = lock.withHashes(mapOf(("a" to "one.txt") to "0".repeat(64)))
        assertEquals("0".repeat(64), updated.entry("a", "one.txt").sha256)
        assertTrue(updated.text().startsWith("# comment\n"))
        assertFalse(lock.hash().contentEquals(updated.hash()))
        assertThrows<IllegalArgumentException> { SourcesLock.parse("a\tone.txt\thttps://x\tpin\tnothex\tMIT\n") }
        assertThrows<IllegalArgumentException> { SourcesLock.parse("a\t../one.txt\thttps://x\tpin\t-\tMIT\n") }
        assertThrows<IllegalArgumentException> { SourcesLock.parse("a\tone.txt\thttps://x\tpin\t-\n") }
        assertThrows<IllegalArgumentException> { lock.entry("a", "missing.txt") }
    }

    @Test
    fun fetcherDownloadsOnceVerifiesAndCanUpdateTheLock() {
        val dir = Files.createTempDirectory("dictgen-test").toFile()
        try {
            val cache = File(dir, "cache")
            val local = File(dir, "two.txt").apply { writeText("two") }
            val repoFiles = mapOf("repo:app/two.txt" to local)
            var downloads = 0
            val download: (String) -> ByteArray = { downloads++; "one".toByteArray() }
            val lock = SourcesLock.parse(lockText)

            // The hash of a/one.txt is not recorded yet: refused without --update-lock.
            val strict = SourceFetcher(lock, cache, repoFiles, updateLock = false, log = {}, download = download)
            assertThrows<IllegalStateException> { strict.bytes("a", "one.txt") }
            assertEquals("two", strict.text("b", "two.txt"))

            val updating = SourceFetcher(lock, cache, repoFiles, updateLock = true, log = {}, download = download)
            assertEquals("one", updating.text("a", "one.txt"))
            assertEquals(mapOf(("a" to "one.txt") to sha256Hex("one".toByteArray())), updating.newHashes)
            assertEquals(1, downloads) // the cached copy was reused
            assertTrue(File(cache, "a/one.txt").isFile)

            val locked = lock.withHashes(updating.newHashes)
            val again = SourceFetcher(locked, cache, repoFiles, updateLock = false, log = {}, download = download)
            assertEquals("one", again.text("a", "one.txt"))
            assertEquals(1, downloads)

            // A changed file is caught, for downloads and for repository files.
            File(cache, "a/one.txt").writeText("tampered")
            assertThrows<IllegalStateException> { again.bytes("a", "one.txt") }
            local.writeText("changed")
            assertThrows<IllegalStateException> { again.bytes("b", "two.txt") }
        } finally {
            dir.deleteRecursively()
        }
    }

    // ---- intermediates ----

    @Test
    fun intermediatesRoundTripWithHeaders() {
        val chars = listOf(
            CharRow("你", listOf("of"), listOf("of"), 123, "h"),
            CharRow("喺", listOf("rj"), listOf("rj", "rd"), 0, "-"),
            CharRow(lift, listOf("jt"), listOf("jt"), 7, "uf"),
        )
        val text = Intermediates.renderQuickTable(listOf("licence line"), chars)
        assertTrue(text.startsWith("# licence line\n# columns: char\t"))
        assertEquals(chars, Intermediates.parseQuickTable(text))
        assertEquals(chars, Intermediates.parseQuickTable(text.replace("\n", "\r\n")))
        assertThrows<IllegalArgumentException> { Intermediates.parseQuickTable("你\tofx\tof\t1\t-\n") }
        assertThrows<IllegalArgumentException> { Intermediates.parseQuickTable("你\tof\tof\t1\t-\n你\tof\tof\t1\t-\n") }
        assertThrows<IllegalArgumentException> { Intermediates.parseQuickTable("你好\tof\tof\t1\t-\n") }

        val words = listOf(WordRow("你好", 10), WordRow("搭$lift", 1))
        assertEquals(words, Intermediates.parseWords(Intermediates.renderWords(listOf("h"), words)))
        val english = listOf(EnglishRow("dont", 5, "don't"), EnglishRow("the", 1, "the"))
        assertEquals(english, Intermediates.parseEnglish(Intermediates.renderEnglish(listOf("h"), english)))

        assertEquals(listOf(EnHkRow("whatsapp", "WhatsApp", 1), EnHkRow("wifi", "Wi-Fi", 2)),
            Intermediates.parseEnHk("# c\nwhatsapp\tWhatsApp\t1\nwifi\tWi-Fi\t2\n"))
        assertThrows<IllegalArgumentException> { Intermediates.parseEnHk("mtr\tMTRC\t1\n") }
        assertThrows<IllegalArgumentException> { Intermediates.parseEnHk("ok\tOK\t4\n") }
        assertEquals(listOf("咗", "啦"), Intermediates.parseParticles("# c\n咗\n\n啦\n"))
        assertEquals(listOf(OverrideRow("煲", listOf("of"), "why")), Intermediates.parseOverrides("# c\n煲\tof\twhy\n"))
        assertThrows<IllegalArgumentException> { Intermediates.parseOverrides("煲\tof\t \n") }
    }

    // ---- Stage B: writer -> reader ----

    private fun stageBInputs(words: List<WordRow>? = null) = StageBInputs(
        chars = listOf(
            CharRow("你", listOf("of"), listOf("of"), 900, "h"),
            CharRow("煲", listOf("of"), listOf("of"), 30, "o"),
            CharRow("佣", listOf("of"), listOf("of"), 30, "h"),
            CharRow("好", listOf("vd"), listOf("vd"), 800, "h"),
            CharRow("嗎", listOf("rf"), listOf("rf"), 200, "h"),
            CharRow("喺", listOf("rf"), listOf("rf", "rd"), 700, "-"),
            CharRow("我", listOf("hi"), listOf("hi"), 950, "h"),
            CharRow("日", listOf("a"), listOf("a"), 500, "h"),
            CharRow("怎", listOf("hp"), listOf("op"), 100, "h"),
            CharRow("樣", listOf("dq"), listOf("dq"), 300, "h"),
            CharRow("咗", listOf("rm"), listOf("rm"), 600, "-"),
            CharRow(lift, listOf("jt"), listOf("jt"), 0, "uf"),
        ),
        words = words ?: listOf(
            WordRow("你好", 120), WordRow("你好嗎", 20), WordRow("怎樣", 60), WordRow("佣好", 3), WordRow("搭好".replace("搭", lift), 1),
        ),
        english = listOf(EnglishRow("the", 1, "the"), EnglishRow("hello", 4000, "hello"), EnglishRow("dont", 29000, "don't"), EnglishRow("ok", 9000, "ok")),
        enHk = listOf(EnHkRow("ok", "OK", 1), EnHkRow("whatsapp", "WhatsApp", 1)),
        particles = listOf("咗", "嗎"),
        sourcesLockHash = ByteArray(32) { 7 },
    )

    private fun StaticModel.texts(ids: IntArray) = ids.map { wordText(it) }

    @Test
    fun compiledFileReadsBackThroughStaticModel() {
        val result = StageB.build(stageBInputs())
        assertEquals(emptyList<String>(), result.failures)
        val m = StaticModel.open(ByteBuffer.wrap(result.bytes))
        assertTrue(m.verifyBuildId())
        assertTrue(m.hasVariant(QuickVariant.CJ3) && m.hasVariant(QuickVariant.CJ5))
        assertFalse(m.hasBigrams)
        assertEquals(0, m.sectionLength("BIGR"))
        assertEquals("07".repeat(32), m.sourcesLockHash)
        assertEquals(12 + 5, m.wordCount)

        // Frequency order, then kHKGlyph before the others on a tie.
        assertEquals(listOf("你", "佣", "煲"), m.texts(m.chars(QuickVariant.CJ3, "of")))
        assertEquals(listOf("喺", "嗎"), m.texts(m.chars(QuickVariant.CJ5, "rf")))
        // Alternate Cangjie 5 code: lookup only.
        assertEquals(listOf("喺"), m.texts(m.chars(QuickVariant.CJ5, "rd")))
        assertEquals(0, m.chars(QuickVariant.CJ3, "rd").size)
        assertEquals(listOf("怎"), m.texts(m.chars(QuickVariant.CJ3, "hp")))
        assertEquals(listOf("怎"), m.texts(m.chars(QuickVariant.CJ5, "op")))
        assertEquals(0, m.chars(QuickVariant.CJ5, "hp").size)
        assertEquals(listOf(lift), m.texts(m.chars(QuickVariant.CJ3, "jt")))

        // One shared row for most words, two rows for the word with a differing character.
        assertEquals(listOf("你好", "佣好"), m.texts(m.phrases(QuickVariant.CJ3, "ofvd")))
        assertEquals(listOf("你好嗎"), m.texts(m.phrases(QuickVariant.CJ5, "ofvdrf")))
        assertEquals(listOf("怎樣"), m.texts(m.phrases(QuickVariant.CJ3, "hpdq")))
        assertEquals(listOf("怎樣"), m.texts(m.phrases(QuickVariant.CJ5, "opdq")))
        assertEquals(0, m.phrases(QuickVariant.CJ5, "hpdq").size)
        assertEquals(listOf("${lift}好"), m.texts(m.phrases(QuickVariant.CJ3, "jtvd")))
        assertEquals(5 + 1, m.phraseRowCount)

        // Costs: more frequent is cheaper; an entry without a count sits at the floor.
        assertTrue(m.unigramCost(m.wordId("我")) < m.unigramCost(m.wordId("怎")))
        assertTrue(m.unigramCost(m.wordId("你好")) < m.unigramCost(m.wordId("你好嗎")))
        val liftId = m.wordId(lift)
        assertEquals(m.unknownCost, m.unigramCost(liftId))
        assertEquals(QuickFormat.WORD_FLAG_CHAR or QuickFormat.WORD_FLAG_NO_COUNT, m.wordFlags(liftId))
        assertEquals(QuickFormat.WORD_FLAG_CHAR or QuickFormat.WORD_FLAG_HK_COMMON, m.wordFlags(m.wordId("你")))
        assertEquals(0, m.wordFlags(m.wordId("你好")))

        // English: en-hk.tsv overrides the surface form and can only lower the cost.
        assertEquals(5, m.englishCount)
        val ok = m.englishIndex("ok")
        assertEquals("OK", m.englishSurface(ok))
        assertEquals(QuickFormat.ENGLISH_FLAG_HK, m.englishFlags(ok))
        assertTrue(m.englishCost(ok) < m.englishCost(m.englishIndex("hello")))
        assertTrue(m.englishCost(m.englishIndex("the")) < m.englishCost(ok))
        assertEquals("don't", m.englishSurface(m.englishIndex("dont")))
        assertEquals("WhatsApp", m.englishSurface(m.englishIndex("whatsapp")))

        // A word written with an apostrophe is not left at its rank at the end of the source list.
        assertTrue(m.englishCost(m.englishIndex("dont")) < m.englishCost(m.englishIndex("hello")))

        assertEquals(12, m.zhToEnCost)
        assertEquals(12, m.enToZhCost)
        assertEquals(10, m.backoffCost)
        assertEquals(setOf("咗", "嗎"), (0 until m.particleCount).map { m.wordText(m.particleAt(it)) }.toSet())
        assertTrue(result.stats.contains("self-check: passed"))
        assertTrue(result.stats.contains("primary Quick code differs: 1 of 12 characters"))
    }

    @Test
    fun compilingTwiceGivesIdenticalBytes() {
        val a = StageB.build(stageBInputs())
        val b = StageB.build(stageBInputs())
        assertArrayEquals(a.bytes, b.bytes)
        assertEquals(a.stats, b.stats)
        val other = StageB.build(stageBInputs(words = listOf(WordRow("你好", 121), WordRow("你好嗎", 20))))
        assertFalse(a.bytes.contentEquals(other.bytes))
    }

    @Test
    fun stageBRunsTheBenchmarkCoreSetAgainstTheBaseline() {
        fun build(core: String, baseline: String): StageBResult {
            val base = stageBInputs()
            return StageB.build(StageBInputs(base.chars, base.words, base.english, base.enHk, base.particles, base.sourcesLockHash, BenchGateInputs(core, baseline)))
        }
        val core = "# cases\n{你好嗎}\t你好嗎\tbasic\n{佣好}\t佣好\trare\nok{咗}\tOK咗\tmixed\n"
        // The baseline records what the decoder does: nothing to report.
        val passing = build(core, "cj3\tcore\t{你好嗎}\t\t1\ncj3\tcore\t{佣好}\t\t2\ncj5\tcore\t{你好嗎}\t\t1\ncj5\tcore\tok{咗}\t\t1\n")
        assertEquals(emptyList<String>(), passing.failures)
        assertTrue(passing.stats.contains("benchmark core set: run against the baseline"))
        // 佣好 is the second reading of "ofvd"; a baseline that says "first candidate" is a regression.
        val failing = build(core, "cj3\tcore\t{你好嗎}\t\t1\ncj3\tcore\t{佣好}\t\t1\ncj5\tcore\t{你好嗎}\t\t1\n")
        assertEquals(1, failing.failures.size)
        assertTrue(failing.failures[0], failing.failures[0].contains("benchmark core (cj3): {佣好}") && failing.failures[0].contains("was first candidate"))
        assertTrue(failing.stats.contains("self-check: FAILED"))
        // A variant without any baseline row is reported, so the gate cannot be skipped by accident.
        val oneVariant = build(core, "cj3\tcore\t{你好嗎}\t\t1\n")
        assertTrue(oneVariant.failures.single().contains("(cj5): the baseline has no row"))
        // Without case files the gate is off.
        assertTrue(StageB.build(stageBInputs()).stats.contains("benchmark core set: not run"))
    }

    @Test
    fun hongKongVariantPairsFollowWordsHkUsage() {
        val report = StringBuilder()
        val inputs = fixtureInputs(wordsHkCharCount = listOf("說" to 50L, "説" to 2L, "臺" to 5L, "爲" to 100L, "為" to 90L))
        val variants = StageA.usageCheckedVariants(inputs, StageAParams(), report)
        // 說 is what people write: the pair is turned round. Weak or balanced evidence keeps OpenCC's direction.
        assertEquals(mapOf("爲" to "為", "臺" to "台", "説" to "說"), variants)
        assertTrue(report.toString().contains("turned round by words.hk usage: 1"))
        assertTrue(report.toString().contains("説→說(50:2)"))
        val t2hk = T2Hk(emptyMap(), variants)
        assertEquals("說話", t2hk.convert("説話"))
        assertEquals("說話", t2hk.convert("說話"))
        assertEquals("因為", t2hk.convert("因爲"))
        // Without usage evidence nothing changes.
        assertEquals(fixtureInputs().hkVariants, StageA.usageCheckedVariants(fixtureInputs(), StageAParams()))
    }

    @Test
    fun selfCheckReportsAMissingKnownLookup() {
        val result = StageB.build(stageBInputs(words = listOf(WordRow("你好", 120))))
        assertTrue(result.failures.any { it.contains("你好嗎") && it.contains("ofvdrf") })
        assertTrue(result.stats.contains("self-check: FAILED"))
    }

    @Test
    fun compileRejectsInconsistentInputs() {
        val base = stageBInputs()
        fun with(words: List<WordRow> = base.words, particles: List<String> = base.particles) =
            StageBInputs(base.chars, words, base.english, base.enHk, particles, base.sourcesLockHash)
        assertThrows<IllegalArgumentException> { StageB.compile(with(words = listOf(WordRow("你冇", 1)))) }
        assertThrows<IllegalArgumentException> { StageB.compile(with(words = listOf(WordRow("你", 1)))) }
        assertThrows<IllegalArgumentException> { StageB.compile(with(particles = listOf("啦"))) }
    }

    @Test
    fun writerRoundTripsBigramsAndChecksItsInput() {
        val words = listOf("你", "你好", "好").sorted().map { QuickBinContent.Word(it, 10, 0) }
        fun content(w: List<QuickBinContent.Word> = words, bigrams: List<QuickBinContent.Bigram> = emptyList()) = QuickBinContent(
            words = w,
            codeLists = mapOf(QuickVariant.CJ3 to mapOf("of" to intArrayOf(0))),
            phrases = listOf(QuickBinContent.Phrase("ofvd", 1, QuickFormat.PHRASE_FLAG_CJ3)),
            bigrams = bigrams,
            english = emptyList(),
            zhToEnCost = 1, enToZhCost = 2, backoffCost = 3, unknownCost = 4,
            particles = IntArray(0),
            sourcesLockHash = ByteArray(32),
        )
        val m = StaticModel.open(ByteBuffer.wrap(QuickBinWriter.write(content(bigrams = listOf(
            QuickBinContent.Bigram(2, 0, 9), QuickBinContent.Bigram(0, 2, 5), QuickBinContent.Bigram(0, 1, 6),
        )))))
        assertTrue(m.hasBigrams)
        assertTrue(m.hasVariant(QuickVariant.CJ3))
        assertFalse(m.hasVariant(QuickVariant.CJ5))
        assertEquals(3, m.bigramCount)
        assertEquals(5, m.bigramCost(0, 2))
        assertEquals(6, m.bigramCost(0, 1))
        assertEquals(9, m.bigramCost(2, 0))
        assertEquals(QuickFormat.NOT_FOUND, m.bigramCost(1, 0))
        assertEquals(0, m.chars(QuickVariant.CJ5, "of").size)
        assertEquals(1, m.phrases(QuickVariant.CJ3, "ofvd").size)

        assertThrows<IllegalArgumentException> { QuickBinWriter.write(content(w = words.reversed())) }
        assertThrows<IllegalArgumentException> { QuickBinWriter.write(content(bigrams = listOf(QuickBinContent.Bigram(0, 9, 1)))) }
        assertThrows<IllegalArgumentException> {
            QuickBinWriter.write(content(bigrams = listOf(QuickBinContent.Bigram(0, 1, 1), QuickBinContent.Bigram(0, 1, 2))))
        }
    }
}
