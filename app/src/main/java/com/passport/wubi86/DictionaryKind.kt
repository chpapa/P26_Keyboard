package com.passport.wubi86

import java.text.Normalizer

enum class DictionaryKind(val file: String, val asset: String, val title: Int, val format: Int) {
    WUBI("active_dictionary.txt", "Minimal.txt", R.string.dict_wubi, R.string.dict_wubi_format),
    ENGLISH("english_words.txt", "EnglishWords.txt", R.string.dict_english, R.string.dict_english_format),
    NEXT_WORD("english_next_words.txt", "EnglishNextWords.txt", R.string.dict_next, R.string.dict_next_format),
    JAPANESE("japanese.txt", "Japanese.txt", R.string.dict_ja, R.string.dict_ja_format),
    KOREAN("korean.txt", "Korean.txt", R.string.dict_ko, R.string.dict_ko_format);

    fun parse(text: String): ParsedDictionary = when (this) {
        WUBI -> DictionaryParser.parse(text)
        else -> parseLanguageDictionary(text)
    }

    private fun parseLanguageDictionary(text: String): ParsedDictionary {
        val source = Normalizer.normalize(text.removePrefix("\uFEFF"), Normalizer.Form.NFC)
        val words = linkedMapOf<String, MutableList<String>>()
        source.lineSequence().forEachIndexed { index, raw ->
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith('#')) return@forEachIndexed
            val parts = when (this) {
                ENGLISH -> listOf(line)
                NEXT_WORD -> line.split('\t').map(String::trim)
                else -> line.split(',').map(String::trim)
            }
            val code = parts.first()
            val candidates = if (this == ENGLISH) parts else parts.drop(1)
            val validCode = when (this) {
                ENGLISH, NEXT_WORD -> englishWord.matches(code)
                JAPANESE -> code.all { it in '\u3041'..'\u3096' || it == 'ー' }
                KOREAN -> code.all { it in '\uAC00'..'\uD7A3' || it in '\u3131'..'\u3163' }
                WUBI -> false
            }
            if (code.isEmpty() || !validCode || candidates.isEmpty() || candidates.any(String::isEmpty) ||
                (this == NEXT_WORD && candidates.any { !englishWord.matches(it) })) {
                throw DictionaryFormatException("Line ${index + 1}: invalid ${asset.substringBefore('.')} entry")
            }
            words.getOrPut(code) { mutableListOf() }.addAll(candidates)
        }
        val entries = linkedMapOf<String, List<String>>()
        words.forEach { (code, candidates) -> entries[code] = candidates.distinct() }
        return ParsedDictionary(entries, source)
    }

    private companion object {
        val englishWord = Regex("[a-z]+(?:'[a-z]+)*")
    }
}
