package com.passport.wubi86

import android.content.res.Configuration

enum class ThemeMode(val label: Int) {
    SYSTEM(R.string.theme_system),
    LIGHT(R.string.theme_light),
    DARK(R.string.theme_dark);

    fun isDark(configuration: Configuration): Boolean = when (this) {
        SYSTEM -> (configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        LIGHT -> false
        DARK -> true
    }

    fun activityStyle(configuration: Configuration): Int =
        if (isDark(configuration)) R.style.AppThemeDark else R.style.AppThemeLight
}
