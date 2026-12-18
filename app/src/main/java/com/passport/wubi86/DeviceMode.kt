package com.passport.wubi86

/**
 * Which phone the keyboard runs on. The P26 has only letters, Space, Enter and Backspace, so the
 * bar carries Shift, punctuation and @123. The Titan 2 Elite has Shift, Alt and Sym on its keyboard
 * and a small screen, so the bar is only the candidate row.
 */
enum class DeviceMode(val label: Int) {
    P26(R.string.device_p26),
    TITAN(R.string.device_titan);

    companion object {
        /** The mode to start with on a phone whose `Build.MODEL` is [model]. */
        fun suggestFor(model: String?): DeviceMode =
            if (model?.startsWith("Titan_2") == true || model?.startsWith("Titan 2") == true) TITAN else P26
    }
}
