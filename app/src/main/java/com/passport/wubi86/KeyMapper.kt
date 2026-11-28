package com.passport.wubi86

import android.util.Log
import android.view.KeyEvent

object KeyMapper {
    fun logicalKey(event: KeyEvent): Int {
        // Keep device-specific corrections here after recording Passport evidence.
        return event.keyCode
    }

    fun log(event: KeyEvent) {
        val actionName = when (event.action) {
            KeyEvent.ACTION_DOWN -> "DOWN"
            KeyEvent.ACTION_UP -> "UP"
            KeyEvent.ACTION_MULTIPLE -> "MULTIPLE"
            else -> event.action.toString()
        }
        Log.d(
            "PassportKey",
            "action=$actionName keyCode=${KeyEvent.keyCodeToString(event.keyCode)} " +
                "scanCode=${event.scanCode} deviceId=${event.deviceId} repeat=${event.repeatCount} " +
                "meta=${event.metaState} down=${event.downTime} time=${event.eventTime} canceled=${event.isCanceled}",
        )
    }
}
