package com.passport.wubi86

import java.util.Locale

class EnglishDictionary(wordsInFrequencyOrder: Sequence<String>) {
    private val rank = wordsInFrequencyOrder.distinct().withIndex().associate { (index, word) -> word to index }
    private val byPrefix = rank.keys.groupBy { it.take(2) }

    fun suggest(typed: String): List<String> {
        if (typed.length !in 2..EnglishWord.MAX_LENGTH) return emptyList()
        val input = typed.replace('’', '\'').lowercase(Locale.ROOT)
        val completions = byPrefix[input.take(2)].orEmpty().asSequence()
            .filter { it != input && it.startsWith(input) }
            .take(MAX_CANDIDATES)
            .toList()
        val suggestions = if (input in rank || completions.size >= 3 || input.length !in 3..18) {
            completions
        } else {
            val swaps = adjacentSwaps(input)
            val corrections = oneEditCorrections(input).filterNot(swaps::contains).take(3)
            (swaps.take(1) + completions + swaps.drop(1).take(1) + corrections).take(MAX_CANDIDATES)
        }
        return matchCase(typed, suggestions)
    }

    fun autoCorrection(typed: String): String? {
        if (typed.length !in 3..18 || typed.drop(1).any(Char::isUpperCase)) return null
        val input = typed.replace('’', '\'').lowercase(Locale.ROOT)
        if (input in rank) return null

        val swapped = adjacentSwaps(input).singleOrNull { rank.getValue(it) < AUTO_CORRECTION_RANK_LIMIT }
        val correction = swapped ?: if (byPrefix[input.take(2)].orEmpty().none { it.startsWith(input) }) {
            oneEditCorrections(input).singleOrNull { rank.getValue(it) < AUTO_CORRECTION_RANK_LIMIT }
        } else null
        if (correction == null) return null
        return matchCase(typed, listOf(correction)).singleOrNull()
    }

    private fun adjacentSwaps(input: String): List<String> =
        (0 until input.lastIndex).mapNotNull { index ->
            if (input[index] == input[index + 1]) return@mapNotNull null
            val swapped = input.take(index) + input[index + 1] + input[index] + input.drop(index + 2)
            swapped.takeIf(rank::containsKey)
        }.distinct().sortedBy(rank::getValue)

    private fun matchCase(typed: String, suggestions: List<String>): List<String> {
        val upper = typed.filter(Char::isLetter).all(Char::isUpperCase)
        val title = typed.first().isUpperCase() && typed.drop(1).none(Char::isUpperCase)
        if (!upper && !title && typed.any(Char::isUpperCase)) return emptyList()
        return suggestions.map { word ->
            val cased = when {
                upper -> word.uppercase(Locale.ROOT)
                title -> word.replaceFirstChar(Char::uppercaseChar)
                else -> word
            }
            if ('’' in typed) cased.replace('\'', '’') else cased
        }
    }

    private fun oneEditCorrections(input: String): List<String> {
        val matches = mutableSetOf<String>()
        fun addKnown(word: String) {
            if (word.length >= 2 && word != input && word in rank) matches.add(word)
        }
        for (index in 0..input.length) {
            val prefix = input.take(index)
            val suffix = input.drop(index)
            if (suffix.isNotEmpty()) addKnown(prefix + suffix.drop(1))
            for (character in EDIT_CHARACTERS) {
                addKnown(prefix + character + suffix)
                if (suffix.isNotEmpty() && character != suffix.first()) {
                    addKnown(prefix + character + suffix.drop(1))
                }
            }
        }
        return matches.sortedBy(rank::getValue)
    }

    companion object {
        private const val MAX_CANDIDATES = 6
        private const val AUTO_CORRECTION_RANK_LIMIT = 10_000
        private const val EDIT_CHARACTERS = "abcdefghijklmnopqrstuvwxyz'"
    }
}

data class EnglishWord(val text: String, val endOffset: Int?, val atTextEnd: Boolean) {
    companion object {
        const val MAX_LENGTH = 24
        const val READ_LENGTH = MAX_LENGTH + 1
        private val pattern = Regex("[A-Za-z][A-Za-z'’]*")

        fun atCursor(
            before: CharSequence, after: Char?, endOffset: Int?, minimumLength: Int = 2,
        ): EnglishWord? {
            if (after != null && isWordCharacter(after)) return null
            val start = before.indexOfLast { !isWordCharacter(it) } + 1
            if (start == 0 && before.length >= READ_LENGTH) return null
            val typed = before.subSequence(start, before.length).trimStart('\'', '’').toString()
            if (typed.length !in minimumLength..MAX_LENGTH || !pattern.matches(typed)) return null
            return EnglishWord(typed, endOffset, atTextEnd = after == null)
        }

        private fun isWordCharacter(value: Char) =
            value.isLowerCase() || value.isUpperCase() || value.isTitleCase() || value.isDigit() ||
                value == '\'' || value == '’' || value == '_'
    }
}

data class EnglishCursor(val before: String, val after: Char?, val endOffset: Int?) {
    val word: EnglishWord? get() = EnglishWord.atCursor(before, after, endOffset)

    fun previousWord(): String? {
        if (after != null || !before.endsWith(' ')) return null
        return EnglishWord.atCursor(before.trimEnd(' '), null, null, minimumLength = 1)
            ?.text?.replace('’', '\'')?.lowercase(Locale.ROOT)
    }

    fun startsSentence(): Boolean {
        val trimmed = before.trimEnd(' ', '\t', '\r')
        if (trimmed.isEmpty() || trimmed.endsWith('\n')) return true
        if (trimmed.length == before.length) return false
        return trimmed.trimEnd('"', '\'', '”', '’', ')', ']').lastOrNull() in listOf('.', '!', '?')
    }

    fun canStartQuickPeriod(): Boolean = after == null && before.lastOrNull()?.isLetterOrDigit() == true

}
