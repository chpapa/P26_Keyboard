package com.passport.wubi86

import org.junit.Assert.assertEquals
import org.junit.Test

class PagedTextBufferTest {
    @Test
    fun pagesAndReassemblesLargeText() {
        val source = (1..7).joinToString("\n") { "line$it" }
        val pages = PagedTextBuffer(source, pageSize = 3)
        assertEquals(3, pages.pageCount)
        assertEquals("line1\nline2\nline3", pages.page(0))
        assertEquals("line7", pages.page(2))
        assertEquals(source, pages.text())
    }

    @Test
    fun replacingPageCanChangeLineCount() {
        val pages = PagedTextBuffer("a\nb\nc\nd", pageSize = 2)
        pages.replacePage(0, "x\ny\nz")
        assertEquals("x\ny\nz\nc\nd", pages.text())
        assertEquals(3, pages.pageCount)
    }
}
