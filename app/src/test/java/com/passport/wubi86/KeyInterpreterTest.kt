package com.passport.wubi86

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyInterpreterTest {
    @Test
    fun shortAndLongZAreResolvedOnlyOnRelease() {
        val short = KeyInterpreter()
        assertEquals(
            listOf(KeyInterpreter.Action.FnHint(FnMap.hint(FnMap.characters))),
            short.onKeyDown(KeyEvent.KEYCODE_Z, 0).actions,
        )
        assertEquals(
            listOf(KeyInterpreter.Action.FnHint(null), KeyInterpreter.Action.Letter('z', false)),
            short.onKeyUp(KeyEvent.KEYCODE_Z, 999).actions,
        )

        val long = KeyInterpreter()
        long.onKeyDown(KeyEvent.KEYCODE_Z, 0)
        assertEquals(
            listOf(KeyInterpreter.Action.FnHint(null), KeyInterpreter.Action.Letter('z', true)),
            long.onKeyUp(KeyEvent.KEYCODE_Z, 1000).actions,
        )
    }

    @Test
    fun zHeldBeyondThresholdThenQStillOnlyProducesOne() {
        val keys = KeyInterpreter()
        keys.onKeyDown(KeyEvent.KEYCODE_Z, 0)
        assertEquals(listOf(KeyInterpreter.Action.FnCharacter("1", KeyEvent.KEYCODE_Q)), keys.onKeyDown(KeyEvent.KEYCODE_Q, 1500).actions)
        assertTrue(keys.onKeyUp(KeyEvent.KEYCODE_Q, 1510).actions.isEmpty())
        assertEquals(listOf(KeyInterpreter.Action.FnHint(null)), keys.onKeyUp(KeyEvent.KEYCODE_Z, 1600).actions)
    }

    @Test
    fun customZOutputMatchesHintAndChangesOnNextPress() {
        var outputs = FnMap.characters + (KeyEvent.KEYCODE_Q to "👩‍💻")
        val keys = KeyInterpreter { outputs }
        val hint = keys.onKeyDown(KeyEvent.KEYCODE_Z, 0).actions.single() as KeyInterpreter.Action.FnHint
        assertTrue(hint.text.orEmpty().startsWith("Q👩‍💻 W2"))

        outputs = FnMap.characters + (KeyEvent.KEYCODE_Q to "→")
        assertEquals(listOf(KeyInterpreter.Action.FnCharacter("👩‍💻", KeyEvent.KEYCODE_Q)), keys.onKeyDown(KeyEvent.KEYCODE_Q, 20).actions)
        keys.onKeyUp(KeyEvent.KEYCODE_Q, 30)
        keys.onKeyUp(KeyEvent.KEYCODE_Z, 40)

        keys.onKeyDown(KeyEvent.KEYCODE_Z, 50)
        assertEquals(listOf(KeyInterpreter.Action.FnCharacter("→", KeyEvent.KEYCODE_Q)), keys.onKeyDown(KeyEvent.KEYCODE_Q, 60).actions)
        assertEquals(listOf(KeyInterpreter.Action.ToggleMode), keys.onKeyDown(KeyEvent.KEYCODE_SPACE, 70).actions)
        assertEquals(listOf(KeyInterpreter.Action.LiteralNewline), keys.onKeyDown(KeyEvent.KEYCODE_ENTER, 80).actions)
        assertEquals(listOf(KeyInterpreter.Action.FnBackspace), keys.onKeyDown(KeyEvent.KEYCODE_DEL, 90).actions)
    }

    @Test
    fun reverseFnReleaseOrderDoesNotLeakLetter() {
        val keys = KeyInterpreter()
        keys.onKeyDown(KeyEvent.KEYCODE_Z, 0)
        keys.onKeyDown(KeyEvent.KEYCODE_Q, 10)
        assertEquals(listOf(KeyInterpreter.Action.FnHint(null)), keys.onKeyUp(KeyEvent.KEYCODE_Z, 20).actions)
        assertTrue(keys.onKeyUp(KeyEvent.KEYCODE_Q, 30).actions.isEmpty())
    }

    @Test
    fun ordinaryRolloverSettlesPreviousLetterAsShort() {
        val keys = KeyInterpreter()
        keys.onKeyDown(KeyEvent.KEYCODE_A, 0)
        assertEquals(listOf(KeyInterpreter.Action.Letter('a', false)), keys.onKeyDown(KeyEvent.KEYCODE_B, 200).actions)
        assertTrue(keys.onKeyUp(KeyEvent.KEYCODE_A, 300).actions.isEmpty())
        assertEquals(listOf(KeyInterpreter.Action.Letter('b', true)), keys.onKeyUp(KeyEvent.KEYCODE_B, 700).actions)
    }

    @Test
    fun onlyBackspaceRepeats() {
        val keys = KeyInterpreter()
        keys.onKeyDown(KeyEvent.KEYCODE_A, 0)
        assertTrue(keys.onKeyDown(KeyEvent.KEYCODE_A, 600, repeatCount = 1).actions.isEmpty())
        keys.onKeyUp(KeyEvent.KEYCODE_A, 700)

        keys.onKeyDown(KeyEvent.KEYCODE_DEL, 1000)
        assertEquals(listOf(KeyInterpreter.Action.Backspace), keys.onKeyDown(KeyEvent.KEYCODE_DEL, 1050, 1).actions)
        assertFalse(keys.onKeyUp(KeyEvent.KEYCODE_F1, 1100).consumed)
    }

    @Test
    fun zBackspaceIsFnBackspaceAndRepeatsAsOne() {
        val keys = KeyInterpreter()
        keys.onKeyDown(KeyEvent.KEYCODE_Z, 0)
        assertEquals(listOf(KeyInterpreter.Action.FnBackspace), keys.onKeyDown(KeyEvent.KEYCODE_DEL, 50).actions)
        assertEquals(listOf(KeyInterpreter.Action.FnBackspace), keys.onKeyDown(KeyEvent.KEYCODE_DEL, 600, 1).actions)
        assertEquals(listOf(KeyInterpreter.Action.FnBackspace), keys.onKeyDown(KeyEvent.KEYCODE_DEL, 650, 2).actions)
        assertTrue(keys.onKeyUp(KeyEvent.KEYCODE_DEL, 700).actions.isEmpty())
        assertEquals(listOf(KeyInterpreter.Action.FnHint(null)), keys.onKeyUp(KeyEvent.KEYCODE_Z, 750).actions)

        keys.onKeyDown(KeyEvent.KEYCODE_DEL, 1000)
        assertEquals(listOf(KeyInterpreter.Action.Backspace), keys.onKeyDown(KeyEvent.KEYCODE_DEL, 1050, 1).actions)
    }

    @Test
    fun xChordBeforeGuardRemainsOrdinaryLetters() {
        val keys = KeyInterpreter()
        val config = KeyInterpreter.Config(xFnHoldMs = 250)
        assertEquals(
            listOf(KeyInterpreter.Action.ArmXHint(1, 250)),
            keys.onKeyDown(KeyEvent.KEYCODE_X, 0, config = config).actions,
        )
        assertEquals(
            listOf(KeyInterpreter.Action.Letter('x', false)),
            keys.onKeyDown(KeyEvent.KEYCODE_A, 249, compositionEmpty = true, config = config).actions,
        )
        assertTrue(keys.onKeyUp(KeyEvent.KEYCODE_X, 255).actions.isEmpty())
        assertEquals(
            listOf(KeyInterpreter.Action.Letter('a', false)),
            keys.onKeyUp(KeyEvent.KEYCODE_A, 260).actions,
        )
    }

    @Test
    fun xAloneKeepsOrdinaryLowercaseAndUppercaseBehavior() {
        val short = KeyInterpreter()
        short.onKeyDown(KeyEvent.KEYCODE_X, 0)
        assertEquals(
            listOf(KeyInterpreter.Action.Letter('x', false)),
            short.onKeyUp(KeyEvent.KEYCODE_X, 449).actions,
        )

        val long = KeyInterpreter()
        long.onKeyDown(KeyEvent.KEYCODE_X, 0)
        assertEquals(
            listOf(KeyInterpreter.Action.Letter('x', true)),
            long.onKeyUp(KeyEvent.KEYCODE_X, 450).actions,
        )
    }

    @Test
    fun xChordAtGuardRunsCommandWithoutLetters() {
        val keys = KeyInterpreter()
        val config = KeyInterpreter.Config(xFnHoldMs = 250)
        keys.onKeyDown(KeyEvent.KEYCODE_X, 0, config = config)
        assertEquals(
            listOf(
                KeyInterpreter.Action.XHint(true),
                KeyInterpreter.Action.XCommand(XFnAction.SELECT_ALL),
            ),
            keys.onKeyDown(KeyEvent.KEYCODE_A, 250, compositionEmpty = true, config = config).actions,
        )
        assertEquals(
            listOf(KeyInterpreter.Action.XHint(false)),
            keys.onKeyUp(KeyEvent.KEYCODE_X, 300).actions,
        )
        assertTrue(keys.onKeyUp(KeyEvent.KEYCODE_A, 310).actions.isEmpty())
    }

    @Test
    fun nonEmptyCompositionDisablesXLayer() {
        val keys = KeyInterpreter()
        val config = KeyInterpreter.Config(xFnHoldMs = 250)
        keys.onKeyDown(KeyEvent.KEYCODE_X, 0, config = config)
        assertEquals(
            listOf(KeyInterpreter.Action.Letter('x', false)),
            keys.onKeyDown(KeyEvent.KEYCODE_C, 400, compositionEmpty = false, config = config).actions,
        )
        keys.onKeyUp(KeyEvent.KEYCODE_X, 410)
        assertEquals(
            listOf(KeyInterpreter.Action.Letter('c', false)),
            keys.onKeyUp(KeyEvent.KEYCODE_C, 420).actions,
        )
    }

    @Test
    fun disabledXLayerAlwaysTypesLetters() {
        val keys = KeyInterpreter()
        val config = KeyInterpreter.Config(xFnHoldMs = 150, xLayerEnabled = false)
        assertTrue(keys.onKeyDown(KeyEvent.KEYCODE_X, 0, config = config).actions.isEmpty())
        assertEquals(
            listOf(KeyInterpreter.Action.Letter('x', false)),
            keys.onKeyDown(KeyEvent.KEYCODE_V, 500, compositionEmpty = true, config = config).actions,
        )
    }

    @Test
    fun xDirectionRepeatsUntilEitherKeyIsReleased() {
        val keys = KeyInterpreter()
        keys.onKeyDown(KeyEvent.KEYCODE_X, 0)
        assertEquals(
            listOf(
                KeyInterpreter.Action.XHint(true),
                KeyInterpreter.Action.XCommand(XFnAction.LEFT),
            ),
            keys.onKeyDown(KeyEvent.KEYCODE_J, 300).actions,
        )
        assertEquals(
            listOf(KeyInterpreter.Action.XCommand(XFnAction.LEFT)),
            keys.onKeyDown(KeyEvent.KEYCODE_J, 350, repeatCount = 1).actions,
        )
        assertEquals(listOf(KeyInterpreter.Action.XHint(false)), keys.onKeyUp(KeyEvent.KEYCODE_X, 400).actions)
        assertTrue(keys.onKeyDown(KeyEvent.KEYCODE_J, 450, repeatCount = 2).actions.isEmpty())
        assertTrue(keys.onKeyUp(KeyEvent.KEYCODE_J, 460).consumed)
    }

    @Test
    fun xHintTimeoutIsBoundToCurrentPress() {
        val keys = KeyInterpreter()
        keys.onKeyDown(KeyEvent.KEYCODE_X, 0)
        keys.onKeyUp(KeyEvent.KEYCODE_X, 100)
        keys.onKeyDown(KeyEvent.KEYCODE_X, 200)
        assertFalse(keys.onXHintTimeout(1, compositionEmpty = true).consumed)
        assertEquals(
            listOf(KeyInterpreter.Action.XHint(true)),
            keys.onXHintTimeout(2, compositionEmpty = true).actions,
        )
    }

    @Test
    fun zStillOwnsXAndOutputsOpeningParenthesis() {
        val keys = KeyInterpreter()
        keys.onKeyDown(KeyEvent.KEYCODE_Z, 0)
        assertEquals(
            listOf(KeyInterpreter.Action.FnCharacter("(", KeyEvent.KEYCODE_X)),
            keys.onKeyDown(KeyEvent.KEYCODE_X, 10).actions,
        )
        assertTrue(keys.onKeyUp(KeyEvent.KEYCODE_X, 20).actions.isEmpty())
        assertEquals(listOf(KeyInterpreter.Action.FnHint(null)), keys.onKeyUp(KeyEvent.KEYCODE_Z, 30).actions)
    }

    @Test
    fun timingConfigurationIsCapturedAtKeyDown() {
        val keys = KeyInterpreter()
        val slow = KeyInterpreter.Config(ordinaryLongPressMs = 700, zLongPressMs = 1_500)
        keys.onKeyDown(KeyEvent.KEYCODE_A, 0, config = slow)
        assertEquals(
            listOf(KeyInterpreter.Action.Letter('a', false)),
            keys.onKeyUp(KeyEvent.KEYCODE_A, 600).actions,
        )
        keys.onKeyDown(KeyEvent.KEYCODE_Z, 1_000, config = slow)
        assertEquals(
            listOf(KeyInterpreter.Action.FnHint(null), KeyInterpreter.Action.Letter('z', false)),
            keys.onKeyUp(KeyEvent.KEYCODE_Z, 2_200).actions,
        )
    }

    @Test
    fun fnCharacterReportsThePressedKeyEvenWhenItsOutputIsCustomised() {
        val keys = KeyInterpreter { FnMap.characters + (KeyEvent.KEYCODE_W to "二") }
        keys.onKeyDown(KeyEvent.KEYCODE_Z, 0)
        assertEquals(
            listOf(KeyInterpreter.Action.FnCharacter("二", KeyEvent.KEYCODE_W)),
            keys.onKeyDown(KeyEvent.KEYCODE_W, 10).actions,
        )
        assertEquals(
            listOf(KeyInterpreter.Action.FnCharacter("0", KeyEvent.KEYCODE_P)),
            keys.onKeyDown(KeyEvent.KEYCODE_P, 20).actions,
        )
    }

    // ---- letters previewed on key-down (the 速成 profile while it composes) ----

    @Test
    fun previewedLetterShowsOnKeyDownArmsTheTimerAndSettlesOnRelease() {
        val keys = KeyInterpreter()
        assertEquals(
            listOf(KeyInterpreter.Action.LetterDown('a'), KeyInterpreter.Action.ArmLongPress(1, 450)),
            keys.onKeyDown(KeyEvent.KEYCODE_A, 0, previewLetters = true).actions,
        )
        assertEquals(
            listOf(KeyInterpreter.Action.Letter('a', false, previewed = true)),
            keys.onKeyUp(KeyEvent.KEYCODE_A, 100).actions,
        )
        assertFalse(keys.onLongPressTimeout(1).consumed)
    }

    @Test
    fun previewedLetterTurnsCapitalOnceAtTheTimeoutAndStaysCapital() {
        val keys = KeyInterpreter()
        keys.onKeyDown(KeyEvent.KEYCODE_A, 0, previewLetters = true)
        assertEquals(listOf(KeyInterpreter.Action.LetterLong('a')), keys.onLongPressTimeout(1).actions)
        assertFalse(keys.onLongPressTimeout(1).consumed)
        // A release reported a little early still keeps the capital that was shown.
        assertEquals(
            listOf(KeyInterpreter.Action.Letter('a', true, previewed = true)),
            keys.onKeyUp(KeyEvent.KEYCODE_A, 440).actions,
        )
    }

    @Test
    fun previewedLetterReleasedAfterTheLongPressTimeIsACapitalEvenBeforeTheTimerRuns() {
        val keys = KeyInterpreter()
        keys.onKeyDown(KeyEvent.KEYCODE_A, 0, previewLetters = true)
        assertEquals(
            listOf(KeyInterpreter.Action.Letter('a', true, previewed = true)),
            keys.onKeyUp(KeyEvent.KEYCODE_A, 450).actions,
        )
    }

    @Test
    fun longPressTimeoutIsBoundToCurrentPress() {
        val keys = KeyInterpreter()
        keys.onKeyDown(KeyEvent.KEYCODE_A, 0, previewLetters = true)
        keys.onKeyUp(KeyEvent.KEYCODE_A, 50)
        assertEquals(
            listOf(KeyInterpreter.Action.LetterDown('b'), KeyInterpreter.Action.ArmLongPress(2, 450)),
            keys.onKeyDown(KeyEvent.KEYCODE_B, 100, previewLetters = true).actions,
        )
        assertFalse(keys.onLongPressTimeout(1).consumed)
        assertEquals(listOf(KeyInterpreter.Action.LetterLong('b')), keys.onLongPressTimeout(2).actions)
    }

    @Test
    fun previewedRolloverSettlesThePreviousLetterInTheCaseItWasShown() {
        val keys = KeyInterpreter()
        keys.onKeyDown(KeyEvent.KEYCODE_A, 0, previewLetters = true)
        assertEquals(
            listOf(
                KeyInterpreter.Action.Letter('a', false, previewed = true),
                KeyInterpreter.Action.LetterDown('b'),
                KeyInterpreter.Action.ArmLongPress(2, 450),
            ),
            keys.onKeyDown(KeyEvent.KEYCODE_B, 100, previewLetters = true).actions,
        )
        assertTrue(keys.onKeyUp(KeyEvent.KEYCODE_A, 120).actions.isEmpty())
        assertFalse(keys.onLongPressTimeout(1).consumed)

        val long = KeyInterpreter()
        long.onKeyDown(KeyEvent.KEYCODE_A, 0, previewLetters = true)
        long.onLongPressTimeout(1)
        assertEquals(
            KeyInterpreter.Action.Letter('a', true, previewed = true),
            long.onKeyDown(KeyEvent.KEYCODE_B, 600, previewLetters = true).actions.first(),
        )
    }

    @Test
    fun previewedLetterIsSettledBeforeOtherKeys() {
        val keys = KeyInterpreter()
        keys.onKeyDown(KeyEvent.KEYCODE_A, 0, previewLetters = true)
        assertEquals(
            listOf(KeyInterpreter.Action.Letter('a', false, previewed = true), KeyInterpreter.Action.Backspace),
            keys.onKeyDown(KeyEvent.KEYCODE_DEL, 50, previewLetters = true).actions,
        )
        keys.onKeyDown(KeyEvent.KEYCODE_B, 100, previewLetters = true)
        assertEquals(
            listOf(
                KeyInterpreter.Action.Letter('b', false, previewed = true),
                KeyInterpreter.Action.FnHint(FnMap.hint(FnMap.characters)),
            ),
            keys.onKeyDown(KeyEvent.KEYCODE_Z, 150, previewLetters = true).actions,
        )
    }

    @Test
    fun cancelledPreviewedLetterIsTakenBack() {
        val keys = KeyInterpreter()
        keys.onKeyDown(KeyEvent.KEYCODE_A, 0, previewLetters = true)
        assertEquals(
            listOf(KeyInterpreter.Action.LetterCancelled('a')),
            keys.onKeyUp(KeyEvent.KEYCODE_A, 50, canceled = true).actions,
        )
        assertFalse(keys.onLongPressTimeout(1).consumed)

        val plain = KeyInterpreter()
        plain.onKeyDown(KeyEvent.KEYCODE_A, 0)
        assertTrue(plain.onKeyUp(KeyEvent.KEYCODE_A, 50, canceled = true).actions.isEmpty())
    }

    @Test
    fun repeatsOfAPreviewedLetterAddNothing() {
        val keys = KeyInterpreter()
        keys.onKeyDown(KeyEvent.KEYCODE_A, 0, previewLetters = true)
        assertTrue(keys.onKeyDown(KeyEvent.KEYCODE_A, 500, repeatCount = 1, previewLetters = true).actions.isEmpty())
        assertEquals(listOf(KeyInterpreter.Action.LetterLong('a')), keys.onLongPressTimeout(1).actions)
    }

    @Test
    fun cancelAllDisarmsThePreviewedLetter() {
        val keys = KeyInterpreter()
        keys.onKeyDown(KeyEvent.KEYCODE_A, 0, previewLetters = true)
        keys.cancelAll()
        assertFalse(keys.onLongPressTimeout(1).consumed)
        assertFalse(keys.onKeyUp(KeyEvent.KEYCODE_A, 600).consumed)
    }

    @Test
    fun zAndXAreNeverPreviewed() {
        val keys = KeyInterpreter()
        assertEquals(
            listOf(KeyInterpreter.Action.FnHint(FnMap.hint(FnMap.characters))),
            keys.onKeyDown(KeyEvent.KEYCODE_Z, 0, previewLetters = true).actions,
        )
        assertEquals(
            listOf(KeyInterpreter.Action.FnHint(null), KeyInterpreter.Action.Letter('z', false)),
            keys.onKeyUp(KeyEvent.KEYCODE_Z, 40).actions,
        )
        assertEquals(
            listOf(KeyInterpreter.Action.ArmXHint(1, 250)),
            keys.onKeyDown(KeyEvent.KEYCODE_X, 100, compositionEmpty = false, previewLetters = true).actions,
        )
        assertEquals(listOf(KeyInterpreter.Action.Letter('x', false)), keys.onKeyUp(KeyEvent.KEYCODE_X, 140).actions)
    }
}
