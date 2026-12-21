package com.tmwrath.elysiumhome

/**
 * How onboarding completion should ask for the default-Home role.
 * ROLE_MANAGER uses Android's RoleManager request (API 29+); HOME_SETTINGS is the compatible
 * fallback for older releases and OEM builds where the HOME role is unavailable; NONE when
 * Elysium already holds the role — prompting then would be pure noise.
 */
enum class DefaultHomeRequest { NONE, ROLE_MANAGER, HOME_SETTINGS }

object DefaultHomeRequestPolicy {
    fun choose(sdkInt: Int, elysiumIsDefault: Boolean, roleAvailable: Boolean): DefaultHomeRequest = when {
        elysiumIsDefault -> DefaultHomeRequest.NONE
        sdkInt >= 29 && roleAvailable -> DefaultHomeRequest.ROLE_MANAGER // Build.VERSION_CODES.Q
        else -> DefaultHomeRequest.HOME_SETTINGS
    }
}
