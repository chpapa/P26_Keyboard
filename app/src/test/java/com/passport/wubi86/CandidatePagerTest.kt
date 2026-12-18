package com.passport.wubi86

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CandidatePagerTest {
    @Test
    fun allCandidatesAreSplitAcrossWidthBasedPages() {
        val candidates = (1..9).map { WubiCandidate(it.toString(), null) }
        val pager = CandidatePager()

        pager.repaginate(candidates, availableWidthPx = 45) { 20 }

        assertEquals(5, pager.pages.size)
        assertEquals(listOf("1", "2"), pager.currentItems.map { it.text })
        assertFalse(pager.canPrevious)
        assertTrue(pager.canNext)

        assertTrue(pager.next())
        assertEquals(listOf("3", "4"), pager.currentItems.map { it.text })
        assertTrue(pager.canPrevious)

        repeat(3) { assertTrue(pager.next()) }
        assertEquals(listOf("9"), pager.currentItems.map { it.text })
        assertFalse(pager.canNext)
        assertFalse(pager.next())
    }

    @Test
    fun narrowSymbolsFillTheAvailableWidthWithoutReorderingWideItems() {
        val symbols = "αβγδεθμλπζηικ".map { WubiCandidate(it.toString(), null) }
        val wide = WubiCandidate("数学符号", 'a')
        val candidates = symbols + listOf(wide, WubiCandidate("φ", null))
        val pager = CandidatePager()

        pager.repaginate(candidates, availableWidthPx = 130) { if (it == wide) 58 else 10 }

        assertEquals(symbols, pager.currentItems)
        assertTrue(pager.next())
        assertEquals(candidates.drop(symbols.size), pager.currentItems)
        assertFalse(pager.canNext)
    }

    @Test
    fun oversizedCandidateGetsItsOwnPageWithoutDroppingFollowingItems() {
        val wide = WubiCandidate("很长的词库候选", null)
        val narrow = WubiCandidate("α", null)
        val pager = CandidatePager()
        pager.repaginate(listOf(wide, narrow), availableWidthPx = 50) { if (it == wide) 100 else 9 }
        assertEquals(listOf(wide), pager.currentItems)
        assertTrue(pager.next())
        assertEquals(listOf(narrow), pager.currentItems)
    }

    @Test
    fun repaginationResetsToFirstPage() {
        val pager = CandidatePager()
        val candidates = (1..4).map { WubiCandidate(it.toString(), null) }
        pager.repaginate(candidates, availableWidthPx = 25) { 20 }
        pager.next()

        pager.repaginate(candidates.take(2), availableWidthPx = 100) { 20 }

        assertEquals(0, pager.pageIndex)
        assertEquals(1, pager.pages.size)
        assertEquals(listOf("1", "2"), pager.currentItems.map { it.text })
    }

    @Test
    fun indexOnPageCountsFromTheStartOfTheWholeList() {
        val pager = CandidatePager()
        pager.repaginate((1..5).map { WubiCandidate(it.toString(), null) }, availableWidthPx = 45) { 20 }

        assertEquals(0, pager.indexOnPage(0))
        assertEquals(1, pager.indexOnPage(1))
        assertEquals(null, pager.indexOnPage(2))

        repeat(2) { pager.next() }
        assertEquals(listOf("5"), pager.currentItems.map { it.text })
        assertEquals(4, pager.indexOnPage(0))
        assertEquals(null, pager.indexOnPage(1))
        assertEquals(null, pager.indexOnPage(-1))
    }

    @Test
    fun nextOrFirstAndPreviousOrLastWrapBothWays() {
        val pager = CandidatePager()
        pager.repaginate((1..5).map { WubiCandidate(it.toString(), null) }, availableWidthPx = 45) { 20 }
        assertEquals(3, pager.pages.size)

        pager.previousOrLast()
        assertEquals(listOf("5"), pager.currentItems.map { it.text })
        pager.previousOrLast()
        assertEquals(listOf("3", "4"), pager.currentItems.map { it.text })
        pager.nextOrFirst()
        pager.nextOrFirst()
        assertEquals(listOf("1", "2"), pager.currentItems.map { it.text })
    }

    @Test
    fun previousOrLastStaysOnASinglePage() {
        val pager = CandidatePager()
        pager.repaginate(listOf(WubiCandidate("1", null)), availableWidthPx = 45) { 20 }
        pager.previousOrLast()
        assertEquals(0, pager.pageIndex)
        pager.repaginate(emptyList(), availableWidthPx = 45) { 20 }
        pager.previousOrLast()
        assertEquals(0, pager.pageIndex)
    }
}
