package com.passport.wubi86

import android.view.KeyEvent
import com.passport.quickcore.Candidate

/**
 * The meaning of every key, with no Android lifecycle in it. [WubiImeService] forwards events
 * here; tests drive it with fakes.
 */
class InputSession(
    private val editor: EditorPort,
    private val preferences: SessionPreferences,
    private val dictionaries: SessionDictionaries,
    private val scheduler: SessionScheduler,
    private val view: SessionView,
) {
    private data class ManualSpace(val downTime: Long, val cursor: EnglishCursor, val released: Boolean = false)

    private val keyInterpreter = KeyInterpreter(preferences::zCharacters)
    private val engine = WubiEngine(dictionaries::wubiCandidates) { mode, reading ->
        val kind = if (mode == WubiEngine.Mode.JAPANESE) DictionaryKind.JAPANESE else DictionaryKind.KOREAN
        dictionaries.languageDictionary(kind)?.entries?.get(reading).orEmpty()
    }.apply { setMode(preferences.profile.mainMode) }

    private var englishWordSource: ParsedDictionary? = null
    private var englishPredictionSource: ParsedDictionary? = null
    private var englishModel: EnglishDictionary? = null
    private var lastManualSpace: ManualSpace? = null
    private var englishContext: EnglishCursor? = null
    private var phoneticCursor: Int? = null
    private var englishCandidates = emptyList<Candidate>()
    private val surfaceGate = SurfaceGestureGate()
    private val quick = QuickBehavior(editor, preferences, dictionaries::quickEngine, view)

    /** True while the 速成 rules apply: the HK profile, not toggled to English. */
    private val quickActive: Boolean get() = engine.mode == WubiEngine.Mode.QUICK
    private val compositionEmpty: Boolean get() = if (quickActive) !quick.composing else engine.buffer.isEmpty()

    /** True while letters are composing inline in the 速成 profile. */
    val quickComposing: Boolean get() = quick.composing

    var hasTextInput: Boolean = false
        private set

    var strip: StripState = StripState(engine.mode.label, "", emptyList())
        private set

    /** [cursor] is the cursor position in the field, if the editor gave one. */
    fun onStartInput(hasTextInput: Boolean, policy: FieldPolicy = FieldPolicy.TEXT, cursor: Int? = null) {
        this.hasTextInput = hasTextInput
        surfaceGate.reset()
        quick.onStartInput(policy, cursor)
        clearEnglishContext()
        lastManualSpace = null
        keyInterpreter.cancelAll()
        engine.clearComposition()
        view.showFnHint(null)
        view.showXHint(false)
        render()
    }

    fun onFinishInput() {
        hasTextInput = false
        quick.finish()
        clearEnglishContext()
        lastManualSpace = null
        keyInterpreter.cancelAll()
        engine.clearComposition()
        view.showFnHint(null)
        view.showXHint(false)
    }

    fun onFinishInputView() {
        lastManualSpace = null
    }

    fun onDestroy() {
        keyInterpreter.cancelAll()
    }

    fun onProfileChanged() {
        keyInterpreter.cancelAll()
        lastManualSpace = null
        clearEnglishContext()
        quick.finish()
        engine.setMode(preferences.profile.mainMode)
        view.showFnHint(null)
        view.showXHint(false)
        render()
    }

    fun onEnglishSettingsChanged() {
        clearEnglishContext()
        render()
    }

    /** The 速成 data finished loading, or a setting that changes its candidates was switched. */
    fun onQuickEngineChanged() {
        quick.refreshCandidates()
        render()
    }

    fun onDictionaryReloaded() {
        engine.reloadCandidates()
        render()
    }

    fun onSelectionChanged(
        oldSelStart: Int, oldSelEnd: Int, newSelStart: Int, newSelEnd: Int,
        composingStart: Int = -1, composingEnd: Int = -1,
    ) {
        if (preferences.profile.mainMode == WubiEngine.Mode.QUICK) {
            val wasComposing = quick.composing
            quick.onSelectionChanged(newSelStart, newSelEnd, composingStart, composingEnd)
            if (wasComposing != quick.composing) render()
        }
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

    /** Returns true when the key is consumed and must not reach the editor. */
    fun onKeyDown(key: KeyInput): Boolean {
        if (key.surface) {
            // A swallowed slide is as if it never happened: no rule below sees it.
            if (surfaceGate.swallowDown(preferences.surfaceGesture, key.keyCode, key.eventTime, !compositionEmpty)) return true
        } else if (key.repeatCount == 0) {
            surfaceGate.onHardwareKeyDown(key.keyCode, key.eventTime)
        }
        val freshSpacePress = key.keyCode == KeyEvent.KEYCODE_SPACE && key.repeatCount == 0 && !key.canceled
        if (!freshSpacePress) lastManualSpace = null
        val result = keyInterpreter.onKeyDown(
            key.keyCode,
            key.eventTime,
            key.repeatCount,
            compositionEmpty = compositionEmpty,
            config = preferences.snapshot(),
            previewLetters = quickActive && quick.previewsLetters,
        )
        applyActions(result.actions, key.downTime.takeIf { freshSpacePress }, shift = key.shift)
        if (!result.consumed && engine.mode == WubiEngine.Mode.JAPANESE && engine.buffer.isNotEmpty()) {
            val character = key.unicodeChar
            if (character == '-'.code || character == '\''.code && engine.buffer.endsWith('n')) {
                if (key.repeatCount == 0) engine.letter(character.toChar(), uppercase = false)
                render()
                return true
            }
        }
        if (!result.consumed && engine.mode.isPhonetic && engine.buffer.isNotEmpty() &&
            (key.unicodeChar != 0 || key.deviceKeyCode in KeyEvent.KEYCODE_DPAD_UP..KeyEvent.KEYCODE_DPAD_RIGHT)) {
            commitFinishedBuffer()
            render()
        }
        if (!result.consumed && quickActive && quick.composing) {
            // The key goes to the editor: the letters must be in the text before it arrives.
            quick.finish()
            render()
        }
        return result.consumed
    }

    /** Returns true when the key is consumed and must not reach the editor. */
    fun onKeyUp(key: KeyInput): Boolean {
        if (key.surface) {
            if (surfaceGate.swallowUp(key.keyCode)) return true
        } else {
            surfaceGate.onHardwareKeyUp(key.keyCode, key.eventTime)
        }
        val result = keyInterpreter.onKeyUp(key.keyCode, key.eventTime, key.canceled)
        val previousSpace = lastManualSpace
        if (key.keyCode == KeyEvent.KEYCODE_SPACE && result.consumed && previousSpace?.downTime == key.downTime) {
            lastManualSpace = if (key.canceled) null else previousSpace.copy(released = true)
        }
        applyActions(result.actions, shift = key.shift)
        return result.consumed
    }

    /** [index] counts within [strip]'s candidates. */
    fun onPick(index: Int) {
        val candidate = strip.candidates.getOrNull(index)?.text ?: return
        lastManualSpace = null
        if (quickActive) {
            quick.pick(index)
            render()
            return
        }
        if (engine.mode == WubiEngine.Mode.ENGLISH) {
            val context = englishContext
            if (context != null && usesEnglishTextFeatures(automatic = false) && englishCandidates.any { it.text == candidate }) {
                val addSpace = preferences.englishSpaceAfterCandidate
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

    fun render() {
        if (quickActive) {
            strip = StripState(engine.mode.label, buffer = "", candidates = quick.candidates, numbered = true)
            view.update(strip)
            return
        }
        val state = engine.state()
        val suggest = preferences.englishSuggestions
        val predict = preferences.englishNextWord
        val context = if ((suggest || predict) && usesEnglishTextFeatures(automatic = false)) {
            editor.englishCursor()
        } else null
        val word = context?.word
        val previous = if (predict && (!suggest || word == null)) context?.previousWord() else null
        val spellings = if (suggest && word != null) englishDictionary() else null
        val predictions = if (previous != null) dictionaries.languageDictionary(DictionaryKind.NEXT_WORD) else null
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
        strip = StripState(
            modeLabel = state.mode.label,
            buffer = state.buffer,
            candidates = if (state.mode == WubiEngine.Mode.ENGLISH) englishCandidates else state.candidates,
        )
        view.update(strip)
    }

    private fun applyActions(actions: List<KeyInterpreter.Action>, spaceDownTime: Long? = null, shift: Boolean = false) {
        if (actions.isEmpty()) return
        actions.forEach { action ->
            if (action != KeyInterpreter.Action.Space) lastManualSpace = null
            if (quickActive && applyQuickAction(action)) return@forEach
            when (action) {
                is KeyInterpreter.Action.Letter -> {
                    val capitalize = preferences.englishAutoCapitalize && usesEnglishTextFeatures(automatic = true) &&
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
                    scheduler.postDelayed(action.delayMs) {
                        val result = keyInterpreter.onXHintTimeout(
                            action.pressId,
                            compositionEmpty = compositionEmpty,
                        )
                        applyActions(result.actions)
                    }
                }
                is KeyInterpreter.Action.ArmLongPress -> {
                    scheduler.postDelayed(action.delayMs) {
                        applyActions(keyInterpreter.onLongPressTimeout(action.pressId).actions)
                    }
                }
                // Only the 速成 profile asks for previews, and applyQuickAction handles them there.
                is KeyInterpreter.Action.LetterDown,
                is KeyInterpreter.Action.LetterLong,
                is KeyInterpreter.Action.LetterCancelled -> Unit
                KeyInterpreter.Action.Space -> pressSpace(spaceDownTime)
                KeyInterpreter.Action.Enter -> {
                    engine.rawBufferAndClear()?.let(editor::commit) ?: editor.normalEnter()
                }
                KeyInterpreter.Action.Backspace -> {
                    if (!engine.backspaceComposition()) editor.normalBackspace()
                }
                KeyInterpreter.Action.ToggleMode -> {
                    commitFinishedBuffer()
                    engine.setMode(preferences.profile.nextMode(engine.mode))
                }
                KeyInterpreter.Action.LiteralNewline -> {
                    commitFinishedBuffer()
                    editor.literalNewline()
                }
                is KeyInterpreter.Action.FnHint -> view.showFnHint(action.text)
                is KeyInterpreter.Action.XHint -> view.showXHint(action.visible)
            }
        }
        render()
    }

    /** Handles [action] by the 速成 rules. Returns false for actions that are the same in every mode. */
    private fun applyQuickAction(action: KeyInterpreter.Action): Boolean {
        when (action) {
            is KeyInterpreter.Action.Letter ->
                if (action.previewed) quick.heldLetterSettled(action.uppercase) else quick.letter(action.char, action.uppercase)
            is KeyInterpreter.Action.LetterDown -> quick.letterDown(action.char)
            is KeyInterpreter.Action.LetterLong -> quick.heldLetterLong()
            is KeyInterpreter.Action.LetterCancelled -> quick.heldLetterCancelled()
            is KeyInterpreter.Action.FnCharacter -> quick.fnCharacter(action.text, action.keyCode)
            KeyInterpreter.Action.Space -> quick.space()
            KeyInterpreter.Action.Enter -> quick.enter()
            KeyInterpreter.Action.Backspace -> quick.backspace()
            KeyInterpreter.Action.LiteralNewline -> quick.newline()
            KeyInterpreter.Action.ToggleMode -> {
                quick.commitPending()
                engine.setMode(preferences.profile.nextMode(engine.mode))
            }
            is KeyInterpreter.Action.XCommand -> {
                quick.onForeignEdit()
                editor.performXCommand(action.command)
            }
            else -> return false
        }
        return true
    }

    private fun commitFinishedBuffer() {
        engine.finishBuffer(view.currentPageFirst)?.let(editor::commit)
    }

    private fun clearEnglishContext() {
        englishContext = null
        englishCandidates = emptyList()
    }

    private fun englishDictionary(): EnglishDictionary? {
        val source = dictionaries.languageDictionary(DictionaryKind.ENGLISH)
        if (source !== englishWordSource) {
            englishWordSource = source
            englishModel = source?.entries?.keys?.asSequence()?.let(::EnglishDictionary)
            clearEnglishContext()
        }
        return englishModel
    }

    private fun usesEnglishTextFeatures(automatic: Boolean): Boolean = hasTextInput &&
        engine.mode == WubiEngine.Mode.ENGLISH && editor.allowsEnglishTextFeatures(automatic)

    private fun pressSpace(downTime: Long?) {
        val previous = lastManualSpace
        lastManualSpace = null
        val quickPeriod = preferences.englishQuickPeriod
        val autoCorrect = preferences.englishAutoCorrect
        if ((!quickPeriod && !autoCorrect) || !usesEnglishTextFeatures(automatic = true)) {
            engine.space(view.currentPageFirst)?.let(editor::commit)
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
}
