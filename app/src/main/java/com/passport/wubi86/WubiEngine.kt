package com.passport.wubi86

class WubiEngine(
    private val lookup: (String) -> List<WubiCandidate>,
    private val languageLookup: (Mode, String) -> List<String>,
) {
    constructor(lookup: (String) -> List<WubiCandidate>) : this(lookup, { _, _ -> emptyList() })

    enum class Mode(val label: String) {
        WUBI("五"), ENGLISH("EN"), JAPANESE("あ"), KOREAN("한"),

        /** Hong Kong 速成. Only a label and a toggle target here: [QuickBehavior] has the rules. */
        QUICK("速");

        val isPhonetic: Boolean get() = this == JAPANESE || this == KOREAN
    }

    data class State(
        val mode: Mode,
        val buffer: String,
        val candidates: List<WubiCandidate>,
    )

    var mode: Mode = Mode.WUBI
        private set
    var buffer: String = ""
        private set
    var candidates: List<WubiCandidate> = emptyList()
        private set

    fun state() = State(mode, reading(finalize = false), candidates)

    fun lowerLetter(char: Char): String? = letter(char, uppercase = false)

    fun letter(char: Char, uppercase: Boolean): String? {
        if (mode == Mode.ENGLISH) return (if (uppercase) char.uppercaseChar() else char.lowercaseChar()).toString()
        buffer += if (mode == Mode.KOREAN && uppercase) char.uppercaseChar() else char.lowercaseChar()
        refreshCandidates()
        return null
    }

    fun rawBufferAndClear(): String? {
        if (buffer.isEmpty()) return null
        return reading(finalize = true).also { clearComposition() }
    }

    fun finishBuffer(visiblePageFirst: String?): String? {
        if (mode.isPhonetic) return rawBufferAndClear()
        if (buffer.isEmpty()) return null
        val result = visiblePageFirst ?: buffer
        clearComposition()
        return result
    }

    fun space(visiblePageFirst: String?): String? {
        if (buffer.isEmpty()) return " "
        if (mode == Mode.KOREAN) return reading(finalize = true).plus(" ").also { clearComposition() }
        if (mode == Mode.JAPANESE) {
            return (visiblePageFirst ?: reading(finalize = true)).also { clearComposition() }
        }
        if (visiblePageFirst == null) return null
        clearComposition()
        return visiblePageFirst
    }

    fun backspaceComposition(): Boolean {
        if (buffer.isEmpty()) return false
        buffer = buffer.dropLast(1)
        refreshCandidates()
        return true
    }

    fun toggleMode() = setMode(if (mode == Mode.WUBI) Mode.ENGLISH else Mode.WUBI)

    fun setMode(next: Mode) {
        if (mode == next) return
        clearComposition()
        mode = next
    }

    fun clearComposition() {
        buffer = ""
        candidates = emptyList()
    }

    fun reloadCandidates() = refreshCandidates()

    private fun reading(finalize: Boolean): String = when (mode) {
        Mode.JAPANESE -> Romaji.hiragana(buffer, finalize)
        Mode.KOREAN -> Hangul.compose(buffer)
        else -> buffer
    }

    private fun refreshCandidates() {
        if (buffer.isEmpty()) {
            candidates = emptyList()
            return
        }
        candidates = when (mode) {
            Mode.WUBI -> lookup(buffer)
            Mode.ENGLISH, Mode.QUICK -> emptyList()
            Mode.JAPANESE -> {
                val kana = reading(finalize = true)
                (languageLookup(mode, kana) + kana + Romaji.katakana(kana))
                    .distinct().map { WubiCandidate(it, null, buffer.length) }
            }
            Mode.KOREAN -> {
                val hangul = reading(finalize = true)
                (listOf(hangul) + languageLookup(mode, hangul)).distinct().map { WubiCandidate(it, null, buffer.length) }
            }
        }
    }
}
