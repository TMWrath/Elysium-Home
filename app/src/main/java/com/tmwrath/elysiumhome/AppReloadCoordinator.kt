package com.tmwrath.elysiumhome

/**
 * Coalesces bursty app-list refresh requests into at most one active scan and one follow-up scan.
 * Android can emit a large burst of package/configuration broadcasts; launching a full icon scan
 * for every broadcast creates overlapping bitmap work and stale UI rebuilds.
 */
class AppReloadCoordinator {
    private var running = false
    private var pending = false

    @Synchronized
    fun requestReload(): Boolean {
        if (running) {
            pending = true
            return false
        }
        running = true
        return true
    }

    @Synchronized
    fun completeReload(): Boolean {
        if (pending) {
            pending = false
            return true
        }
        running = false
        return false
    }
}
