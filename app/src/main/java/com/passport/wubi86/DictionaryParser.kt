package com.passport.wubi86

import com.passport.quickcore.Candidate

/** Transition name for [Candidate] in the Wubi, English, Japanese and Korean code. */
typealias WubiCandidate = Candidate

/** A candidate for a whole buffer of [consumed] letters; [nextKey] is shown as its hint. */
fun WubiCandidate(text: String, nextKey: Char?, consumed: Int = 0): Candidate =
    Candidate(text, consumed, hint = nextKey)

val Candidate.nextKey: Char? get() = hint

data class ParsedDictionary(
    val entries: LinkedHashMap<String, List<String>>,
    val sourceText: String,
) {
    fun candidates(code: String): List<WubiCandidate> {
        if (code.isEmpty()) return emptyList()
        val result = mutableListOf<WubiCandidate>()
        val seen = mutableSetOf<String>()

        entries[code].orEmpty().forEach { text ->
            if (seen.add(text)) result += WubiCandidate(text, null, code.length)
        }

        if (result.size >= PREFIX_RESULT_LIMIT) return result

        entries.asSequence()
            .filter { (candidateCode) -> candidateCode.length > code.length && candidateCode.startsWith(code) }
            .sortedBy { (candidateCode) -> candidateCode.length }
            .forEach { (candidateCode, values) ->
                values.forEach { text ->
                    if (seen.add(text)) {
                        result += WubiCandidate(text, candidateCode[code.length], code.length)
                        if (result.size >= PREFIX_RESULT_LIMIT) return result
                    }
                }
            }
        return result
    }

    companion object {
        const val PREFIX_RESULT_LIMIT = 20
    }
}

class DictionaryFormatException(message: String) : IllegalArgumentException(message)

object DictionaryParser {
    private val codePattern = Regex("[a-z]+")

    fun parse(text: String): ParsedDictionary {
        val normalized = text.removePrefix("\uFEFF")
        val mutable = LinkedHashMap<String, MutableList<String>>()

        normalized.lineSequence().forEachIndexed { index, rawLine ->
            val line = rawLine.removeSuffix("\r")
            if (line.isBlank() || line.startsWith("#")) return@forEachIndexed

            val delimiter = line.indexOf(',')
            if (delimiter <= 0) fail(index, "缺少编码或分隔逗号")
            val code = line.substring(0, delimiter)
            if (!codePattern.matches(code)) fail(index, "编码只能包含小写 a-z：$code")

            val payload = line.substring(delimiter + 1)
            val candidates = if (payload == ",") listOf(",") else payload.split(',')
            if (candidates.isEmpty() || candidates.any { it.isEmpty() }) {
                fail(index, "候选不能为空（ASCII 逗号请写成 编码,,）")
            }
            mutable.getOrPut(code) { mutableListOf() }.addAll(candidates)
        }

        val immutable = LinkedHashMap<String, List<String>>(mutable.size)
        mutable.forEach { (code, candidates) -> immutable[code] = candidates.toList() }
        return ParsedDictionary(immutable, normalized)
    }

    private fun fail(zeroBasedLine: Int, reason: String): Nothing {
        throw DictionaryFormatException("第 ${zeroBasedLine + 1} 行：$reason")
    }
}
