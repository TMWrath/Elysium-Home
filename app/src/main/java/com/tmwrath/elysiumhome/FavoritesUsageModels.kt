package com.tmwrath.elysiumhome

import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper

/**
 * Usage-adaptive Favorites-bar ordering.
 *
 * The Favorites bar (pref `favorites_bar_items`) stores a *manual* order that is the user's own
 * arrangement (via long-press → Move item). That manual list stays the source of truth for
 * membership and is the deterministic tie-break / canonical fallback for display. On top of it we
 * learn per-favorite launch counts so frequently-used favorites drift toward the LEFT, without ever
 * adding or removing an item.
 *
 * This file is split in two:
 *  - [FavoritesUsageData] — the pure, Android-free model: counts, the eligibility/level rules, the
 *    ranking, bounds/decay, and the string codec. All of it is unit-testable on the JVM.
 *  - [FavoritesUsageStore] — a process-scoped singleton that wraps [FavoritesUsageData] with the
 *    launcher's `elysium_home` SharedPreferences and debounced persistence. MainActivity and the
 *    (same-process) SidebladeService both funnel their central launch path through it, so a launch
 *    from any surface that shares that path is counted exactly once.
 */

/**
 * Immutable snapshot of per-favorite launch counts, keyed by favorites-bar item key
 * ("app:<flattened-component>"). Pure logic — no Android types — so the jitter-avoidance rules
 * (threshold + bucket levels), the ranking (level desc, then original manual index), and the
 * bounds/decay can be exercised by strict JVM tests.
 */
data class FavoritesUsageData(val counts: Map<String, Int>) {

    /** Successful launches counted for [key] so far (0 when never launched or unknown). */
    fun countFor(key: String): Int = counts[key]?.coerceAtLeast(0) ?: 0

    /**
     * The usage "level" that actually drives ordering. Below [MIN_LAUNCHES] the level is 0 — the
     * same as an app that was never launched — so one or two accidental launches can never reshuffle
     * the bar. At and above the threshold the level is the count divided by [LEVEL_DIVISOR], which
     * buckets counts so a single extra launch only rarely crosses a bucket boundary (hysteresis).
     */
    fun levelFor(key: String): Int {
        val c = countFor(key)
        return if (c < MIN_LAUNCHES) 0 else c / LEVEL_DIVISOR
    }

    /**
     * Records one successful launch of [key], returning a new snapshot. Counts are bounded: once the
     * bumped count reaches [MAX_COUNT] every count is halved (integer division). Halving is
     * deterministic and preserves relative order, so learned data can never grow without bound yet
     * the leader stays the leader.
     */
    fun recordLaunch(key: String): FavoritesUsageData {
        if (key.isBlank()) return this
        val next = countFor(key) + 1
        val bumped = counts + (key to next)
        return if (next >= MAX_COUNT) FavoritesUsageData(bumped.mapValues { it.value / 2 })
        else FavoritesUsageData(bumped)
    }

    /**
     * Reorders [manualKeys] (the current favorites membership, in the user's manual order) by usage:
     * higher level first, ties broken by original manual index. The result is always a permutation of
     * the input — never adds, drops, or duplicates a key — so membership and the "no duplicate/lost
     * item" guarantee are preserved regardless of what the learned data contains. When all levels are
     * equal (e.g. right after a reset, or below threshold) the manual order is returned unchanged.
     */
    fun rank(manualKeys: List<String>): List<String> =
        manualKeys.withIndex()
            .sortedWith(compareByDescending<IndexedValue<String>> { levelFor(it.value) }.thenBy { it.index })
            .map { it.value }

    /**
     * Drops learned counts for keys that are no longer favorites, keeping the persisted map bounded
     * to current membership. Uninstall/reinstall of an app that stays favorited is unaffected (its
     * key is still in membership), so its learning survives; removing an app from favorites discards
     * its learning, which is the intended semantic.
     */
    fun retainingOnly(validKeys: Set<String>): FavoritesUsageData {
        if (counts.keys.all { it in validKeys }) return this
        return FavoritesUsageData(counts.filterKeys { it in validKeys })
    }

    /** Serializes to a newline-separated `key\tcount` string for SharedPreferences. */
    fun encode(): String = counts.entries
        .filter { it.value > 0 }
        .joinToString("\n") { "${it.key}\t${it.value}" }

    companion object {
        /** Minimum successful launches before a favorite earns any ordering influence. */
        const val MIN_LAUNCHES = 3

        /** Counts are bucketed into levels of this size for hysteresis: level = count / divisor. */
        const val LEVEL_DIVISOR = 3

        /** Per-key ceiling; reaching it halves every count so data cannot grow forever. */
        const val MAX_COUNT = 300

        val EMPTY = FavoritesUsageData(emptyMap())

        /**
         * Parses [encode]'s format back into a snapshot. Robust to corruption: blank input, missing
         * or non-integer counts, negative/zero counts, and stray lines are all skipped rather than
         * throwing, so a mangled pref degrades to "less learned data", never a crash.
         */
        fun decode(raw: String?): FavoritesUsageData {
            if (raw.isNullOrBlank()) return EMPTY
            val parsed = LinkedHashMap<String, Int>()
            raw.split("\n").forEach { line ->
                val tab = line.lastIndexOf('\t')
                if (tab <= 0 || tab >= line.length - 1) return@forEach
                val key = line.substring(0, tab)
                if (!key.startsWith("app:")) return@forEach
                val count = line.substring(tab + 1).trim().toIntOrNull() ?: return@forEach
                if (count > 0) parsed[key] = count.coerceAtMost(MAX_COUNT)
            }
            return FavoritesUsageData(parsed)
        }
    }
}

/**
 * Process-scoped singleton holding the live [FavoritesUsageData] in memory and persisting it to the
 * launcher's `elysium_home` SharedPreferences with debounce. Because SidebladeService runs in the
 * same process and opens the same prefs name, both launcher surfaces share this one instance, so
 * their central launch paths accumulate into a single consistent count set.
 *
 * Hot paths never touch storage: [recordLaunch] mutates memory and schedules a debounced write;
 * [rank] reads memory only. Callers should [flush] on stop so a pending debounced write survives
 * process death.
 */
class FavoritesUsageStore private constructor(private val prefs: SharedPreferences) {

    @Volatile
    private var data: FavoritesUsageData = FavoritesUsageData.decode(prefs.getString(PREF_KEY, null))

    // The debounce handler is created lazily on the first launch record: reset/flush (which only ever
    // run after real launches or on stop) and rank never need the main Looper on their own, which also
    // keeps the persistence/codec paths exercisable in plain JVM tests without Robolectric.
    private val handler: Handler by lazy(LazyThreadSafetyMode.NONE) { Handler(Looper.getMainLooper()) }
    private val persistRunnable = Runnable { persistNow() }
    private var writePending = false

    /** Records one successful launch and schedules a debounced persist. Safe to call from the UI thread. */
    @Synchronized
    fun recordLaunch(key: String) {
        data = data.recordLaunch(key)
        handler.removeCallbacks(persistRunnable)
        handler.postDelayed(persistRunnable, PERSIST_DEBOUNCE_MS)
        writePending = true
    }

    /** Usage-adaptive order of [manualKeys]; pure read of in-memory state, no I/O. */
    @Synchronized
    fun rank(manualKeys: List<String>): List<String> = data.rank(manualKeys)

    /**
     * Clears all learned counts and immediately persists the empty state, so ranking falls straight
     * back to the manual/default order. Any pending debounced write is cancelled first.
     */
    @Synchronized
    fun reset() {
        data = FavoritesUsageData.EMPTY
        cancelPendingWrite()
        prefs.edit().remove(PREF_KEY).apply()
    }

    /**
     * Prunes learned counts down to the still-favorited [validKeys] and flushes any pending write.
     * Called on stop so membership changes don't leave orphaned counts and no debounced write is lost.
     */
    @Synchronized
    fun flush(validKeys: Set<String>) {
        data = data.retainingOnly(validKeys)
        cancelPendingWrite()
        persistNow()
    }

    private fun cancelPendingWrite() {
        if (writePending) {
            handler.removeCallbacks(persistRunnable)
            writePending = false
        }
    }

    private fun persistNow() {
        prefs.edit().putString(PREF_KEY, data.encode()).apply()
    }

    companion object {
        const val PREF_KEY = "favorites_usage_v1"
        private const val PERSIST_DEBOUNCE_MS = 1500L

        @Volatile
        private var instance: FavoritesUsageStore? = null

        /** The one store per process, backed by the shared `elysium_home` prefs. */
        fun get(context: Context): FavoritesUsageStore =
            instance ?: synchronized(this) {
                instance ?: FavoritesUsageStore(
                    context.applicationContext.getSharedPreferences("elysium_home", Context.MODE_PRIVATE)
                ).also { instance = it }
            }
    }
}
