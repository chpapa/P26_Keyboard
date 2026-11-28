package com.passport.wubi86

import android.content.SharedPreferences
import android.content.pm.ApplicationInfo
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

class WubiImeService : InputMethodService() {
    private lateinit var dictionary: DictionaryRepository
    private lateinit var engine: WubiEngine
    private lateinit var editor: EditorBridge
    private lateinit var inputPreferences: InputPreferences
    private lateinit var keyInterpreter: KeyInterpreter
    private val mainHandler = Handler(Looper.getMainLooper())
    private val languageRepositories = mutableMapOf<DictionaryKind, DictionaryRepository>()
    private val loadedDictionaries = mutableMapOf<DictionaryKind, Pair<Long, ParsedDictionary>>()
    private var englishWordSource: ParsedDictionary? = null
    private var englishPredictionSource: ParsedDictionary? = null
    private var englishModel: EnglishDictionary? = null

    private fun languageDictionary(kind: DictionaryKind): ParsedDictionary? {
        val repository = languageRepositories.getOrPut(kind) { DictionaryRepository(applicationContext, kind) }
        val cached = loadedDictionaries[kind]
        if (cached != null && cached.first == repository.changeVersion()) return cached.second
        return runCatching { repository.initialize() }.getOrNull()?.also {
            loadedDictionaries[kind] = repository.changeVersion() to it
        } ?: cached?.second
    }

    private fun englishDictionary(): EnglishDictionary? {
        val source = languageDictionary(DictionaryKind.ENGLISH)
        if (source !== englishWordSource) {
            englishWordSource = source
            englishModel = source?.entries?.keys?.asSequence()?.let(::EnglishDictionary)
            clearEnglishContext()
        }
        return englishModel
    }
    private data class ManualSpace(val downTime: Long, val cursor: EnglishCursor, val released: Boolean = false)

    private var lastManualSpace: ManualSpace? = null
    private var englishContext: EnglishCursor? = null
    private var phoneticCursor: Int? = null
    private var englishCandidates = emptyList<WubiCandidate>()
    private var candidateView: CandidateStripView? = null
    private var dictionaryVersion: Long = 0L
    private var hasTextInput: Boolean = false
    private var customSwitcherVisible = false
    private val preferenceListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        when (key) {
            InputPreferences.KEY_THEME -> candidateView?.setDarkMode(
                inputPreferences.themeMode.isDark(resources.configuration),
            )
            InputPreferences.KEY_PROFILE -> {
                keyInterpreter.cancelAll()
                lastManualSpace = null
                clearEnglishContext()
                engine.setMode(inputPreferences.profile.mainMode)
                candidateView?.showFnHint(null)
                candidateView?.showXHint(false)
                render()
            }
            InputPreferences.KEY_ENGLISH_SUGGESTIONS, InputPreferences.KEY_ENGLISH_NEXT_WORD -> {
                clearEnglishContext()
                render()
            }
            else -> Unit
        }
    }

    override fun onCreate() {
        super.onCreate()
        dictionary = DictionaryRepository(applicationContext)
        runCatching { dictionary.initialize() }
        dictionaryVersion = dictionary.changeVersion()
        inputPreferences = InputPreferences(applicationContext)
        engine = WubiEngine(dictionary::candidates) { mode, reading ->
            val kind = if (mode == WubiEngine.Mode.JAPANESE) DictionaryKind.JAPANESE else DictionaryKind.KOREAN
            languageDictionary(kind)?.entries?.get(reading).orEmpty()
        }.apply { setMode(inputPreferences.profile.mainMode) }
        editor = EditorBridge({ currentInputConnection }, { currentInputEditorInfo })
        keyInterpreter = KeyInterpreter(inputPreferences::zCharacters)
        inputPreferences.registerListener(preferenceListener)
    }

    override fun onCreateInputView(): View {
        return CandidateStripView(this, inputPreferences.themeMode.isDark(resources.configuration)).also { view ->
            candidateView = view
            configureInputMethodPicker()
            view.setCandidateListener(::pickCandidate)
            render()
        }
    }

    override fun onEvaluateInputViewShown(): Boolean {
        super.onEvaluateInputViewShown()
        return hasTextInput
    }

    override fun onStartInput(attribute: EditorInfo?, restarting: Boolean) {
        super.onStartInput(attribute, restarting)
        hasTextInput = attribute != null &&
            attribute.inputType and InputType.TYPE_MASK_CLASS != InputType.TYPE_NULL
        clearEnglishContext()
        lastManualSpace = null
        keyInterpreter.cancelAll()
        engine.clearComposition()
        candidateView?.showFnHint(null)
        candidateView?.showXHint(false)
        render()
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        candidateView?.setDarkMode(inputPreferences.themeMode.isDark(resources.configuration))
        if (Build.VERSION.SDK_INT >= 36) {
            // In an IME window, captionBar is the IME navigation bar, not the system gesture area.
            window?.window?.insetsController?.hide(WindowInsets.Type.captionBar())
        }
        render()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        candidateView?.setDarkMode(inputPreferences.themeMode.isDark(newConfig))
    }

    override fun onCustomImeSwitcherButtonRequestedVisible(visible: Boolean) {
        customSwitcherVisible = visible
        configureInputMethodPicker()
    }

    private fun configureInputMethodPicker() {
        val openPicker: (() -> Unit)? = if (customSwitcherVisible) {
            { getSystemService(InputMethodManager::class.java).showInputMethodPicker() }
        } else null
        candidateView?.setInputMethodPicker(openPicker)
    }

    override fun onFinishInput() {
        hasTextInput = false
        clearEnglishContext()
        lastManualSpace = null
        keyInterpreter.cancelAll()
        engine.clearComposition()
        candidateView?.showFnHint(null)
        candidateView?.showXHint(false)
        super.onFinishInput()
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        lastManualSpace = null
        super.onFinishInputView(finishingInput)
    }

    override fun onUpdateSelection(
        oldSelStart: Int, oldSelEnd: Int, newSelStart: Int, newSelEnd: Int,
        candidatesStart: Int, candidatesEnd: Int,
    ) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        if (!hasTextInput || oldSelStart == newSelStart && oldSelEnd == newSelEnd) return
        when {
            engine.mode == WubiEngine.Mode.ENGLISH -> render()
            engine.mode.isPhonetic && engine.buffer.isNotEmpty() &&
                (newSelStart != newSelEnd || phoneticCursor?.let { it != newSelEnd } == true) -> {
                engine.clearComposition()
                render()
            }
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        syncDictionaryIfChanged()
        logDebugKey(event)
        val logical = KeyMapper.logicalKey(event)
        val freshSpacePress = logical == KeyEvent.KEYCODE_SPACE && event.repeatCount == 0 && !event.isCanceled
        if (!freshSpacePress) lastManualSpace = null
        val result = keyInterpreter.onKeyDown(
            logical,
            event.eventTime,
            event.repeatCount,
            compositionEmpty = engine.buffer.isEmpty(),
            config = inputPreferences.snapshot(),
        )
        applyActions(result.actions, event.downTime.takeIf { freshSpacePress }, shift = event.isShiftPressed)
        if (!result.consumed && engine.mode == WubiEngine.Mode.JAPANESE && engine.buffer.isNotEmpty()) {
            val character = event.unicodeChar
            if (character == '-'.code || character == '\''.code && engine.buffer.endsWith('n')) {
                if (event.repeatCount == 0) engine.letter(character.toChar(), uppercase = false)
                render()
                return true
            }
        }
        if (!result.consumed && engine.mode.isPhonetic && engine.buffer.isNotEmpty() &&
            (event.unicodeChar != 0 || keyCode in KeyEvent.KEYCODE_DPAD_UP..KeyEvent.KEYCODE_DPAD_RIGHT)) {
            commitFinishedBuffer()
            render()
        }
        return result.consumed || super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        logDebugKey(event)
        val logical = KeyMapper.logicalKey(event)
        val result = keyInterpreter.onKeyUp(logical, event.eventTime, event.isCanceled)
        val previousSpace = lastManualSpace
        if (logical == KeyEvent.KEYCODE_SPACE && result.consumed && previousSpace?.downTime == event.downTime) {
            lastManualSpace = if (event.isCanceled) null else previousSpace.copy(released = true)
        }
        applyActions(result.actions, shift = event.isShiftPressed)
        return result.consumed || super.onKeyUp(keyCode, event)
    }

    private fun applyActions(actions: List<KeyInterpreter.Action>, spaceDownTime: Long? = null, shift: Boolean = false) {
        if (actions.isEmpty()) return
        actions.forEach { action ->
            if (action != KeyInterpreter.Action.Space) lastManualSpace = null
            when (action) {
                is KeyInterpreter.Action.Letter -> {
                    val capitalize = inputPreferences.englishAutoCapitalize && usesEnglishTextFeatures(automatic = true) &&
                        editor.englishCursor()?.startsSentence() == true
                    when {
                        engine.mode.isPhonetic && editor.allowsEnglishTextFeatures(automatic = false) -> {
                            if (engine.buffer.isEmpty()) phoneticCursor = editor.englishCursor()?.endOffset
                            engine.letter(action.char, action.uppercase || shift)
                        }
                        action.uppercase || capitalize -> {
                            commitFinishedBuffer()
                            editor.commit(action.char.uppercaseChar().toString())
                        }
                        engine.mode.isPhonetic -> editor.commit(action.char.lowercaseChar().toString())
                        else -> engine.lowerLetter(action.char)?.let(editor::commit)
                    }
                }
                is KeyInterpreter.Action.FnCharacter -> {
                    commitFinishedBuffer()
                    editor.commit(action.text)
                }
                is KeyInterpreter.Action.XCommand -> editor.performXCommand(action.command)
                is KeyInterpreter.Action.ArmXHint -> {
                    mainHandler.postDelayed({
                        val result = keyInterpreter.onXHintTimeout(
                            action.pressId,
                            compositionEmpty = engine.buffer.isEmpty(),
                        )
                        applyActions(result.actions)
                    }, action.delayMs)
                }
                KeyInterpreter.Action.Space -> pressSpace(spaceDownTime)
                KeyInterpreter.Action.Enter -> {
                    engine.rawBufferAndClear()?.let(editor::commit) ?: editor.normalEnter()
                }
                KeyInterpreter.Action.Backspace -> {
                    if (!engine.backspaceComposition()) editor.normalBackspace()
                }
                KeyInterpreter.Action.ToggleMode -> {
                    commitFinishedBuffer()
                    engine.setMode(inputPreferences.profile.nextMode(engine.mode))
                }
                KeyInterpreter.Action.LiteralNewline -> {
                    commitFinishedBuffer()
                    editor.literalNewline()
                }
                is KeyInterpreter.Action.FnHint -> candidateView?.showFnHint(action.text)
                is KeyInterpreter.Action.XHint -> candidateView?.showXHint(action.visible)
            }
        }
        render()
    }

    private fun commitFinishedBuffer() {
        engine.finishBuffer(candidateView?.currentPageFirst)?.let(editor::commit)
    }

    private fun clearEnglishContext() {
        englishContext = null
        englishCandidates = emptyList()
    }

    private fun usesEnglishTextFeatures(automatic: Boolean): Boolean = hasTextInput &&
        engine.mode == WubiEngine.Mode.ENGLISH && editor.allowsEnglishTextFeatures(automatic)

    private fun pressSpace(downTime: Long?) {
        val previous = lastManualSpace
        lastManualSpace = null
        val quickPeriod = inputPreferences.englishQuickPeriod
        val autoCorrect = inputPreferences.englishAutoCorrect
        if ((!quickPeriod && !autoCorrect) || !usesEnglishTextFeatures(automatic = true)) {
            engine.space(candidateView?.currentPageFirst)?.let(editor::commit)
            return
        }
        val cursor = editor.englishCursor()
        if (quickPeriod && downTime != null && previous?.released == true &&
            downTime - previous.downTime in 1L..350L && cursor == previous.cursor &&
            editor.replaceSpaceWithPeriod(previous.cursor)) return

        val word = cursor?.word?.takeIf { it.atTextEnd }
        val correction = if (autoCorrect && word != null) englishDictionary()?.autoCorrection(word.text) else null
        val corrected = word != null && correction != null && editor.replaceEnglishWord(word, correction, addSpace = true)
        val inserted = corrected || editor.commit(" ")
        if (quickPeriod && downTime != null && inserted && cursor?.canStartQuickPeriod() == true) {
            val after = editor.englishCursor()
            if (after != null && after.after == null && after.before.endsWith(' ') &&
                after.before.getOrNull(after.before.lastIndex - 1)?.isLetterOrDigit() == true) {
                lastManualSpace = ManualSpace(downTime, after)
            }
        }
    }

    private fun pickCandidate(candidate: String) {
        lastManualSpace = null
        if (engine.mode == WubiEngine.Mode.ENGLISH) {
            val context = englishContext
            if (context != null && usesEnglishTextFeatures(automatic = false) && englishCandidates.any { it.text == candidate }) {
                val addSpace = inputPreferences.englishSpaceAfterCandidate
                val word = context.word
                if (word != null) {
                    editor.replaceEnglishWord(word, candidate, addSpace)
                } else if (editor.englishCursor() == context) {
                    editor.commit(if (addSpace) "$candidate " else candidate)
                }
            }
        } else {
            editor.commit(candidate)
            engine.clearComposition()
        }
        render()
    }

    private fun render() {
        val state = engine.state()
        val suggest = inputPreferences.englishSuggestions
        val predict = inputPreferences.englishNextWord
        val context = if ((suggest || predict) && usesEnglishTextFeatures(automatic = false)) {
            editor.englishCursor()
        } else null
        val word = context?.word
        val previous = if (predict && (!suggest || word == null)) context?.previousWord() else null
        val spellings = if (suggest && word != null) englishDictionary() else null
        val predictions = if (previous != null) languageDictionary(DictionaryKind.NEXT_WORD) else null
        if (context != englishContext || predictions !== englishPredictionSource) {
            englishPredictionSource = predictions
            val candidates = when {
                suggest && word != null -> spellings?.suggest(word.text).orEmpty()
                previous != null -> predictions?.entries?.get(previous).orEmpty()
                else -> emptyList()
            }
            englishCandidates = candidates.map { WubiCandidate(it, null) }
            englishContext = context
        }
        candidateView?.update(if (state.mode == WubiEngine.Mode.ENGLISH) state.copy(candidates = englishCandidates) else state)
    }

    private fun syncDictionaryIfChanged() {
        val latest = dictionary.changeVersion()
        if (latest == dictionaryVersion) return
        runCatching { dictionary.reloadSilently() }.onSuccess {
            dictionaryVersion = latest
            engine.reloadCandidates()
            render()
        }
    }

    private fun logDebugKey(event: KeyEvent) {
        if (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) KeyMapper.log(event)
    }

    override fun onDestroy() {
        mainHandler.removeCallbacksAndMessages(null)
        inputPreferences.unregisterListener(preferenceListener)
        keyInterpreter.cancelAll()
        super.onDestroy()
    }
}
