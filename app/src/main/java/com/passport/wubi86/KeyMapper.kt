package com.passport.wubi86

import android.view.KeyEvent

object KeyMapper {
    fun logicalKey(event: KeyEvent): Int {
        // Keep device-specific corrections here after recording Passport evidence.
        return event.keyCode
    }
}
