package com.passport.wubi86

import android.view.KeyEvent

class KeyInterpreter(private val zCharacters: () -> Map<Int, String> = { FnMap.characters }) {
    data class Config(
        val ordinaryLongPressMs: Long = InputPreferences.DEFAULT_LETTER_LONG.toLong(),
        val zLongPressMs: Long = InputPreferences.DEFAULT_Z_LONG.toLong(),
        val xFnHoldMs: Long = InputPreferences.DEFAULT_X_HOLD.toLong(),
        val xLayerEnabled: Boolean = true,
    )

    sealed interface Action {
        /**
         * A letter, decided on release or when the next key goes down. [previewed]: the letter was
         * already shown by [LetterDown], so this only gives its final case.
         */
        data class Letter(val char: Char, val uppercase: Boolean, val previewed: Boolean = false) : Action
        /** A letter key went down and the letter is shown at once, in lower case. Only with previews on. */
        data class LetterDown(val char: Char) : Action
        /** The letter shown by [LetterDown] is still held at the long-press time: it becomes a capital. */
        data class LetterLong(val char: Char) : Action
        /** The press shown by [LetterDown] was cancelled: the letter must be taken away again. */
        data class LetterCancelled(val char: Char) : Action
        /** Call [onLongPressTimeout] with [pressId] after [delayMs]. */
        data class ArmLongPress(val pressId: Long, val delayMs: Long) : Action
        /** [keyCode] is the key pressed with Z, so a caller can act on its position rather than its output. */
        data class FnCharacter(val text: String, val keyCode: Int) : Action
        data class XCommand(val command: XFnAction) : Action
        data class ArmXHint(val pressId: Long, val delayMs: Long) : Action
        data class XHint(val visible: Boolean) : Action
        data object Space : Action
        data object Enter : Action
        data object Backspace : Action
        /** Z+Backspace: the previous page of candidates when they show, otherwise exactly [Backspace]. */
        data object FnBackspace : Action
        data object ToggleMode : Action
        data object LiteralNewline : Action
        data class FnHint(val text: String?) : Action
    }

    data class Result(val consumed: Boolean, val actions: List<Action> = emptyList())

    private enum class ZState { IDLE, PENDING, ACTIVE }
    private enum class XState { IDLE, PENDING, ACTIVE }
    /**
     * A letter key that is down. [previewed]: its letter was shown on key-down; [longShown]: it was
     * also turned into a capital when the long-press time passed.
     */
    private data class PendingLetter(
        val keyCode: Int,
        val downTime: Long,
        val longPressMs: Long,
        val pressId: Long = 0L,
        val previewed: Boolean = false,
        val longShown: Boolean = false,
    ) {
        val char: Char get() = ('a'.code + keyCode - KeyEvent.KEYCODE_A).toChar()

        /** The final case. A previewed letter that was shown as a capital stays one. */
        fun uppercaseAt(eventTime: Long): Boolean = longShown || eventTime - downTime >= longPressMs
    }

    private var zState = ZState.IDLE
    private var zDownTime = 0L
    private var zLongPressMs = InputPreferences.DEFAULT_Z_LONG.toLong()
    private var activeZCharacters = FnMap.characters
    private var xState = XState.IDLE
    private var xDownTime = 0L
    private var xPressId = 0L
    private var xConfig = Config()
    private var xHintVisible = false
    private var pendingLetter: PendingLetter? = null
    private var letterPressId = 0L
    private val ownedKeys = mutableSetOf<Int>()
    /** Backspace keys held down, with the action each repeats ([Action.Backspace] or [Action.FnBackspace]). */
    private val repeatingBackspaces = mutableMapOf<Int, Action>()
    private val repeatingDirections = mutableMapOf<Int, XFnAction>()

    /**
     * [previewLetters]: show A–Y at once with [Action.LetterDown] and arm a long-press timer, instead
     * of only resolving them on release. Z and X are never previewed.
     */
    fun onKeyDown(
        keyCode: Int,
        eventTime: Long,
        repeatCount: Int = 0,
        compositionEmpty: Boolean = true,
        config: Config = Config(),
        previewLetters: Boolean = false,
    ): Result {
        if (repeatCount > 0) {
            repeatingDirections[keyCode]?.let { return Result(true, listOf(Action.XCommand(it))) }
            repeatingBackspaces[keyCode]?.let { return Result(true, listOf(it)) }
            return Result(keyCode in ownedKeys)
        }

        val actions = mutableListOf<Action>()
        settleOrdinaryAsShort(actions, eventTime)

        if (zState != ZState.IDLE) {
            zState = ZState.ACTIVE
            val action = when (keyCode) {
                KeyEvent.KEYCODE_SPACE -> Action.ToggleMode
                KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> Action.LiteralNewline
                KeyEvent.KEYCODE_DEL -> Action.FnBackspace
                else -> activeZCharacters[keyCode]?.let { Action.FnCharacter(it, keyCode) }
            }
            if (action != null) {
                ownedKeys += keyCode
                if (action == Action.FnBackspace) repeatingBackspaces[keyCode] = action
                actions += action
                return Result(true, actions)
            }
            return Result(false, actions)
        }

        if (xState == XState.ACTIVE) {
            val xAction = XFnMap.actions[keyCode] ?: return Result(false, actions)
            ownXAction(keyCode, xAction)
            actions += Action.XCommand(xAction)
            return Result(true, actions)
        }

        if (xState == XState.PENDING && keyCode != KeyEvent.KEYCODE_X) {
            val xAction = XFnMap.actions[keyCode]
            val qualifies = xConfig.xLayerEnabled && compositionEmpty &&
                eventTime - xDownTime >= xConfig.xFnHoldMs && xAction != null
            if (qualifies) {
                xState = XState.ACTIVE
                if (!xHintVisible) {
                    xHintVisible = true
                    actions += Action.XHint(true)
                }
                ownXAction(keyCode, xAction!!)
                actions += Action.XCommand(xAction)
                return Result(true, actions)
            }
            settleXAsShort(actions)
        }

        if (keyCode == KeyEvent.KEYCODE_Z) {
            zState = ZState.PENDING
            zDownTime = eventTime
            zLongPressMs = config.zLongPressMs
            activeZCharacters = zCharacters()
            ownedKeys += keyCode
            actions += Action.FnHint(FnMap.hint(activeZCharacters))
            return Result(true, actions)
        }

        if (keyCode == KeyEvent.KEYCODE_X) {
            xState = XState.PENDING
            xDownTime = eventTime
            xConfig = config
            xPressId += 1
            ownedKeys += keyCode
            if (config.xLayerEnabled) actions += Action.ArmXHint(xPressId, config.xFnHoldMs)
            return Result(true, actions)
        }

        if (keyCode in KeyEvent.KEYCODE_A..KeyEvent.KEYCODE_Y) {
            letterPressId += 1
            val pending = PendingLetter(
                keyCode, eventTime, config.ordinaryLongPressMs, letterPressId, previewed = previewLetters,
            )
            pendingLetter = pending
            ownedKeys += keyCode
            if (previewLetters) {
                actions += Action.LetterDown(pending.char)
                actions += Action.ArmLongPress(letterPressId, config.ordinaryLongPressMs)
            }
            return Result(true, actions)
        }

        val action = when (keyCode) {
            KeyEvent.KEYCODE_SPACE -> Action.Space
            KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> Action.Enter
            KeyEvent.KEYCODE_DEL -> Action.Backspace
            else -> null
        }
        if (action != null) {
            ownedKeys += keyCode
            if (action == Action.Backspace) repeatingBackspaces[keyCode] = action
            actions += action
            return Result(true, actions)
        }
        return Result(false, actions)
    }

    fun onXHintTimeout(pressId: Long, compositionEmpty: Boolean): Result {
        if (xState != XState.PENDING || xPressId != pressId ||
            !xConfig.xLayerEnabled || !compositionEmpty || xHintVisible
        ) return Result(false)
        xHintVisible = true
        return Result(true, listOf(Action.XHint(true)))
    }

    /**
     * The long-press time of a previewed letter passed. Does nothing unless that same press is
     * still down and not yet settled.
     */
    fun onLongPressTimeout(pressId: Long): Result {
        val pending = pendingLetter
        if (pending == null || !pending.previewed || pending.pressId != pressId || pending.longShown) {
            return Result(false)
        }
        pendingLetter = pending.copy(longShown = true)
        return Result(true, listOf(Action.LetterLong(pending.char)))
    }

    fun onKeyUp(keyCode: Int, eventTime: Long, canceled: Boolean = false): Result {
        val wasOwned = ownedKeys.remove(keyCode)
        repeatingBackspaces.remove(keyCode)
        repeatingDirections.remove(keyCode)
        if (!wasOwned) return Result(false)

        if (canceled) {
            val actions = mutableListOf<Action>()
            if (keyCode == KeyEvent.KEYCODE_Z) {
                zState = ZState.IDLE
                actions += Action.FnHint(null)
            }
            if (keyCode == KeyEvent.KEYCODE_X) clearXState(actions)
            val pending = pendingLetter
            if (pending?.keyCode == keyCode) {
                pendingLetter = null
                if (pending.previewed) actions += Action.LetterCancelled(pending.char)
            }
            return Result(true, actions)
        }

        if (keyCode == KeyEvent.KEYCODE_Z) {
            val actions = mutableListOf<Action>(Action.FnHint(null))
            if (zState == ZState.PENDING) {
                actions += Action.Letter('z', eventTime - zDownTime >= zLongPressMs)
            }
            zState = ZState.IDLE
            return Result(true, actions)
        }

        if (keyCode == KeyEvent.KEYCODE_X && xState != XState.IDLE) {
            val actions = mutableListOf<Action>()
            if (xState == XState.PENDING) {
                actions += Action.Letter('x', eventTime - xDownTime >= xConfig.ordinaryLongPressMs)
            }
            clearXState(actions)
            return Result(true, actions)
        }

        val pending = pendingLetter
        if (pending?.keyCode == keyCode) {
            pendingLetter = null
            val uppercase = if (pending.previewed) pending.uppercaseAt(eventTime)
            else eventTime - pending.downTime >= pending.longPressMs
            return Result(true, listOf(Action.Letter(pending.char, uppercase, pending.previewed)))
        }
        return Result(true)
    }

    fun cancelAll(): List<Action> {
        zState = ZState.IDLE
        zDownTime = 0L
        pendingLetter = null
        letterPressId += 1
        ownedKeys.clear()
        repeatingBackspaces.clear()
        repeatingDirections.clear()
        xPressId += 1
        xState = XState.IDLE
        xDownTime = 0L
        xHintVisible = false
        return listOf(Action.FnHint(null), Action.XHint(false))
    }

    private fun ownXAction(keyCode: Int, action: XFnAction) {
        ownedKeys += keyCode
        if (action in DIRECTION_ACTIONS) repeatingDirections[keyCode] = action
    }

    /**
     * Another key went down while a letter is held. An ordinary letter is settled as a short press;
     * a previewed letter keeps the case it was shown in, or becomes a capital if it was held past
     * the long-press time and the timer has not run yet.
     */
    private fun settleOrdinaryAsShort(actions: MutableList<Action>, eventTime: Long) {
        val pending = pendingLetter ?: return
        pendingLetter = null
        actions += if (pending.previewed) Action.Letter(pending.char, pending.uppercaseAt(eventTime), previewed = true)
        else Action.Letter(pending.char, false)
    }

    private fun settleXAsShort(actions: MutableList<Action>) {
        actions += Action.Letter('x', false)
        clearXState(actions)
    }

    private fun clearXState(actions: MutableList<Action>) {
        xState = XState.IDLE
        xDownTime = 0L
        repeatingDirections.clear()
        if (xHintVisible) actions += Action.XHint(false)
        xHintVisible = false
    }

    companion object {
        private val DIRECTION_ACTIONS = setOf(
            XFnAction.LEFT, XFnAction.RIGHT, XFnAction.DOWN, XFnAction.UP,
        )
    }
}
