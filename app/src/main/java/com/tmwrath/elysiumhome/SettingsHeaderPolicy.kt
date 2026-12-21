package com.tmwrath.elysiumhome

enum class SettingsHeaderAction {
    BACK_BUTTON,
    DONE
}

object SettingsHeaderPolicy {
    fun actionFor(backLabel: String): SettingsHeaderAction =
        if (backLabel == "Done") SettingsHeaderAction.DONE else SettingsHeaderAction.BACK_BUTTON
}
