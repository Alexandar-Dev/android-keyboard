package org.futo.inputmethod.latin.uix.alex

import org.futo.inputmethod.latin.R
import org.futo.inputmethod.latin.uix.settings.UserSetting
import org.futo.inputmethod.latin.uix.settings.UserSettingsMenu

// alex: Dijagnostika - posebna sekcija na glavnom meniju (pre Payment). Typing log (ranije "swipe log" u Swipe meniju).
val DiagnosticsMenu = UserSettingsMenu(
    title = R.string.alex_swipe_diagnostics_title,
    navPath = "alex_diagnostics",
    registerNavPath = true,
    settings = listOf(
        UserSetting(name = R.string.alex_swipe_log) { SwipeLogSettings() },
    )
)
