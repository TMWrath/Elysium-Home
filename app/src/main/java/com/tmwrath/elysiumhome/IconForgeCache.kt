package com.tmwrath.elysiumhome

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import java.io.File

/**
 * Bounded in-memory + on-disk cache for forged icon bitmaps — docs/ICON_FORGE_MASTER_PLAN.md §5.
 *
 * Process-scoped singleton, deliberately not an Activity field: this launcher Activity is
 * recreated on every rotation/multi-window change (no android:configChanges), and a per-Activity
 * cache would go cold each time while a lingering `loadApps()` worker from the destroyed instance
 * wrote into a dead map.
 *
 * Eviction never recycles bitmaps — evicted entries may still be live inside a BitmapDrawable on
 * an AppEntry or an ImageView; GC reclaims them once nothing draws them. Disk writes go through a
 * temp file + rename so a concurrent reader (or a crash mid-write) can never observe a torn PNG.
 * Invalidation is per-package by [IconForgeKeys]' injective filename prefix; theme/mode/style
 * changes are lazy misses via the cache key instead (old entries age out by the LRU sweeps).
 */
class IconForgeCache private constructor(private val dir: File) {
    /** Shared per-source fingerprint memo — invalidated together with this cache's entries. */
    val fingerprints = IconSourceFingerprintMemo()

    private val memory = object : LruCache<String, Bitmap>(MEMORY_BUDGET_BYTES) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.allocationByteCount
    }
    private val diskLock = Any()
    // Approximate on-disk entry count so every put doesn't listFiles(); -1 = recount on next put.
    private var diskCount = -1

    fun get(key: String): Bitmap? {
        memory.get(key)?.let { return it }
        val file = File(dir, IconForgeKeys.diskFileName(key))
        val bmp = synchronized(diskLock) {
            if (!file.exists()) return null
            runCatching { BitmapFactory.decodeFile(file.absolutePath) }.getOrNull()
                ?: run { file.delete(); return null } // torn/corrupt entry: drop it, re-forge
        }
        file.setLastModified(System.currentTimeMillis())
        memory.put(key, bmp)
        return bmp
    }

    fun put(key: String, bitmap: Bitmap) {
        memory.put(key, bitmap)
        synchronized(diskLock) {
            if (!dir.isDirectory && !dir.mkdirs()) return
            val file = File(dir, IconForgeKeys.diskFileName(key))
            if (file.exists()) return
            val tmp = File(dir, "${file.name}.tmp")
            val written = runCatching {
                tmp.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }.getOrDefault(false)
            if (!written || !tmp.renameTo(file)) {
                tmp.delete()
                return
            }
            if (diskCount >= 0) diskCount++
            sweepLocked()
        }
    }

    /**
     * Targeted invalidation for one package (app updated/removed): drops its in-memory entries,
     * fingerprint memos, and disk files. Disk deletion lists a directory — call off the main
     * thread (loadApps()'s worker drains pending invalidations before resolving).
     */
    fun invalidatePackage(packageName: String) {
        memory.snapshot().keys
            .filter { IconForgeKeys.packageOf(it) == packageName }
            .forEach { memory.remove(it) }
        fingerprints.invalidatePackage(packageName)
        val prefix = IconForgeKeys.packageDiskPrefix(packageName)
        synchronized(diskLock) {
            dir.listFiles()?.filter { it.name.startsWith(prefix) }?.forEach { it.delete() }
            diskCount = -1
        }
    }

    /** Bounds the disk cache by entry count, evicting least-recently-used (oldest lastModified) first. */
    private fun sweepLocked() {
        if (diskCount < 0) diskCount = dir.listFiles()?.size ?: 0
        if (diskCount <= DISK_MAX_FILES) return
        val files = dir.listFiles() ?: return
        files.sortedBy { it.lastModified() }
            .take((files.size - DISK_SWEEP_TO_FILES).coerceAtLeast(0))
            .forEach { it.delete() }
        diskCount = DISK_SWEEP_TO_FILES
    }

    companion object {
        // 64-192px ARGB icons are 16-144KB each; 6MB comfortably holds a full Pi-sized app list
        // without pressuring the launcher heap.
        private const val MEMORY_BUDGET_BYTES = 6 * 1024 * 1024
        private const val DISK_MAX_FILES = 512
        private const val DISK_SWEEP_TO_FILES = 448

        @Volatile
        private var instance: IconForgeCache? = null

        fun get(context: Context): IconForgeCache =
            instance ?: synchronized(this) {
                instance ?: IconForgeCache(File(context.applicationContext.filesDir, "icon_forge_cache"))
                    .also { instance = it }
            }
    }
}
