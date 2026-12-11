package com.passport.wubi86

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class DictionaryParserTest {
    @Test
    fun bundledSymbolGroupsKeepOriginalPriorityAndReachBeyondPrefixLimit() {
        val parsed = DictionaryParser.parse(File("src/main/assets/Minimal.txt").readText())
        val lowerGreek = parsed.candidates("zzxx")
        val special = parsed.candidates("zzts")

        assertEquals(listOf("α", "β", "γ", "δ", "ε", "θ", "μ", "λ", "π"), lowerGreek.take(9).map { it.text })
        assertEquals(24, lowerGreek.size)
        assertEquals("ω", lowerGreek.last().text)
        assertEquals(27, special.size)
        assertEquals("♂", special.first().text)
        assertEquals(89, parsed.candidates("zzrd").size)
        assertEquals(listOf("€", "$", "￠", "£", "￡", "¥", "￥", "฿"), parsed.candidates("ofhb").map { it.text })
    }

    @Test
    fun parsesCommentsDuplicatesAndCommaCandidateInOrder() {
        val parsed = DictionaryParser.parse(
            "\uFEFF# note\nzzxx,α,β\nzzm,,\nzzxx,γ\n\n",
        )

        assertEquals(listOf("α", "β", "γ"), parsed.entries["zzxx"])
        assertEquals(listOf(","), parsed.entries["zzm"])
    }

    @Test
    fun rejectsEmptyCandidatesWithLineNumber() {
        val error = assertThrows(DictionaryFormatException::class.java) {
            DictionaryParser.parse("ok,好\nbad,a,,b")
        }
        assertEquals(true, error.message?.startsWith("第 2 行"))
    }

    @Test
    fun acceptsEmptyDictionary() {
        assertEquals(0, DictionaryParser.parse("# only comments\n\n").entries.size)
    }

    @Test
    fun candidatesPutExactMatchesFirstThenFillFromLongerCodes() {
        val parsed = DictionaryParser.parse(
            "aa,甲\na,工\nab,乙\naaa,甲,丙\nac,丁\n",
        )

        assertEquals(
            listOf(
                WubiCandidate("工", null, consumed = 1),
                WubiCandidate("甲", 'a', consumed = 1),
                WubiCandidate("乙", 'b', consumed = 1),
                WubiCandidate("丁", 'c', consumed = 1),
                WubiCandidate("丙", 'a', consumed = 1),
            ),
            parsed.candidates("a"),
        )
        assertEquals(listOf(WubiCandidate("甲", null, consumed = 2), WubiCandidate("丙", 'a', consumed = 2)), parsed.candidates("aa"))
        assertEquals(emptyList<WubiCandidate>(), parsed.candidates("z"))
    }

    @Test
    fun exactCandidatesAreNotTruncated() {
        val greek = listOf("α", "β", "γ", "δ", "ε", "θ", "μ", "λ", "π")
        val special = listOf("♂", "♀", "§", "№", "☆", "★", "□", "■", "※")
        val parsed = DictionaryParser.parse(
            "zzxx,${greek.joinToString(",")}\nzzts,${special.joinToString(",")}\n",
        )

        assertEquals(greek, parsed.candidates("zzxx").map { it.text })
        assertEquals(special, parsed.candidates("zzts").map { it.text })
        assertEquals(List(greek.size) { null }, parsed.candidates("zzxx").map { it.nextKey })
    }

    @Test
    fun exactCandidatesCanExceedPrefixLimit() {
        val exact = (1..55).map { "候选$it" }
        val parsed = DictionaryParser.parse("a,${exact.joinToString(",")}\naa,前缀\n")

        assertEquals(exact, parsed.candidates("a").map { it.text })
    }

    @Test
    fun prefixSuggestionsAreCappedAtFifty() {
        val text = buildString {
            appendLine("a,精确")
            repeat(60) { index ->
                val first = ('a'.code + index / 26).toChar()
                val second = ('a'.code + index % 26).toChar()
                appendLine("a$first$second,候选$index")
            }
        }
        val candidates = DictionaryParser.parse(text).candidates("a")

        assertEquals(ParsedDictionary.PREFIX_RESULT_LIMIT, candidates.size)
        assertEquals(WubiCandidate("精确", null, consumed = 1), candidates.first())
        assertEquals(candidates.size, candidates.map { it.text }.distinct().size)
    }
}
