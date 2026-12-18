package com.passport.wubi86

class CandidatePager {
    data class Page(val items: List<WubiCandidate>)

    var pages: List<Page> = listOf(Page(emptyList()))
        private set
    var pageIndex: Int = 0
        private set

    val currentItems: List<WubiCandidate> get() = pages.getOrNull(pageIndex)?.items.orEmpty()
    val currentFirst: String? get() = currentItems.firstOrNull()?.text

    /**
     * Index, in the list given to [repaginate], of the item at [position] (from 0) on the
     * visible page, or null if the page has no such item.
     */
    fun indexOnPage(position: Int): Int? {
        if (position !in currentItems.indices) return null
        return pages.take(pageIndex).sumOf { it.items.size } + position
    }
    val canPrevious: Boolean get() = pageIndex > 0
    val canNext: Boolean get() = pageIndex < pages.lastIndex

    fun repaginate(
        items: List<WubiCandidate>,
        availableWidthPx: Int,
        measureCandidateWidthPx: (WubiCandidate) -> Int,
    ) {
        pageIndex = 0
        if (items.isEmpty()) {
            pages = listOf(Page(emptyList()))
            return
        }
        val limit = availableWidthPx.coerceAtLeast(1)
        val built = mutableListOf<Page>()
        var current = mutableListOf<WubiCandidate>()
        var used = 0
        items.forEach { candidate ->
            val width = measureCandidateWidthPx(candidate).coerceIn(1, limit)
            if (current.isNotEmpty() && width > limit - used) {
                built += Page(current)
                current = mutableListOf()
                used = 0
            }
            current += candidate
            used += width
        }
        if (current.isNotEmpty()) built += Page(current)
        pages = built.ifEmpty { listOf(Page(emptyList())) }
    }

    fun next(): Boolean {
        if (!canNext) return false
        pageIndex += 1
        return true
    }

    /** Goes to the next page, or back to the first one from the last. */
    fun nextOrFirst() {
        pageIndex = if (canNext) pageIndex + 1 else 0
    }

    /** Goes to the previous page, or on to the last one from the first. */
    fun previousOrLast() {
        pageIndex = if (canPrevious) pageIndex - 1 else pages.lastIndex
    }

    fun previous(): Boolean {
        if (!canPrevious) return false
        pageIndex -= 1
        return true
    }
}
