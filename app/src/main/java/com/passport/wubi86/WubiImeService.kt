package com.passport.wubi86

import android.content.SharedPreferences
import android.content.res.Configuration
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.KeyEvent
import android.view.View
import android.view.WindowInsets
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import com.passport.quickcore.CompositionEngine

/** Android lifecycle, the view and dictionary loading. Key semantics live in [InputSession]. */
class WubiImeService : InputMethodService() {
    private lateinit var dictionary: DictionaryRepository
    private lateinit var inputPreferences: InputPreferences
    private lateinit var session: InputSession
    private val mainHandler = Handler(Looper.getMainLooper())
    private val languageRepositories = mutableMapOf<DictionaryKind, DictionaryRepository>()
    private val loadedDictionaries = mutableMapOf<DictionaryKind, Pair<Long, ParsedDictionary>>()
    private var candidateView: CandidateStripView? = null
    private var dictionaryVersion: Long = 0L
    private var customSwitcherVisible = false

    private val sessionDictionaries = object : SessionDictionaries {
        override fun wubiCandidates(code: String) = dictionary.candidates(code)

        override fun languageDictionary(kind: DictionaryKind): ParsedDictionary? {
            val repository = languageRepositories.getOrPut(kind) { DictionaryRepository(applicationContext, kind) }
            val cached = loadedDictionaries[kind]
            if (cached != null && cached.first == repository.changeVersion()) return cached.second
            return runCatching { repository.initialize() }.getOrNull()?.also {
                loadedDictionaries[kind] = repository.changeVersion() to it
            } ?: cached?.second
        }

        override fun quickEngine(): CompositionEngine? = null
    }

    private val sessionView = object : SessionView {
        override val currentPageFirst: String? get() = candidateView?.currentPageFirst
        override fun indexOnPage(position: Int): Int? = candidateView?.indexOnPage(position)
        override fun showNextPage() { candidateView?.showNextPage() }
        override fun update(state: StripState) { candidateView?.update(state) }
        override fun showFnHint(text: String?) { candidateView?.showFnHint(text) }
        override fun showXHint(visible: Boolean) { candidateView?.showXHint(visible) }
    }

    private val preferenceListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        when (key) {
            InputPreferences.KEY_THEME -> candidateView?.setDarkMode(
                inputPreferences.themeMode.isDark(resources.configuration),
            )
            InputPreferences.KEY_PROFILE -> {
                applyProfileStrings()
                session.onProfileChanged()
            }
            InputPreferences.KEY_ENGLISH_SUGGESTIONS, InputPreferences.KEY_ENGLISH_NEXT_WORD ->
                session.onEnglishSettingsChanged()
            else -> Unit
        }
    }

    override fun onCreate() {
        super.onCreate()
        dictionary = DictionaryRepository(applicationContext)
        runCatching { dictionary.initialize() }
        dictionaryVersion = dictionary.changeVersion()
        inputPreferences = InputPreferences(applicationContext)
        session = InputSession(
            editor = EditorBridge({ currentInputConnection }, { currentInputEditorInfo }),
            preferences = inputPreferences,
            dictionaries = sessionDictionaries,
            scheduler = { delayMs, task -> mainHandler.postDelayed(task, delayMs) },
            view = sessionView,
        )
        inputPreferences.registerListener(preferenceListener)
    }

    override fun onCreateInputView(): View {
        return CandidateStripView(this, inputPreferences.themeMode.isDark(resources.configuration)).also { view ->
            candidateView = view
            applyProfileStrings()
            configureInputMethodPicker()
            view.setCandidateListener(session::onPick)
            session.render()
        }
    }

    override fun onEvaluateInputViewShown(): Boolean {
        super.onEvaluateInputViewShown()
        return session.hasTextInput
    }

    override fun onStartInput(attribute: EditorInfo?, restarting: Boolean) {
        super.onStartInput(attribute, restarting)
        session.onStartInput(
            hasTextInput = attribute != null &&
                attribute.inputType and InputType.TYPE_MASK_CLASS != InputType.TYPE_NULL,
            policy = EditorBridge.fieldPolicy(attribute?.inputType, attribute?.imeOptions ?: 0),
            cursor = attribute?.initialSelEnd?.takeIf { it >= 0 && it == attribute.initialSelStart },
        )
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        candidateView?.setDarkMode(inputPreferences.themeMode.isDark(resources.configuration))
        if (Build.VERSION.SDK_INT >= 36) {
            // In an IME window, captionBar is the IME navigation bar, not the system gesture area.
            window?.window?.insetsController?.hide(WindowInsets.Type.captionBar())
        }
        session.render()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        candidateView?.setDarkMode(inputPreferences.themeMode.isDark(newConfig))
    }

    override fun onCustomImeSwitcherButtonRequestedVisible(visible: Boolean) {
        customSwitcherVisible = visible
        configureInputMethodPicker()
    }

    private fun applyProfileStrings() {
        candidateView?.setXHintText(inputPreferences.profile.localized(this).getString(R.string.x_layer_hint))
    }

    private fun configureInputMethodPicker() {
        val openPicker: (() -> Unit)? = if (customSwitcherVisible) {
            { getSystemService(InputMethodManager::class.java).showInputMethodPicker() }
        } else null
        candidateView?.setInputMethodPicker(openPicker)
    }

    override fun onFinishInput() {
        session.onFinishInput()
        super.onFinishInput()
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        session.onFinishInputView()
        super.onFinishInputView(finishingInput)
    }

    override fun onUpdateSelection(
        oldSelStart: Int, oldSelEnd: Int, newSelStart: Int, newSelEnd: Int,
        candidatesStart: Int, candidatesEnd: Int,
    ) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        session.onSelectionChanged(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        syncDictionaryIfChanged()
        return session.onKeyDown(keyInput(keyCode, event)) || super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean =
        session.onKeyUp(keyInput(keyCode, event)) || super.onKeyUp(keyCode, event)

    private fun keyInput(keyCode: Int, event: KeyEvent) = KeyInput(
        keyCode = KeyMapper.logicalKey(event),
        eventTime = event.eventTime,
        downTime = event.downTime,
        repeatCount = event.repeatCount,
        canceled = event.isCanceled,
        shift = event.isShiftPressed,
        unicodeChar = event.unicodeChar,
        deviceKeyCode = keyCode,
    )

    private fun syncDictionaryIfChanged() {
        val latest = dictionary.changeVersion()
        if (latest == dictionaryVersion) return
        runCatching { dictionary.reloadSilently() }.onSuccess {
            dictionaryVersion = latest
            session.onDictionaryReloaded()
        }
    }

    override fun onDestroy() {
        mainHandler.removeCallbacksAndMessages(null)
        inputPreferences.unregisterListener(preferenceListener)
        session.onDestroy()
        super.onDestroy()
    }
}
