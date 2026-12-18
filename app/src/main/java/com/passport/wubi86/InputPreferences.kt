package com.passport.wubi86

import android.content.Context
import android.content.SharedPreferences
import android.os.Build

class InputPreferences(context: Context) : SessionPreferences {
    private val preferences = context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)

    override var profile: InputProfile
        get() {
            val saved = preferences.getString(KEY_PROFILE, null)
            return InputProfile.entries.firstOrNull { it.tag == saved } ?: InputProfile.CHINESE
        }
        set(value) = preferences.edit().putString(KEY_PROFILE, value.tag).apply()

    /** Saved the first time it is read, from the phone's model, so the guess never changes later. */
    override var deviceMode: DeviceMode
        get() {
            val saved = preferences.getString(KEY_DEVICE_MODE, null)
            DeviceMode.entries.firstOrNull { it.name == saved }?.let { return it }
            return DeviceMode.suggestFor(Build.MODEL).also { deviceMode = it }
        }
        set(mode) = preferences.edit().putString(KEY_DEVICE_MODE, mode.name).apply()

    var themeMode: ThemeMode
        get() {
            val saved = preferences.getString(KEY_THEME, null)
            return ThemeMode.entries.firstOrNull { it.name == saved } ?: ThemeMode.SYSTEM
        }
        set(mode) = preferences.edit().putString(KEY_THEME, mode.name).apply()

    override var englishSuggestions: Boolean
        get() = preferences.getBoolean(KEY_ENGLISH_SUGGESTIONS, true)
        set(enabled) = preferences.edit().putBoolean(KEY_ENGLISH_SUGGESTIONS, enabled).apply()

    override var englishSpaceAfterCandidate: Boolean
        get() = preferences.getBoolean(KEY_ENGLISH_SPACE_AFTER_CANDIDATE, false)
        set(enabled) = preferences.edit().putBoolean(KEY_ENGLISH_SPACE_AFTER_CANDIDATE, enabled).apply()

    override var englishQuickPeriod: Boolean
        get() = preferences.getBoolean(KEY_ENGLISH_QUICK_PERIOD, false)
        set(enabled) = preferences.edit().putBoolean(KEY_ENGLISH_QUICK_PERIOD, enabled).apply()

    override var englishAutoCapitalize: Boolean
        get() = preferences.getBoolean(KEY_ENGLISH_AUTO_CAPITALIZE, false)
        set(enabled) = preferences.edit().putBoolean(KEY_ENGLISH_AUTO_CAPITALIZE, enabled).apply()

    override var englishNextWord: Boolean
        get() = preferences.getBoolean(KEY_ENGLISH_NEXT_WORD, false)
        set(enabled) = preferences.edit().putBoolean(KEY_ENGLISH_NEXT_WORD, enabled).apply()

    override var englishAutoCorrect: Boolean
        get() = preferences.getBoolean(KEY_ENGLISH_AUTO_CORRECT, false)
        set(enabled) = preferences.edit().putBoolean(KEY_ENGLISH_AUTO_CORRECT, enabled).apply()

    /** Which Cangjie version the 速成 codes follow: [QUICK_VARIANT_CJ3] or [QUICK_VARIANT_CJ5]. */
    var quickVariant: String
        get() = preferences.getString(KEY_QUICK_VARIANT, null)
            .takeIf { it == QUICK_VARIANT_CJ5 } ?: QUICK_VARIANT_CJ3
        set(value) = preferences.edit().putString(KEY_QUICK_VARIANT, value).apply()

    override var quickAutoSpace: Boolean
        get() = preferences.getBoolean(KEY_QUICK_AUTO_SPACE, false)
        set(enabled) = preferences.edit().putBoolean(KEY_QUICK_AUTO_SPACE, enabled).apply()

    override var quickFullwidthPunctuation: Boolean
        get() = preferences.getBoolean(KEY_QUICK_FULLWIDTH_PUNCT, false)
        set(enabled) = preferences.edit().putBoolean(KEY_QUICK_FULLWIDTH_PUNCT, enabled).apply()

    override var quickLearning: Boolean
        get() = preferences.getBoolean(KEY_QUICK_LEARNING, true)
        set(enabled) = preferences.edit().putBoolean(KEY_QUICK_LEARNING, enabled).apply()

    override var surfaceGesture: SurfaceGesture
        get() {
            val saved = preferences.getString(KEY_SURFACE_GESTURE, null)
            return SurfaceGesture.entries.firstOrNull { it.name == saved } ?: SurfaceGesture.REDUCED
        }
        set(value) = preferences.edit().putString(KEY_SURFACE_GESTURE, value.name).apply()

    override var surfaceSensitivity: SurfaceSensitivity
        get() {
            val saved = preferences.getString(KEY_SURFACE_SENSITIVITY, null)
            return SurfaceSensitivity.entries.firstOrNull { it.name == saved } ?: SurfaceSensitivity.HIGHEST
        }
        set(value) = preferences.edit().putString(KEY_SURFACE_SENSITIVITY, value.name).apply()

    /** The recently used emoji, newest first. */
    var emojiRecents: List<String>
        get() = EmojiRecents.decode(preferences.getString(KEY_EMOJI_RECENTS, null))
        set(value) = preferences.edit().putString(KEY_EMOJI_RECENTS, EmojiRecents.encode(value)).apply()

    /** Tells a running keyboard service that the learned data was deleted. */
    fun notifyQuickLearningCleared() =
        preferences.edit().putLong(KEY_QUICK_LEARNING_CLEARED, System.currentTimeMillis()).apply()

    fun registerListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) =
        preferences.registerOnSharedPreferenceChangeListener(listener)

    fun unregisterListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) =
        preferences.unregisterOnSharedPreferenceChangeListener(listener)

    override fun snapshot(): KeyInterpreter.Config = KeyInterpreter.Config(
        ordinaryLongPressMs = intValue(KEY_LETTER_LONG, DEFAULT_LETTER_LONG, LETTER_MIN, LETTER_MAX).toLong(),
        zLongPressMs = intValue(KEY_Z_LONG, DEFAULT_Z_LONG, Z_MIN, Z_MAX).toLong(),
        xFnHoldMs = intValue(KEY_X_HOLD, DEFAULT_X_HOLD, X_MIN, X_MAX).toLong(),
        xLayerEnabled = preferences.getBoolean(KEY_X_ENABLED, true),
    )

    fun setLetterLongPressMs(value: Int) = putInt(KEY_LETTER_LONG, value.coerceIn(LETTER_MIN, LETTER_MAX))
    fun setZLongPressMs(value: Int) = putInt(KEY_Z_LONG, value.coerceIn(Z_MIN, Z_MAX))
    fun setXFnHoldMs(value: Int) = putInt(KEY_X_HOLD, value.coerceIn(X_MIN, X_MAX))
    fun setXLayerEnabled(enabled: Boolean) = preferences.edit().putBoolean(KEY_X_ENABLED, enabled).apply()

    override fun zCharacters(): Map<Int, String> = FnMap.characters.mapValues { (keyCode, default) ->
        preferences.getString(zCharacterKey(keyCode), null) ?: default
    }

    fun setZCharacter(keyCode: Int, output: String) {
        val default = FnMap.characters.getValue(keyCode)
        require(FnMap.isValidOutput(output))
        preferences.edit().apply {
            if (output == default) remove(zCharacterKey(keyCode))
            else putString(zCharacterKey(keyCode), output)
        }.apply()
    }

    fun resetZCharacters() {
        preferences.edit().apply {
            FnMap.characters.keys.forEach { remove(zCharacterKey(it)) }
        }.apply()
    }

    private fun zCharacterKey(keyCode: Int) = "z_character_${FnMap.keyLabel(keyCode)}"

    fun reset() {
        preferences.edit()
            .remove(KEY_LETTER_LONG)
            .remove(KEY_Z_LONG)
            .remove(KEY_X_HOLD)
            .remove(KEY_X_ENABLED)
            .remove(KEY_SURFACE_SENSITIVITY)
            .apply()
    }

    private fun intValue(key: String, default: Int, minimum: Int, maximum: Int): Int =
        preferences.getInt(key, default).coerceIn(minimum, maximum)

    private fun putInt(key: String, value: Int) = preferences.edit().putInt(key, value).apply()

    companion object {
        const val DEFAULT_LETTER_LONG = 450
        const val DEFAULT_Z_LONG = 1_000
        const val DEFAULT_X_HOLD = 250

        const val LETTER_MIN = 300
        const val LETTER_MAX = 800
        const val Z_MIN = 600
        const val Z_MAX = 2_000
        const val X_MIN = 150
        const val X_MAX = 500
        const val KEY_PROFILE = "input_profile"
        const val KEY_THEME = "theme"
        const val KEY_DEVICE_MODE = "device_mode"
        private const val KEY_ENGLISH_QUICK_PERIOD = "english_quick_period"
        private const val KEY_ENGLISH_AUTO_CAPITALIZE = "english_auto_capitalize"
        const val KEY_ENGLISH_NEXT_WORD = "english_next_word"
        private const val KEY_ENGLISH_AUTO_CORRECT = "english_auto_correct"
        const val KEY_ENGLISH_SUGGESTIONS = "english_suggestions"
        private const val KEY_ENGLISH_SPACE_AFTER_CANDIDATE = "english_space_after_candidate"

        const val KEY_QUICK_VARIANT = "quick_variant"
        const val KEY_QUICK_LEARNING = "quick_learning"
        const val KEY_QUICK_LEARNING_CLEARED = "quick_learning_cleared"
        private const val KEY_QUICK_AUTO_SPACE = "quick_auto_space"
        private const val KEY_QUICK_FULLWIDTH_PUNCT = "quick_fullwidth_punct"
        const val QUICK_VARIANT_CJ3 = "cj3"
        const val QUICK_VARIANT_CJ5 = "cj5"

        private const val KEY_SURFACE_GESTURE = "surface_gesture"
        private const val KEY_SURFACE_SENSITIVITY = "surface_sensitivity"
        private const val KEY_EMOJI_RECENTS = "emoji_recents"
        private const val FILE_NAME = "input_preferences"
        private const val KEY_LETTER_LONG = "letter_long_press_ms"
        private const val KEY_Z_LONG = "z_long_press_ms"
        private const val KEY_X_HOLD = "x_fn_hold_ms"
        private const val KEY_X_ENABLED = "x_layer_enabled"
    }
}
