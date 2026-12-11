package com.passport.quickcore

/** The Cangjie generation a Quick (速成) code is reduced from. */
enum class QuickVariant(val id: String, val headerFlag: Int, val phraseFlag: Int) {
    CJ3("cj3", QuickFormat.FLAG_CJ3, QuickFormat.PHRASE_FLAG_CJ3),
    CJ5("cj5", QuickFormat.FLAG_CJ5, QuickFormat.PHRASE_FLAG_CJ5);

    companion object {
        fun fromId(id: String?): QuickVariant? = values().firstOrNull { it.id == id }
    }
}
