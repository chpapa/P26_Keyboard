package com.passport.wubi86

internal object Romaji {
    private const val VOWELS = "aiueo"
    private val syllables = buildMap {
        fun row(prefix: String, kana: String) {
            for ((i, vowel) in VOWELS.withIndex()) put(prefix + vowel, kana[i].toString())
        }
        row("", "あいうえお")
        row("k", "かきくけこ")
        row("s", "さしすせそ")
        row("t", "たちつてと")
        row("n", "なにぬねの")
        row("h", "はひふへほ")
        row("m", "まみむめも")
        row("r", "らりるれろ")
        row("g", "がぎぐげご")
        row("z", "ざじずぜぞ")
        row("d", "だぢづでど")
        row("b", "ばびぶべぼ")
        row("p", "ぱぴぷぺぽ")
        putAll(mapOf(
            "ya" to "や", "yu" to "ゆ", "yo" to "よ", "wa" to "わ", "wo" to "を",
            "shi" to "し", "chi" to "ち", "tsu" to "つ", "fu" to "ふ", "ji" to "じ",
            "she" to "しぇ", "che" to "ちぇ", "je" to "じぇ", "ye" to "いぇ",
            "fa" to "ふぁ", "fi" to "ふぃ", "fe" to "ふぇ", "fo" to "ふぉ",
            "va" to "ゔぁ", "vi" to "ゔぃ", "vu" to "ゔ", "ve" to "ゔぇ", "vo" to "ゔぉ",
            "ti" to "ち", "tu" to "つ", "xtsu" to "っ", "xtu" to "っ", "ltsu" to "っ", "ltu" to "っ",
        ))
        val blended = mapOf(
            "ky" to "き", "gy" to "ぎ", "sh" to "し", "sy" to "し", "j" to "じ", "jy" to "じ",
            "zy" to "じ", "ch" to "ち", "ty" to "ち", "cy" to "ち", "dy" to "ぢ",
            "ny" to "に", "hy" to "ひ", "by" to "び", "py" to "ぴ", "my" to "み", "ry" to "り",
        )
        for ((prefix, kana) in blended) {
            put(prefix + "a", kana + "ゃ")
            put(prefix + "u", kana + "ゅ")
            put(prefix + "o", kana + "ょ")
        }
        for (prefix in listOf("x", "l")) {
            row(prefix, "ぁぃぅぇぉ")
            put(prefix + "ya", "ゃ")
            put(prefix + "yu", "ゅ")
            put(prefix + "yo", "ょ")
        }
    }

    fun hiragana(keys: String, finalize: Boolean = false): String = buildString {
        var i = 0
        while (i < keys.length) {
            val key = keys[i]
            val next = keys.getOrNull(i + 1)
            if (key == 'n' && next == '\'') {
                append('ん')
                i += 2
            } else if (key == '-') {
                append('ー')
                i++
            } else if (key == 'n' && next == 'n') {
                append('ん')
                i += if (keys.getOrNull(i + 2)?.let { it in VOWELS || it == 'y' } == true) 1 else 2
            } else if (key == 'n' && (next == null && finalize ||
                    next != null && next !in VOWELS && next != 'y')) {
                append('ん')
                i++
            } else if (key == next && key in 'a'..'z' && key !in VOWELS && key != 'n') {
                append('っ')
                i++
            } else {
                val length = (minOf(4, keys.length - i) downTo 1).firstOrNull {
                    keys.substring(i, i + it) in syllables
                } ?: 0
                if (length > 0) append(syllables.getValue(keys.substring(i, i + length))) else append(key)
                i += length.coerceAtLeast(1)
            }
        }
    }

    fun katakana(reading: String) = reading.map { if (it in 'ぁ'..'ゖ') it + 0x60 else it }.joinToString("")
}

internal object Hangul {
    private const val INITIAL = "ㄱㄲㄴㄷㄸㄹㅁㅂㅃㅅㅆㅇㅈㅉㅊㅋㅌㅍㅎ"
    private const val MEDIAL = "ㅏㅐㅑㅒㅓㅔㅕㅖㅗㅘㅙㅚㅛㅜㅝㅞㅟㅠㅡㅢㅣ"
    private const val FINAL = " ㄱㄲㄳㄴㄵㄶㄷㄹㄺㄻㄼㄽㄾㄿㅀㅁㅂㅄㅅㅆㅇㅈㅊㅋㅌㅍㅎ"
    private const val KEYS = "qwertyuiopasdfghjklzxcvbnmREQTWOP"
    private const val JAMO = "ㅂㅈㄷㄱㅅㅛㅕㅑㅐㅔㅁㄴㅇㄹㅎㅗㅓㅏㅣㅋㅌㅊㅍㅠㅜㅡㄲㄸㅃㅆㅉㅒㅖ"
    private val compoundVowels = mapOf(
        "ㅗㅏ" to 'ㅘ', "ㅗㅐ" to 'ㅙ', "ㅗㅣ" to 'ㅚ', "ㅜㅓ" to 'ㅝ',
        "ㅜㅔ" to 'ㅞ', "ㅜㅣ" to 'ㅟ', "ㅡㅣ" to 'ㅢ',
    )
    private val compoundFinals = mapOf(
        "ㄱㅅ" to 'ㄳ', "ㄴㅈ" to 'ㄵ', "ㄴㅎ" to 'ㄶ', "ㄹㄱ" to 'ㄺ',
        "ㄹㅁ" to 'ㄻ', "ㄹㅂ" to 'ㄼ', "ㄹㅅ" to 'ㄽ', "ㄹㅌ" to 'ㄾ',
        "ㄹㅍ" to 'ㄿ', "ㄹㅎ" to 'ㅀ', "ㅂㅅ" to 'ㅄ',
    )
    private val splitFinals = compoundFinals.entries.associate { (parts, jamo) -> jamo to parts }

    fun compose(keys: String): String = buildString {
        var onset: Char? = null
        var vowel: Char? = null
        var tail: Char? = null
        fun flush() {
            val lead = onset
            val middle = vowel
            if (lead != null && middle != null) {
                val end = tail?.let(FINAL::indexOf) ?: 0
                append((0xAC00 + (INITIAL.indexOf(lead) * 21 + MEDIAL.indexOf(middle)) * 28 + end).toChar())
            } else {
                lead?.let(::append)
                middle?.let(::append)
            }
            onset = null
            vowel = null
            tail = null
        }

        for (key in keys) {
            val jamo = JAMO.getOrNull(KEYS.indexOf(key).takeIf { it >= 0 } ?: KEYS.indexOf(key.lowercaseChar()))
            if (jamo == null) {
                flush()
                append(key)
            } else if (jamo in MEDIAL) {
                val previousTail = tail
                val previousVowel = vowel
                if (previousTail != null) {
                    val parts = splitFinals[previousTail]
                    tail = parts?.first()
                    flush()
                    onset = parts?.last() ?: previousTail
                    vowel = jamo
                } else if (previousVowel != null) {
                    val compound = compoundVowels["$previousVowel$jamo"]
                    if (compound == null) flush()
                    vowel = compound ?: jamo
                } else {
                    vowel = jamo
                }
            } else {
                val previousTail = tail
                if (onset != null && vowel != null && previousTail == null && jamo in FINAL) {
                    tail = jamo
                } else {
                    val compound = previousTail?.let { compoundFinals["$it$jamo"] }
                    if (compound != null) tail = compound
                    else {
                        flush()
                        onset = jamo
                    }
                }
            }
        }
        flush()
    }
}
