package com.passport.wubi86

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

class SettingsActivity : Activity() {
    private lateinit var preferences: InputPreferences
    private lateinit var palette: Palette
    private val profile get() = preferences.profile
    private var pendingDictionary: DictionaryKind? = null

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(InputPreferences(base).profile.localized(base))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        preferences = InputPreferences(applicationContext)
        val dark = preferences.themeMode.isDark(resources.configuration)
        setTheme(preferences.themeMode.activityStyle(resources.configuration))
        super.onCreate(savedInstanceState)
        palette = if (dark) Palette.DARK else Palette.LIGHT
        pendingDictionary = DictionaryKind.entries.firstOrNull {
            it.name == savedInstanceState?.getString(STATE_DICTIONARY)
        }

        val root = column().apply {
            setBackgroundColor(palette.background)
            isFocusableInTouchMode = true
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.setDecorFitsSystemWindows(false)
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
            root.setOnApplyWindowInsetsListener { view, insets ->
                val safe = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                val ime = insets.getInsets(WindowInsets.Type.ime())
                view.setPadding(safe.left, safe.top, safe.right, maxOf(safe.bottom, ime.bottom))
                insets
            }
        }
        root.addView(header())
        val body = column().apply { setPadding(dp(18), dp(6), dp(18), dp(12)) }
        body.addView(card(R.string.profile_title) {
            addView(label(getString(profileSummary()), 15, palette.primary, bold = true))
            addView(action(getString(R.string.theme_current, getString(preferences.themeMode.label))) {
                showThemePicker()
            })
            addView(action(getString(R.string.device_current, getString(preferences.deviceMode.label))) {
                showDevicePicker()
            })
        })
        body.addView(card(R.string.input_test_title) {
            addView(label(getString(R.string.input_test_note), 13, palette.secondary))
            addView(testField(R.string.input_test_text_hint, password = false))
            addView(testField(R.string.input_test_password_hint, password = true))
        })
        body.addView(card(R.string.section_system) {
            addView(actions(
                action(getString(R.string.enable_ime)) { startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)) },
                action(getString(R.string.choose_ime)) {
                    getSystemService(InputMethodManager::class.java).showInputMethodPicker()
                },
            ))
        })
        body.addView(card(R.string.section_dictionaries) {
            profile.dictionaries.forEach { kind ->
                addView(action(getString(kind.title)) { showDictionary(kind) })
            }
        })
        if (profile == InputProfile.CHINESE_HK) body.addView(quickCard())
        body.addView(englishCard())
        body.addView(keysCard())
        body.addView(card(R.string.section_reference) {
            val instruction = when (profile) {
                InputProfile.CHINESE -> R.string.guide_wubi
                InputProfile.ENGLISH -> R.string.guide_en
                InputProfile.JAPANESE -> R.string.guide_ja
                InputProfile.KOREAN -> R.string.guide_ko
                InputProfile.CHINESE_HK -> R.string.guide_quick
            }
            addView(label(getString(instruction), 15, palette.primary))
            addView(label(getString(R.string.guide_shortcuts), 14, palette.secondary).apply {
                setPadding(0, dp(10), 0, 0)
            })
        })
        root.addView(ScrollView(this).apply {
            isFillViewport = true
            addView(body)
        }, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
        root.requestFocus()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_DICTIONARY, pendingDictionary?.name)
    }

    private fun header() = LinearLayout(this).apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(20), dp(16), dp(18), dp(13))
        val names = column().apply {
            addView(label(getString(R.string.app_name), 24, palette.primary, bold = true))
            addView(label(getString(R.string.settings_banner), 13, palette.secondary))
            addView(label(getString(R.string.settings_version, BuildConfig.VERSION_NAME), 12, palette.secondary))
        }
        addView(names, LinearLayout.LayoutParams(0, -2, 1f))
        val language = action(profile.nativeName) { showProfilePicker() }.apply {
            setTextColor(palette.onAccent)
            background = touchBackground(palette.accent, palette.accent, palette.onAccent)
            setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.ic_settings_language, 0, 0, 0)
            compoundDrawablePadding = dp(7)
            contentDescription = "${getString(R.string.profile_title)} · ${profile.nativeName}"
            setPadding(dp(12), dp(4), dp(12), dp(4))
        }
        addView(language, LinearLayout.LayoutParams(-2, -2))
    }

    private fun profileSummary(): Int = when (profile) {
        InputProfile.CHINESE -> R.string.profile_summary_zh
        InputProfile.ENGLISH -> R.string.profile_summary_en
        InputProfile.JAPANESE -> R.string.profile_summary_ja
        InputProfile.KOREAN -> R.string.profile_summary_ko
        InputProfile.CHINESE_HK -> R.string.profile_summary_hk
    }

    private fun showProfilePicker() {
        val options = InputProfile.entries
        AlertDialog.Builder(this)
            .setTitle(R.string.profile_title)
            .setSingleChoiceItems(options.map { it.nativeName }.toTypedArray(), profile.ordinal) { dialog, index ->
                dialog.dismiss()
                val selected = options[index]
                if (selected != profile) {
                    preferences.profile = selected
                    recreate()
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun showThemePicker() {
        val current = preferences.themeMode
        val modes = ThemeMode.entries
        AlertDialog.Builder(this)
            .setTitle(R.string.theme_title)
            .setSingleChoiceItems(modes.map { getString(it.label) }.toTypedArray(), current.ordinal) { dialog, index ->
                dialog.dismiss()
                if (modes[index] != current) {
                    preferences.themeMode = modes[index]
                    recreate()
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun showDevicePicker() {
        val current = preferences.deviceMode
        val modes = DeviceMode.entries
        AlertDialog.Builder(this)
            .setTitle(R.string.device_title)
            .setSingleChoiceItems(modes.map { getString(it.label) }.toTypedArray(), current.ordinal) { dialog, index ->
                dialog.dismiss()
                if (modes[index] != current) {
                    preferences.deviceMode = modes[index]
                    recreate()
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun englishCard() = card(R.string.section_english) {
        addView(toggle(R.string.english_suggestions, preferences.englishSuggestions) { preferences.englishSuggestions = it })
        addView(toggle(R.string.english_space_after, preferences.englishSpaceAfterCandidate) {
            preferences.englishSpaceAfterCandidate = it
        })
        addView(toggle(R.string.english_quick_period, preferences.englishQuickPeriod) { preferences.englishQuickPeriod = it })
        addView(toggle(R.string.english_capitalize, preferences.englishAutoCapitalize) { preferences.englishAutoCapitalize = it })
        addView(toggle(R.string.english_next_word, preferences.englishNextWord) { preferences.englishNextWord = it })
        addView(toggle(R.string.english_autocorrect, preferences.englishAutoCorrect) { preferences.englishAutoCorrect = it })
    }

    private fun quickCard() = card(R.string.section_quick) {
        val variants = listOf(
            InputPreferences.QUICK_VARIANT_CJ3 to R.string.quick_variant_cj3,
            InputPreferences.QUICK_VARIANT_CJ5 to R.string.quick_variant_cj5,
        )
        val current = variants.indexOfFirst { it.first == preferences.quickVariant }
        addView(action(getString(R.string.quick_variant, getString(variants[current].second))) {
            AlertDialog.Builder(this@SettingsActivity)
                .setTitle(R.string.quick_variant_title)
                .setSingleChoiceItems(variants.map { getString(it.second) }.toTypedArray(), current) { dialog, index ->
                    dialog.dismiss()
                    if (index != current) {
                        preferences.quickVariant = variants[index].first
                        recreate()
                    }
                }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
        })
        addView(toggle(R.string.quick_auto_space, preferences.quickAutoSpace) { preferences.quickAutoSpace = it })
        addView(toggle(R.string.quick_fullwidth, preferences.quickFullwidthPunctuation) {
            preferences.quickFullwidthPunctuation = it
        })
        addView(toggle(R.string.quick_learning, preferences.quickLearning) { preferences.quickLearning = it })
        addView(action(getString(R.string.quick_clear)) {
            AlertDialog.Builder(this@SettingsActivity)
                .setTitle(R.string.quick_clear_confirm)
                .setMessage(R.string.quick_clear_detail)
                .setPositiveButton(R.string.quick_clear) { _, _ ->
                    operation(R.string.quick_cleared) {
                        QuickUserStore.deleteAll(applicationContext)
                        preferences.notifyQuickLearningCleared()
                    }
                }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
        })
    }

    private fun keysCard() = card(R.string.section_keys) {
        val config = preferences.snapshot()
        addView(toggle(R.string.key_x, config.xLayerEnabled, preferences::setXLayerEnabled))
        val swipes = listOf(
            SurfaceGesture.REDUCED to R.string.key_swipe_reduced,
            SurfaceGesture.DEVICE to R.string.key_swipe_device,
            SurfaceGesture.OFF to R.string.key_swipe_off,
        )
        val swipe = swipes.indexOfFirst { it.first == preferences.surfaceGesture }
        addView(action(getString(R.string.key_swipe, getString(swipes[swipe].second))) {
            AlertDialog.Builder(this@SettingsActivity)
                .setTitle(R.string.key_swipe_title)
                .setSingleChoiceItems(swipes.map { getString(it.second) }.toTypedArray(), swipe) { dialog, index ->
                    dialog.dismiss()
                    if (index != swipe) {
                        preferences.surfaceGesture = swipes[index].first
                        recreate()
                    }
                }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
        })
        if (preferences.surfaceGesture == SurfaceGesture.REDUCED) {
            val levels = listOf(
                SurfaceSensitivity.NORMAL to R.string.key_swipe_sensitivity_normal,
                SurfaceSensitivity.HIGH to R.string.key_swipe_sensitivity_high,
                SurfaceSensitivity.HIGHEST to R.string.key_swipe_sensitivity_highest,
            )
            val level = levels.indexOfFirst { it.first == preferences.surfaceSensitivity }
            addView(action(getString(R.string.key_swipe_sensitivity, getString(levels[level].second))) {
                AlertDialog.Builder(this@SettingsActivity)
                    .setTitle(R.string.key_swipe_sensitivity_title)
                    .setSingleChoiceItems(levels.map { getString(it.second) }.toTypedArray(), level) { dialog, index ->
                        dialog.dismiss()
                        if (index != level) {
                            preferences.surfaceSensitivity = levels[index].first
                            recreate()
                        }
                    }
                    .setNegativeButton(android.R.string.cancel, null)
                    .show()
            })
        }
        addView(timing(R.string.key_letter_hold, config.ordinaryLongPressMs.toInt(),
            InputPreferences.LETTER_MIN, InputPreferences.LETTER_MAX, 50, preferences::setLetterLongPressMs))
        addView(timing(R.string.key_z_hold, config.zLongPressMs.toInt(),
            InputPreferences.Z_MIN, InputPreferences.Z_MAX, 100, preferences::setZLongPressMs))
        addView(timing(R.string.key_x_hold, config.xFnHoldMs.toInt(),
            InputPreferences.X_MIN, InputPreferences.X_MAX, 50, preferences::setXFnHoldMs))
        addView(action(getString(R.string.key_z_custom), ::showZCharacters))
        addView(action(getString(R.string.key_reset)) {
            preferences.reset()
            toast(R.string.key_reset_done)
            recreate()
        })
    }

    private fun timing(
        title: Int, initial: Int, min: Int, max: Int, step: Int, save: (Int) -> Unit,
    ) = column().apply {
        setPadding(0, dp(8), 0, dp(4))
        val value = label(getString(R.string.key_timing, getString(title), initial), 14, palette.primary)
        addView(value)
        addView(SeekBar(this@SettingsActivity).apply {
            this.max = (max - min) / step
            progress = (initial - min) / step
            contentDescription = getString(title)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(view: SeekBar?, progress: Int, fromUser: Boolean) {
                    if (!fromUser) return
                    val current = min + progress * step
                    value.text = getString(R.string.key_timing, getString(title), current)
                    save(current)
                }
                override fun onStartTrackingTouch(view: SeekBar?) = Unit
                override fun onStopTrackingTouch(view: SeekBar?) = Unit
            })
        })
    }

    private fun testField(hint: Int, password: Boolean) = EditText(this).apply {
        setHint(hint)
        textSize = 16f
        inputType = InputType.TYPE_CLASS_TEXT or if (password) {
            InputType.TYPE_TEXT_VARIATION_PASSWORD
        } else InputType.TYPE_TEXT_FLAG_MULTI_LINE
        setPadding(dp(8), dp(8), dp(8), dp(8))
        if (!password) {
            minLines = 2
            maxLines = 3
            gravity = Gravity.TOP or Gravity.START
        }
        val action = if (password) EditorInfo.IME_ACTION_DONE else EditorInfo.IME_ACTION_NONE
        imeOptions = action or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
        isSaveEnabled = false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
    }

    private fun showZCharacters() {
        val entries = preferences.zCharacters().entries.toList()
        val labels = entries.map { (code, output) -> "Z + ${FnMap.keyLabel(code)}    $output" }
        AlertDialog.Builder(this)
            .setTitle(R.string.key_z_custom)
            .setItems(labels.toTypedArray()) { _, index ->
                val (code, output) = entries[index]
                editZCharacter(code, output)
            }
            .setNeutralButton(R.string.key_z_reset) { _, _ -> confirmZReset() }
            .setNegativeButton(R.string.close_dialog, null)
            .show()
    }

    private fun editZCharacter(code: Int, current: String) {
        val key = "Z + ${FnMap.keyLabel(code)}"
        val default = FnMap.characters.getValue(code)
        val field = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setSingleLine(true)
            setText(current)
            setSelectAllOnFocus(true)
        }
        val form = column().apply {
            setPadding(dp(24), dp(8), dp(24), 0)
            addView(label(getString(R.string.key_z_default, default), 14, palette.secondary))
            addView(field)
        }
        fun save(output: String) {
            preferences.setZCharacter(code, output)
            Toast.makeText(this, getString(R.string.key_z_saved, key), Toast.LENGTH_SHORT).show()
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle(key)
            .setView(form)
            .setPositiveButton(R.string.save, null)
            .setNeutralButton(R.string.restore) { _, _ -> save(default) }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
        field.requestFocus()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val output = field.text.toString()
            if (FnMap.isValidOutput(output)) {
                save(output)
                dialog.dismiss()
            } else {
                field.error = getString(R.string.key_z_error, FnMap.MAX_OUTPUT_CODE_POINTS)
            }
        }
    }

    private fun confirmZReset() {
        AlertDialog.Builder(this)
            .setTitle(R.string.key_z_confirm)
            .setMessage(R.string.key_z_confirm_detail)
            .setPositiveButton(R.string.restore) { _, _ ->
                preferences.resetZCharacters()
                toast(R.string.key_z_restored)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun showDictionary(kind: DictionaryKind) {
        val repository = DictionaryRepository(this, kind)
        val summary = runCatching { repository.initialize(); repository.info() }
            .getOrElse { it.localizedMessage ?: getString(R.string.dict_failed) }
        val panel = column().apply {
            setPadding(dp(24), dp(8), dp(24), dp(8))
            addView(label(summary, 14, palette.primary))
            addView(label(getString(kind.format), 14, palette.secondary).apply { setPadding(0, dp(6), 0, dp(8)) })
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle(kind.title)
            .setView(panel)
            .setNegativeButton(R.string.close_dialog, null)
            .create()
        panel.addView(action(getString(R.string.dict_import)) {
            dialog.dismiss()
            pickDictionaryFile(kind, importing = true)
        })
        panel.addView(action(getString(R.string.dict_export)) {
            dialog.dismiss()
            pickDictionaryFile(kind, importing = false)
        })
        panel.addView(action(getString(R.string.dict_edit)) {
            dialog.dismiss()
            startActivity(Intent(this, DictionaryEditorActivity::class.java).putExtra(STATE_DICTIONARY, kind.name))
        })
        panel.addView(action(getString(R.string.dict_reload)) {
            dialog.dismiss()
            operation(R.string.dict_reloaded) { repository.reload() }
            showDictionary(kind)
        })
        dialog.show()
    }

    private fun pickDictionaryFile(kind: DictionaryKind, importing: Boolean) {
        pendingDictionary = kind
        val action = if (importing) Intent.ACTION_OPEN_DOCUMENT else Intent.ACTION_CREATE_DOCUMENT
        startActivityForResult(Intent(action).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "text/plain"
            if (!importing) putExtra(Intent.EXTRA_TITLE, "${getString(R.string.app_name)}_${kind.file}")
        }, if (importing) REQUEST_IMPORT else REQUEST_EXPORT)
    }

    @Deprecated("Deprecated in Android")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQUEST_IMPORT && requestCode != REQUEST_EXPORT) return
        val kind = pendingDictionary
        pendingDictionary = null
        if (resultCode != RESULT_OK || kind == null) return
        val uri = data?.data ?: return
        val repository = DictionaryRepository(this, kind)
        if (requestCode == REQUEST_IMPORT) operation(R.string.dict_imported) { repository.importFrom(uri) }
        else operation(R.string.dict_exported) { repository.initialize(); repository.exportTo(uri) }
        showDictionary(kind)
    }

    private fun operation(success: Int, block: () -> Unit) {
        runCatching(block).onSuccess { toast(success) }.onFailure {
            Toast.makeText(this, it.localizedMessage ?: getString(R.string.dict_failed), Toast.LENGTH_LONG).show()
        }
    }

    private fun toast(message: Int) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()

    private fun toggle(title: Int, enabled: Boolean, save: (Boolean) -> Unit) = Switch(this).apply {
        setText(title)
        setTextColor(palette.primary)
        textSize = 15f
        minHeight = dp(48)
        switchPadding = dp(10)
        isChecked = enabled
        setOnCheckedChangeListener { _, checked -> save(checked) }
    }

    private fun card(title: Int, contents: LinearLayout.() -> Unit) = column().apply {
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) }
        background = shape(palette.panel, palette.border)
        setPadding(dp(15), dp(13), dp(15), dp(12))
        addView(label(getString(title), 18, palette.primary, bold = true).apply {
            setPadding(0, 0, 0, dp(8))
        })
        contents()
    }

    private fun actions(first: Button, second: Button) = LinearLayout(this).apply {
        addView(first, LinearLayout.LayoutParams(0, -1, 1f).apply { marginEnd = dp(8) })
        addView(second, LinearLayout.LayoutParams(0, -1, 1f))
    }

    private fun action(title: String, click: () -> Unit) = Button(this).apply {
        text = title
        isAllCaps = false
        textSize = 14f
        setTextColor(palette.primary)
        minHeight = dp(45)
        setPadding(dp(10), dp(7), dp(10), dp(7))
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) }
        background = touchBackground(palette.control, palette.border, palette.accent)
        setOnClickListener { click() }
    }

    private fun label(value: String, size: Int, color: Int, bold: Boolean = false) = TextView(this).apply {
        text = value
        textSize = size.toFloat()
        setTextColor(color)
        if (bold) setTypeface(typeface, Typeface.BOLD)
        setLineSpacing(dp(3).toFloat(), 1f)
    }

    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

    private fun touchBackground(fill: Int, stroke: Int, ink: Int) = RippleDrawable(
        ColorStateList.valueOf((ink and 0x00FFFFFF) or 0x30000000),
        shape(fill, stroke),
        null,
    )

    private fun shape(fill: Int, stroke: Int) = GradientDrawable().apply {
        setColor(fill)
        setStroke(dp(1), stroke)
        cornerRadius = dp(12).toFloat()
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density + 0.5f).toInt()

    private enum class Palette(
        val background: Int, val panel: Int, val control: Int, val border: Int, val primary: Int,
        val secondary: Int, val accent: Int, val onAccent: Int,
    ) {
        LIGHT(0xFFF1F5F8.toInt(), 0xFFFFFFFF.toInt(), 0xFFF5F8FA.toInt(), 0xFFD5DFE6.toInt(),
            0xFF192B38.toInt(), 0xFF455B6B.toInt(), 0xFF145968.toInt(), 0xFFFFFFFF.toInt()),
        DARK(0xFF121A20.toInt(), 0xFF1C272F.toInt(), 0xFF26343E.toInt(), 0xFF3A4B55.toInt(),
            0xFFF0F5F7.toInt(), 0xFFB5C7D2.toInt(), 0xFF286878.toInt(), 0xFFFFFFFF.toInt()),
    }

    companion object {
        internal const val STATE_DICTIONARY = "dictionary_kind"
        private const val REQUEST_IMPORT = 100
        private const val REQUEST_EXPORT = 101
    }
}
