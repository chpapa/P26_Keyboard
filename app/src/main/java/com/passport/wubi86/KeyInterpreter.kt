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
        data class Letter(val char: Char, val uppercase: Boolean) : Action
        /** [keyCode] is the key pressed with Z, so a caller can act on its position rather than its output. */
        data class FnCharacter(val text: String, val keyCode: Int) : Action
        data class XCommand(val command: XFnAction) : Action
        data class ArmXHint(val pressId: Long, val delayMs: Long) : Action
        data class XHint(val visible: Boolean) : Action
        data object Space : Action
        data object Enter : Action
        data object Backspace : Action
        data object ToggleMode : Action
        data object LiteralNewline : Action
        data class FnHint(val text: String?) : Action
    }

    data class Result(val consumed: Boolean, val actions: List<Action> = emptyList())

    private enum class ZState { IDLE, PENDING, ACTIVE }
    private enum class XState { IDLE, PENDING, ACTIVE }
    private data class PendingLetter(val keyCode: Int, val downTime: Long, val longPressMs: Long)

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
    private val ownedKeys = mutableSetOf<Int>()
    private val repeatingBackspaces = mutableSetOf<Int>()
    private val repeatingDirections = mutableMapOf<Int, XFnAction>()

    fun onKeyDown(
        keyCode: Int,
        eventTime: Long,
        repeatCount: Int = 0,
        compositionEmpty: Boolean = true,
        config: Config = Config(),
    ): Result {
        if (repeatCount > 0) {
            repeatingDirections[keyCode]?.let { return Result(true, listOf(Action.XCommand(it))) }
            return if (keyCode in repeatingBackspaces) Result(true, listOf(Action.Backspace))
            else Result(keyCode in ownedKeys)
        }

        val actions = mutableListOf<Action>()
        settleOrdinaryAsShort(actions)

        if (zState != ZState.IDLE) {
            zState = ZState.ACTIVE
            val action = when (keyCode) {
                KeyEvent.KEYCODE_SPACE -> Action.ToggleMode
                KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> Action.LiteralNewline
                KeyEvent.KEYCODE_DEL -> Action.Backspace
                else -> activeZCharacters[keyCode]?.let { Action.FnCharacter(it, keyCode) }
            }
            if (action != null) {
                ownedKeys += keyCode
                if (action == Action.Backspace) repeatingBackspaces += keyCode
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
            pendingLetter = PendingLetter(keyCode, eventTime, config.ordinaryLongPressMs)
            ownedKeys += keyCode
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
            if (action == Action.Backspace) repeatingBackspaces += keyCode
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
            if (pendingLetter?.keyCode == keyCode) pendingLetter = null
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
            val char = ('a'.code + keyCode - KeyEvent.KEYCODE_A).toChar()
            return Result(true, listOf(Action.Letter(char, eventTime - pending.downTime >= pending.longPressMs)))
        }
        return Result(true)
    }

    fun cancelAll(): List<Action> {
        zState = ZState.IDLE
        zDownTime = 0L
        pendingLetter = null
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

    private fun settleOrdinaryAsShort(actions: MutableList<Action>) {
        val pending = pendingLetter ?: return
        pendingLetter = null
        val char = ('a'.code + pending.keyCode - KeyEvent.KEYCODE_A).toChar()
        actions += Action.Letter(char, false)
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
