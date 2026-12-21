package com.tmwrath.elysiumhome

import java.security.MessageDigest

/**
 * Deterministic Icon Forge cache-key and disk-name derivation — docs/ICON_FORGE_MASTER_PLAN.md §5.
 * Pure string/digest work with no Android types so the "key changes when, and only when, an input
 * changes" contract is JVM unit-tested directly.
 *
 * Key shape: `componentKey|src:<hash>|<treatment>|<recipeSignature>|<sizePx>` — every §5 input is
 * a segment, so a source-icon change (app update), treatment change, theme change ([IconForgeRecipe]
 * signature), or render-size change each miss lazily instead of needing an explicit wipe.
 *
 * Disk names start with a fixed-length SHA-1 prefix of the package name (injective, unlike any
 * character-sanitizing scheme, so prefix-deleting one package's files can never touch another's),
 * followed by the SHA-1 of the full key.
 */
object IconForgeKeys {
    private const val PACKAGE_PREFIX_LENGTH = 16

    fun cacheKey(
        componentKey: String,
        sourceHash: String,
        treatment: String,
        recipeSignature: String,
        sizePx: Int
    ): String = "$componentKey|src:$sourceHash|$treatment|$recipeSignature|$sizePx"

    /** The owning package of a [cacheKey] — component keys are `package/class`. */
    fun packageOf(cacheKey: String): String = cacheKey.substringBefore('|').substringBefore('/')

    /** Fixed-length, injective-per-package disk filename prefix used for targeted invalidation. */
    fun packageDiskPrefix(packageName: String): String =
        sha1Hex(packageName).substring(0, PACKAGE_PREFIX_LENGTH)

    fun diskFileName(cacheKey: String): String =
        "${packageDiskPrefix(packageOf(cacheKey))}-${sha1Hex(cacheKey)}.png"

    fun sha1Hex(value: String): String {
        val digest = MessageDigest.getInstance("SHA-1").digest(value.toByteArray(Charsets.UTF_8))
        return buildString(digest.size * 2) {
            digest.forEach { append("%02x".format(it)) }
        }
    }
}

/**
 * Memoizes per-component source-icon fingerprints so a `loadApps()` re-scan (every package
 * broadcast triggers one) doesn't redraw-and-CRC hundreds of icons on Pi-class hardware. Keyed by
 * the APK's on-disk timestamp: an app update changes the stamp, forcing exactly that app's
 * fingerprint (and therefore its cache key) to be recomputed. Safe from both `loadApps()`'s
 * background thread and the main-thread Theme > Icons preview.
 */
class IconSourceFingerprintMemo {
    private data class Memo(val sourceStamp: Long, val hash: String)

    private val entries = HashMap<String, Memo>()

    @Synchronized
    fun hashFor(componentKey: String, sourceStamp: Long, compute: () -> String?): String? {
        entries[componentKey]?.takeIf { it.sourceStamp == sourceStamp }?.let { return it.hash }
        val computed = compute() ?: return null
        entries[componentKey] = Memo(sourceStamp, computed)
        return computed
    }

    @Synchronized
    fun invalidatePackage(packageName: String) {
        entries.keys.removeAll { it.substringBefore('/') == packageName }
    }
}
