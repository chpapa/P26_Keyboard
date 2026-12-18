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

    /** Arrows from the surface whose key-down was consumed: their key-up is consumed too. */
    private val surfaceDownsConsumed = HashSet<Int>()
    private val quick = QuickBehavior(editor, preferences, dictionaries::quickEngine, view)
    private val shift = ShiftLatch()

    /** A finger is on the on-screen Shift; [shiftHoldSelected] once a slide selected text meanwhile. */
    private var shiftHeld = false
    private var shiftHoldSelected = false

    /** The 速成 letter shown on key-down was made a capital by the on-screen Shift. */
    private var heldShifted = false
    private var panelOpen = false
    private var panelPage = 0
    private var emojiOpen = false

    /** Letter keys that went down while the symbol panel was open: their key-up is consumed too. */
    private val panelKeysDown = HashSet<Int>()

    // ---- the Titan's own keys: Sym, Shift and Alt ----
    private val titan: Boolean get() = preferences.deviceMode == DeviceMode.TITAN

    /** Keys whose key-down the Titan rules consumed: their key-up is consumed too. */
    private val titanKeysDown = HashSet<Int>()
    private val hardwareShiftsDown = HashSet<Int>()
    private val hardwareShiftHeld: Boolean get() = hardwareShiftsDown.isNotEmpty()

    /** A modifier went down and nothing else was pressed since: its release is a tap. */
    private var modifierTapPending: Int? = null

    /** A tapped Shift or Alt applies to the next key only. */
    private var oneShotShift = false
    private var oneShotAlt = false

    /** When Sym last opened the symbol panel: a second Sym soon after switches to the emoji pane. */
    private var symOpenedPanelAt = Long.MIN_VALUE / 2

    var toolbar: ToolbarState = ToolbarState()
        private set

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
        surfaceDownsConsumed.clear()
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
        shift.clearOneShot()
        heldShifted = false
        closePanes()
        quick.finish()
        clearEnglishContext()
        lastManualSpace = null
        keyInterpreter.cancelAll()
        engine.clearComposition()
        view.showFnHint(null)
        view.showXHint(false)
        pushToolbar()
    }

    fun onFinishInputView() {
        lastManualSpace = null
        closePanes()
        pushToolbar()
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

    /** The device setting changed: the bar is laid out again, with the panes closed. */
    fun onDeviceModeChanged() {
        closePanes()
        hardwareShiftsDown.clear()
        titanKeysDown.clear()
        modifierTapPending = null
        oneShotShift = false
        oneShotAlt = false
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
        if (titan && !key.surface) titanKeyDown(key)?.let { return it }
        if (key.surface && !titan) {
            surfaceDownsConsumed -= key.keyCode
            // Null: the arrow itself goes on to the editor, through the rules below.
            onSurfaceArrow(key)?.let { consumed ->
                if (consumed) surfaceDownsConsumed += key.keyCode
                return consumed
            }
        } else if (key.repeatCount == 0) {
            surfaceGate.onHardwareKeyDown(key.keyCode, key.eventTime)
        }
        if (panelOpen && isLetter(key.keyCode)) {
            // The key types the symbol shown on it: no Z layer, no X layer, no long press.
            panelKeysDown += key.keyCode
            if (key.repeatCount == 0 && !key.canceled) onPanelKey(key.keyCode)
            return true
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
        if (titan && !key.surface) titanKeyUp(key)?.let { return it }
        if (key.surface && !titan) {
            if (surfaceDownsConsumed.remove(key.keyCode)) return true
        } else {
            surfaceGate.onHardwareKeyUp(key.keyCode, key.eventTime)
        }
        if (panelKeysDown.remove(key.keyCode)) return true
        // A letter that was already down when the panel opened: its press was settled then.
        if (panelOpen && isLetter(key.keyCode)) return true
        val result = keyInterpreter.onKeyUp(key.keyCode, key.eventTime, key.canceled)
        val previousSpace = lastManualSpace
        if (key.keyCode == KeyEvent.KEYCODE_SPACE && result.consumed && previousSpace?.downTime == key.downTime) {
            lastManualSpace = if (key.canceled) null else previousSpace.copy(released = true)
        }
        applyActions(result.actions, shift = key.shift)
        return result.consumed
    }

    /**
     * The Titan rules for a key-down. Returns whether the key is consumed, or null when the usual
     * rules decide.
     */
    private fun titanKeyDown(key: KeyInput): Boolean? {
        val code = key.keyCode
        if (isShiftKey(code) || isAltKey(code)) {
            if (isShiftKey(code)) hardwareShiftsDown += code
            if (key.repeatCount == 0) modifierTapPending = code
            // The right Shift is Ctrl to Android: the app must not see it, or letters become shortcuts.
            return code == KeyEvent.KEYCODE_SHIFT_RIGHT
        }
        modifierTapPending = null
        if (code == KeyEvent.KEYCODE_SYM) {
            if (!hasTextInput) return null
            titanKeysDown += code
            if (key.repeatCount == 0 && !key.canceled) onSymKey(key.eventTime)
            return true
        }
        val alt = key.alt || oneShotAlt
        if (key.repeatCount == 0) oneShotAlt = false
        if (alt && key.altChar != 0 && hasTextInput) {
            // The symbol printed on the key, typed as it is: no Z layer, no long press.
            titanKeysDown += code
            if (key.repeatCount == 0 && !key.canceled) {
                lastManualSpace = null
                commitLiteral(String(Character.toChars(key.altChar)))
                render()
            }
            return true
        }
        return null
    }

    private fun titanKeyUp(key: KeyInput): Boolean? {
        val code = key.keyCode
        if (isShiftKey(code) || isAltKey(code)) {
            hardwareShiftsDown -= code
            if (modifierTapPending == code && !key.canceled) {
                if (isShiftKey(code)) oneShotShift = !oneShotShift else oneShotAlt = !oneShotAlt
            }
            modifierTapPending = null
            return code == KeyEvent.KEYCODE_SHIFT_RIGHT
        }
        if (titanKeysDown.remove(code)) return true
        return null
    }

    /** Sym opens the symbol panel; pressed again soon after, the emoji pane; pressed later, it closes either. */
    private fun onSymKey(timeMs: Long) {
        when {
            emojiOpen -> onEmojiToggle()
            panelOpen && timeMs - symOpenedPanelAt in 0..SYM_DOUBLE_TAP_MS -> onEmojiToggle()
            else -> {
                onSymbolPanelToggle()
                if (panelOpen) symOpenedPanelAt = timeMs
            }
        }
    }

    private fun isShiftKey(code: Int) = code == KeyEvent.KEYCODE_SHIFT_LEFT || code == KeyEvent.KEYCODE_SHIFT_RIGHT
    private fun isAltKey(code: Int) = code == KeyEvent.KEYCODE_ALT_LEFT || code == KeyEvent.KEYCODE_ALT_RIGHT

    /** A held or tapped hardware Shift makes the next letter a capital (Titan). */
    private fun takeHardwareShift(): Boolean {
        if (hardwareShiftHeld) return true
        if (!oneShotShift) return false
        oneShotShift = false
        return true
    }

    /**
     * An arrow from a slide on the keyboard surface. Returns true when it is consumed (counted or
     * not), or null when the arrow itself goes to the editor, as the device intends.
     */
    private fun onSurfaceArrow(key: KeyInput): Boolean? {
        val mode = preferences.surfaceGesture
        // A part of a slide that does not count is as if it never happened: no rule below sees it.
        val slide = surfaceGate.onArrow(mode, key.keyCode, key.eventTime, preferences.surfaceSensitivity) ?: return true
        if (!hasTextInput) return null
        if (slide.keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
            // A slide down closes the emoji pane, or else opens or closes the symbol panel: once
            // per slide, even while composing.
            if (slide.first) {
                if (emojiOpen) onEmojiToggle() else onSymbolPanelToggle()
            }
            return true
        }
        val select = shiftHeld || shift.active
        if (slide.keyCode == KeyEvent.KEYCODE_DPAD_LEFT && !select) {
            // A slide left deletes a word, once per slide; Shift + slide left still selects.
            if (slide.first) deleteWordBackward()
            return true
        }
        if (!select && mode == SurfaceGesture.DEVICE) return null
        if (!compositionEmpty) return true
        // In Reduced the first arrow of the slide was held back, so the session sends the arrows itself.
        repeat(slide.steps) { editor.moveCursor(slide.keyCode, select) }
        if (quickActive) quick.onForeignEdit()
        if (select) {
            shift.usedForSelection()
            if (shiftHeld) shiftHoldSelected = true
        }
        return true
    }

    /** A slide left: drops what is composing, or else deletes the selection or the word before the cursor. */
    private fun deleteWordBackward() {
        lastManualSpace = null
        when {
            quickActive && quick.composing -> quick.discard()
            engine.buffer.isNotEmpty() -> engine.clearComposition()
            else -> {
                editor.deleteWordBeforeCursor()
                if (quickActive) quick.onForeignEdit()
            }
        }
        render()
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

    // ---- the button row and the symbol panel ----

    /** A finger went down on the on-screen Shift. While it stays, slides on the surface select text. */
    fun onShiftPress() {
        shiftHeld = true
        shiftHoldSelected = false
    }

    /** The finger left the on-screen Shift, lifted or moved off. */
    fun onShiftRelease() {
        shiftHeld = false
    }

    /**
     * The on-screen Shift was tapped at [timeMs]. A press that selected text with the surface
     * is not a tap: Shift stays as it was.
     */
    fun onShiftTap(timeMs: Long) {
        if (shiftHoldSelected) {
            shiftHoldSelected = false
            return
        }
        shift.tap(timeMs)
        pushToolbar()
    }

    /** A punctuation key of the button row: what is composing is committed, then [text] as plain text. */
    fun onToolbarText(text: String) {
        lastManualSpace = null
        commitLiteral(text)
        render()
    }

    /** The mode key gesture of the button row: the same as Z + Space. */
    fun onToolbarModeSwitch() = applyActions(listOf(KeyInterpreter.Action.ToggleMode))

    /**
     * The @123 key opens the symbol panel; the same key, then a down arrow, closes it. A slide
     * down on the keyboard surface does both.
     */
    fun onSymbolPanelToggle() {
        if (panelOpen) {
            closePanel()
        } else {
            // Keys that are down now are settled first, so nothing is typed after the panel opens.
            applyActions(keyInterpreter.cancelAll())
            heldShifted = false
            lastManualSpace = null
            if (quickActive) quick.commitPending() else commitFinishedBuffer()
            emojiOpen = false
            panelOpen = true
            panelPage = 0
        }
        render()
    }

    fun onSymbolPanelPage() {
        if (!panelOpen) return
        panelPage = (panelPage + 1) % SymbolPanelLayout.pageCount(preferences.deviceMode)
        pushToolbar()
    }

    /**
     * A key of the open panel, touched or pressed as the hardware letter [keyCode]: types its
     * symbol on the current page. [KeyEvent.KEYCODE_SPACE] is the panel's own Space key;
     * [KeyEvent.KEYCODE_DEL] and [KeyEvent.KEYCODE_ENTER] are the letter page's.
     */
    fun onPanelKey(keyCode: Int) {
        if (!panelOpen) return
        when (keyCode) {
            KeyEvent.KEYCODE_SPACE -> return applyActions(listOf(KeyInterpreter.Action.Space))
            KeyEvent.KEYCODE_DEL -> return applyActions(listOf(KeyInterpreter.Action.Backspace))
            KeyEvent.KEYCODE_ENTER -> return applyActions(listOf(KeyInterpreter.Action.Enter))
        }
        val symbol = SymbolPanelLayout.symbol(panelPage, keyCode) ?: return
        lastManualSpace = null
        // The letter page: the on-screen Shift makes a capital, as it does for a hardware letter.
        val capital = panelPage == SymbolPanelLayout.LETTER_PAGE && shift.consume()
        commitLiteral(if (capital) symbol.uppercase() else symbol)
        render()
    }

    /**
     * The emoji key opens the emoji pane in place of the symbol panel; the same key, then a down
     * arrow, closes it. The hardware keys type as usual while it is open.
     */
    fun onEmojiToggle() {
        emojiOpen = !emojiOpen
        if (emojiOpen) closePanel()
        pushToolbar()
    }

    /** An emoji of the open pane: typed like a punctuation key of the button row. */
    fun onEmoji(text: String) {
        if (emojiOpen) onToolbarText(text)
    }

    private fun commitLiteral(text: String) {
        if (quickActive) {
            quick.literal(text)
        } else {
            commitFinishedBuffer()
            editor.commit(text)
        }
    }

    private fun closePanel() {
        panelOpen = false
        panelPage = 0
    }

    private fun closePanes() {
        closePanel()
        emojiOpen = false
    }

    private fun pushToolbar() {
        val next = ToolbarState(shift.state, panelOpen, panelPage, emojiOpen, preferences.deviceMode)
        if (next == toolbar) return
        toolbar = next
        view.updateToolbar(next)
    }

    private fun isLetter(keyCode: Int) = keyCode in KeyEvent.KEYCODE_A..KeyEvent.KEYCODE_Z

    fun render() {
        pushToolbar()
        if (quickActive) {
            strip = StripState(
                engine.mode.label, buffer = "", candidates = quick.candidates, numbered = true,
                composing = quick.composing,
            )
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
            composing = state.buffer.isNotEmpty(),
        )
        view.update(strip)
    }

    private fun applyActions(actions: List<KeyInterpreter.Action>, spaceDownTime: Long? = null, shift: Boolean = false) {
        if (actions.isEmpty()) return
        actions.forEach { typed ->
            val action = shifted(typed)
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
                    if (action.keyCode == KeyEvent.KEYCODE_P && candidatesShowing) {
                        view.showNextPage()
                    } else {
                        commitFinishedBuffer()
                        editor.commit(action.text)
                    }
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
                KeyInterpreter.Action.FnBackspace -> when {
                    candidatesShowing -> view.showPreviousPage()
                    !engine.backspaceComposition() -> editor.normalBackspace()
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

    /**
     * Applies the on-screen Shift: a letter becomes a capital exactly as a long press makes it one,
     * and a one-shot Shift is used up. A letter shown on key-down took its Shift then.
     */
    private fun shifted(action: KeyInterpreter.Action): KeyInterpreter.Action = when {
        action !is KeyInterpreter.Action.Letter -> action
        action.previewed -> action.copy(uppercase = action.uppercase || heldShifted).also { heldShifted = false }
        takeHardwareShift() -> action.copy(uppercase = true)
        shift.consume() -> action.copy(uppercase = true)
        else -> action
    }

    /** Handles [action] by the 速成 rules. Returns false for actions that are the same in every mode. */
    private fun applyQuickAction(action: KeyInterpreter.Action): Boolean {
        when (action) {
            is KeyInterpreter.Action.Letter ->
                if (action.previewed) quick.heldLetterSettled(action.uppercase) else quick.letter(action.char, action.uppercase)
            is KeyInterpreter.Action.LetterDown -> {
                quick.letterDown(action.char)
                heldShifted = takeHardwareShift() || shift.consume()
                if (heldShifted) quick.heldLetterLong()
            }
            is KeyInterpreter.Action.LetterLong -> quick.heldLetterLong()
            is KeyInterpreter.Action.LetterCancelled -> {
                heldShifted = false
                quick.heldLetterCancelled()
            }
            is KeyInterpreter.Action.FnCharacter -> quick.fnCharacter(action.text, action.keyCode)
            KeyInterpreter.Action.Space -> quick.space()
            KeyInterpreter.Action.Enter -> quick.enter()
            KeyInterpreter.Action.Backspace -> quick.backspace()
            KeyInterpreter.Action.FnBackspace -> quick.fnBackspace()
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

    /**
     * Wubi, Japanese or Korean letters are composing and have candidates, so Z+P and Z+Backspace
     * turn pages. English word suggestions are not paged.
     */
    private val candidatesShowing: Boolean
        get() = engine.mode != WubiEngine.Mode.ENGLISH && engine.buffer.isNotEmpty() && strip.candidates.isNotEmpty()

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

    private companion object {
        const val SYM_DOUBLE_TAP_MS = 400L
    }
}
