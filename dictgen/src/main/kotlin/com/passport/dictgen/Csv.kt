package com.passport.dictgen

/** RFC 4180 style CSV: quoted fields, doubled quotes, line breaks inside quotes, LF or CRLF rows. */
object Csv {
    fun parse(text: String): List<List<String>> {
        val s = text.removePrefix("﻿")
        val rows = ArrayList<List<String>>()
        var row = ArrayList<String>()
        val field = StringBuilder()
        var i = 0
        var quoted = false
        var fieldStarted = false
        fun endField() { row.add(field.toString()); field.setLength(0); fieldStarted = false }
        fun endRow() { endField(); rows.add(row); row = ArrayList() }
        while (i < s.length) {
            val c = s[i]
            if (quoted) {
                if (c == '"') {
                    if (i + 1 < s.length && s[i + 1] == '"') { field.append('"'); i++ } else quoted = false
                } else {
                    field.append(c)
                }
            } else when {
                c == '"' && !fieldStarted -> { quoted = true; fieldStarted = true }
                c == ',' -> endField()
                c == '\n' -> endRow()
                c == '\r' && i + 1 < s.length && s[i + 1] == '\n' -> { endRow(); i++ }
                else -> { field.append(c); fieldStarted = true }
            }
            i++
        }
        if (fieldStarted || field.isNotEmpty() || row.isNotEmpty()) endRow()
        return rows
    }
}
