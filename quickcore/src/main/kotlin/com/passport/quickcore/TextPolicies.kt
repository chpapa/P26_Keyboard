package com.passport.quickcore

/** Optional text conveniences of the 速成 profile. Pure functions: the caller decides when they apply. */
object TextPolicies {
    private const val ASCII_PUNCTUATION = ",.?!:;()"
    private const val FULL_WIDTH_PUNCTUATION = "，。？！：；（）"
    private const val CLOSERS = "\"'”’)]」』）"

    /**
     * True when text typed after [before] begins a sentence: at the start of the text, on a new
     * line, after `. ! ?` and a space, or straight after `。！？`.
     */
    fun startsSentence(before: CharSequence): Boolean {
        val trimmed = before.trimEnd(' ', '\t', '\r')
        if (trimmed.isEmpty() || trimmed.endsWith('\n')) return true
        val last = trimmed.trimEnd { it in CLOSERS }.lastOrNull() ?: return false
        if (last in "。！？") return true
        return trimmed.length < before.length && last in ".!?"
    }

    /** [token] with a capital first letter, if it is all lower-case letters and starts a sentence. */
    fun capitalise(token: String, before: CharSequence?): String {
        if (before == null || token.isEmpty() || !token.all { it in 'a'..'z' || it == '\'' }) return token
        if (token[0] !in 'a'..'z' || !startsSentence(before)) return token
        return token[0].uppercaseChar() + token.substring(1)
    }

    /** True when a space belongs between [left] and [right]: a Han character beside a Latin letter or digit. */
    fun needsSpaceBetween(left: Int?, right: Int?): Boolean {
        if (left == null || right == null) return false
        return isHan(left) && isLatinOrDigit(right) || isLatinOrDigit(left) && isHan(right)
    }

    /** [text] with a leading space when [before] ends in a character that needs one before it. */
    fun spaced(text: String, before: CharSequence?): String {
        if (text.isEmpty() || before.isNullOrEmpty()) return text
        val left = Character.codePointBefore(before, before.length)
        return if (needsSpaceBetween(left, text.codePointAt(0))) " $text" else text
    }

    /** The texts of [parts] joined, with a space wherever Chinese meets a Latin letter or digit. */
    fun joinSpaced(parts: List<String>): String {
        val result = StringBuilder()
        for (part in parts) {
            if (part.isEmpty()) continue
            if (result.isNotEmpty() &&
                needsSpaceBetween(Character.codePointBefore(result, result.length), part.codePointAt(0))) {
                result.append(' ')
            }
            result.append(part)
        }
        return result.toString()
    }

    /**
     * The full-width form of [output] when it is exactly one of `, . ? ! : ; ( )` and [before]
     * ends in a Han character or full-width punctuation; otherwise [output] unchanged.
     */
    fun fullWidth(output: String, before: CharSequence?): String {
        if (output.length != 1 || before.isNullOrEmpty()) return output
        val index = ASCII_PUNCTUATION.indexOf(output[0])
        if (index < 0) return output
        val left = Character.codePointBefore(before, before.length)
        return if (isHan(left) || isFullWidthPunctuation(left)) FULL_WIDTH_PUNCTUATION[index].toString() else output
    }

    fun isHan(codePoint: Int): Boolean =
        codePoint in 0x3400..0x4DBF || codePoint in 0x4E00..0x9FFF || codePoint in 0xF900..0xFAFF ||
            codePoint in 0x20000..0x323AF

    private fun isLatinOrDigit(codePoint: Int): Boolean =
        codePoint in 'a'.code..'z'.code || codePoint in 'A'.code..'Z'.code || codePoint in '0'.code..'9'.code

    private fun isFullWidthPunctuation(codePoint: Int): Boolean =
        codePoint in 0x3000..0x303F || codePoint in 0xFF00..0xFF65
}
