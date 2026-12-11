package com.passport.dictgen

/**
 * A small JSON reader (objects, arrays, strings, numbers, true/false/null), enough for the HKSCS-2016
 * file. Objects become [Map], arrays [List], numbers [Double] or [Long].
 */
class MiniJson private constructor(private val s: String) {
    private var i = 0

    private fun fail(message: String): Nothing = throw IllegalArgumentException("JSON: $message at offset $i")

    private fun skipSpace() {
        while (i < s.length && (s[i] == ' ' || s[i] == '\n' || s[i] == '\r' || s[i] == '\t')) i++
    }

    private fun value(): Any? {
        skipSpace()
        if (i >= s.length) fail("unexpected end")
        return when (val c = s[i]) {
            '{' -> obj()
            '[' -> array()
            '"' -> string()
            't' -> literal("true", true)
            'f' -> literal("false", false)
            'n' -> literal("null", null)
            else -> if (c == '-' || c in '0'..'9') number() else fail("unexpected '$c'")
        }
    }

    private fun literal(word: String, value: Any?): Any? {
        if (!s.startsWith(word, i)) fail("bad literal")
        i += word.length
        return value
    }

    private fun number(): Any {
        val start = i
        while (i < s.length && (s[i] in '0'..'9' || s[i] in "+-.eE")) i++
        val text = s.substring(start, i)
        return text.toLongOrNull() ?: text.toDoubleOrNull() ?: fail("bad number '$text'")
    }

    private fun string(): String {
        i++ // opening quote
        val sb = StringBuilder()
        while (true) {
            if (i >= s.length) fail("unterminated string")
            val c = s[i++]
            when (c) {
                '"' -> return sb.toString()
                '\\' -> {
                    if (i >= s.length) fail("unterminated escape")
                    when (val e = s[i++]) {
                        '"', '\\', '/' -> sb.append(e)
                        'b' -> sb.append('\b')
                        'f' -> sb.append('\u000C')
                        'n' -> sb.append('\n')
                        'r' -> sb.append('\r')
                        't' -> sb.append('\t')
                        'u' -> {
                            if (i + 4 > s.length) fail("short \\u escape")
                            sb.append(s.substring(i, i + 4).toIntOrNull(16)?.toChar() ?: fail("bad \\u escape"))
                            i += 4
                        }
                        else -> fail("bad escape '\\$e'")
                    }
                }
                else -> sb.append(c)
            }
        }
    }

    private fun array(): List<Any?> {
        i++
        val out = ArrayList<Any?>()
        skipSpace()
        if (i < s.length && s[i] == ']') { i++; return out }
        while (true) {
            out.add(value())
            skipSpace()
            if (i >= s.length) fail("unterminated array")
            when (s[i++]) {
                ',' -> {}
                ']' -> return out
                else -> fail("expected ',' or ']'")
            }
        }
    }

    private fun obj(): Map<String, Any?> {
        i++
        val out = LinkedHashMap<String, Any?>()
        skipSpace()
        if (i < s.length && s[i] == '}') { i++; return out }
        while (true) {
            skipSpace()
            if (i >= s.length || s[i] != '"') fail("expected a key")
            val key = string()
            skipSpace()
            if (i >= s.length || s[i] != ':') fail("expected ':'")
            i++
            out[key] = value()
            skipSpace()
            if (i >= s.length) fail("unterminated object")
            when (s[i++]) {
                ',' -> {}
                '}' -> return out
                else -> fail("expected ',' or '}'")
            }
        }
    }

    companion object {
        fun parse(text: String): Any? {
            val p = MiniJson(text.removePrefix("﻿"))
            val v = p.value()
            p.skipSpace()
            if (p.i != p.s.length) p.fail("trailing data")
            return v
        }
    }
}
