package com.passport.wubi86

import android.content.Context
import android.content.res.Configuration
import java.util.Locale

enum class InputProfile(
    val tag: String,
    val nativeName: String,
    val mainMode: WubiEngine.Mode,
    val dictionaries: List<DictionaryKind>,
) {
    CHINESE("zh-CN", "简体中文", WubiEngine.Mode.WUBI,
        listOf(DictionaryKind.WUBI, DictionaryKind.ENGLISH, DictionaryKind.NEXT_WORD)),
    ENGLISH("en", "English", WubiEngine.Mode.ENGLISH,
        listOf(DictionaryKind.ENGLISH, DictionaryKind.NEXT_WORD)),
    JAPANESE("ja", "日本語", WubiEngine.Mode.JAPANESE,
        listOf(DictionaryKind.JAPANESE, DictionaryKind.ENGLISH, DictionaryKind.NEXT_WORD)),
    KOREAN("ko", "한국어", WubiEngine.Mode.KOREAN,
        listOf(DictionaryKind.KOREAN, DictionaryKind.ENGLISH, DictionaryKind.NEXT_WORD)),
    CHINESE_HK("zh-HK", "繁體中文（香港）", WubiEngine.Mode.QUICK,
        listOf(DictionaryKind.ENGLISH, DictionaryKind.NEXT_WORD));

    fun localized(context: Context): Context {
        val config = Configuration(context.resources.configuration)
        config.setLocale(Locale.forLanguageTag(tag))
        return context.createConfigurationContext(config)
    }

    fun nextMode(mode: WubiEngine.Mode) =
        if (mode == WubiEngine.Mode.ENGLISH) mainMode else WubiEngine.Mode.ENGLISH
}
