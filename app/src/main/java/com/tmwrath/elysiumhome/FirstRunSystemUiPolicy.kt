package com.tmwrath.elysiumhome

object FirstRunSystemUiPolicy {
    fun useImmersiveMode(
        introVisible: Boolean,
        launcherImmersiveEnabled: Boolean,
    ): Boolean = introVisible || launcherImmersiveEnabled
}
