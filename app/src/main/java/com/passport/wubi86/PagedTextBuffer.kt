package com.passport.wubi86

import kotlin.math.max

class PagedTextBuffer(text: String, private val pageSize: Int = 250) {
    private val lines = if (text.isEmpty()) mutableListOf()
    else text.replace("\r\n", "\n").replace('\r', '\n').split('\n').toMutableList()

    val pageCount: Int get() = max(1, (lines.size + pageSize - 1) / pageSize)

    fun page(index: Int): String {
        require(index in 0 until pageCount)
        val start = index * pageSize
        val end = minOf(start + pageSize, lines.size)
        return if (start >= end) "" else lines.subList(start, end).joinToString("\n")
    }

    fun replacePage(index: Int, pageText: String) {
        require(index in 0 until pageCount)
        val start = index * pageSize
        val end = minOf(start + pageSize, lines.size)
        if (start < end) lines.subList(start, end).clear()
        val replacement = if (pageText.isEmpty()) emptyList()
        else pageText.replace("\r\n", "\n").replace('\r', '\n').split('\n')
        lines.addAll(start.coerceAtMost(lines.size), replacement)
    }

    fun text(): String = lines.joinToString("\n")
}
