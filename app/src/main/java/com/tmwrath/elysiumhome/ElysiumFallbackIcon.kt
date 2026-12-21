package com.tmwrath.elysiumhome

import java.util.Locale
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * The Android-free half of the dynamic Elysium fallback icon — the runtime replacement for the
 * retired bulk placeholder generator (`tools/icon_forge/generate_bundled_placeholder_icons.py`).
 *
 * Locked composition (tools/icon_forge/LAYER_METHOD_LOCK.md, as narrowed by Tyler for apps with no
 * supplied Elysium icon), rendered by [ElysiumFallbackIconRenderer]:
 *   1. the fixed matte base tile, unchanged;
 *   2. the fixed paint shape, recolored to an accent read from the app's own icon;
 *   3. exactly one white uppercase letter — the first letter of the app's display name.
 *
 * Everything here is pure string/number work over primitives so the two decisions that actually
 * carry product rules — which letter, which accent — are unit-tested on the JVM without a device.
 * The unit-test classpath has no working `android.graphics`, so the HSV math below is deliberately
 * hand-rolled rather than delegating to `android.graphics.Color`.
 */

/** Cache-key identity of the fallback treatment (fed to [IconForgeKeys.cacheKey]). */
object ElysiumFallbackIconSpec {
    /** Treatment segment — distinct from Icon Forge's "faithful" so the two never share entries. */
    const val TREATMENT: String = "elysium-fallback"

    /**
     * Bump when the composition or accent algorithm changes: it rides in the cache key, so old
     * bitmaps miss and re-render lazily instead of needing an explicit cache wipe.
     */
    const val VERSION: String = "v2-app-mark"

    /** Stand-in source hash for an app whose stock icon can't be fingerprinted — the fallback still renders. */
    const val NO_SOURCE_HASH: String = "nosrc"

    /**
     * The recipe-signature segment. The letter comes from the app label, which is *not* covered by
     * the key's source-icon hash, so a renamed app must re-render; the accent is derived purely
     * from the source pixels (already hashed) and the package name, so it needs no segment of its
     * own — which keeps the cache lookup free of any icon decoding.
     */
    fun signature(letter: String): String = "$VERSION|ltr:$letter"
}

/** Layer 3: the single white uppercase letter drawn on the tile. */
object ElysiumFallbackMark {
    /**
     * The first letter (or digit) of the app's human-readable display name, uppercased — exactly
     * one codepoint, never two initials. Falls through to the package name for labels that carry
     * no alphanumeric character at all (symbol-only names), then to any first visible codepoint,
     * so every installed app gets a mark without a per-app resource.
     */
    fun letterFor(displayName: String, packageName: String): String =
        firstAlphanumeric(displayName)
            ?: fromPackage(packageName)
            ?: firstVisible(displayName)
            ?: firstVisible(packageName)
            ?: DEFAULT_LETTER

    private const val DEFAULT_LETTER = "A"

    /**
     * Segments that identify the publisher's namespace rather than the app, skipped so a
     * symbol-named `com.foo.bar` marks as "F" instead of the "C" that every `com.*` app would share.
     */
    private val GENERIC_PACKAGE_SEGMENTS =
        setOf("com", "org", "net", "io", "co", "me", "tv", "app", "apps", "android", "mobile", "dev", "xyz")

    private fun fromPackage(packageName: String): String? {
        packageName.split('.')
            .firstOrNull { it.isNotBlank() && it.lowercase(Locale.ROOT) !in GENERIC_PACKAGE_SEGMENTS }
            ?.let { segment -> firstAlphanumeric(segment)?.let { return it } }
        return firstAlphanumeric(packageName)
    }

    private fun firstAlphanumeric(value: String): String? =
        firstCodePoint(value) { Character.isLetterOrDigit(it) }

    private fun firstVisible(value: String): String? =
        firstCodePoint(value) { !Character.isWhitespace(it) && !Character.isISOControl(it) }

    private inline fun firstCodePoint(value: String, accept: (Int) -> Boolean): String? {
        var i = 0
        while (i < value.length) {
            val cp = value.codePointAt(i)
            if (accept(cp)) return uppercaseSingle(cp)
            i += Character.charCount(cp)
        }
        return null
    }

    /**
     * Uppercase one codepoint and keep one codepoint: some lowercase letters expand under
     * uppercasing (German "ß" → "SS"), and this layer is specified as a single letter.
     * [Locale.ROOT] rather than the device locale so the mark can't drift per-locale (Turkish
     * "i" → "İ") between the cache key and the bitmap it names.
     */
    private fun uppercaseSingle(codePoint: Int): String {
        val upper = String(Character.toChars(codePoint)).uppercase(Locale.ROOT)
        val first = upper.codePointAt(0)
        return String(Character.toChars(first))
    }
}

/**
 * Layer 2's color: a representative accent for one app, read from its own icon artwork.
 *
 * The app icon is used *only* as a color source — it is never drawn into the finished fallback.
 */
object ElysiumFallbackPalette {
    /** Icon padding is transparent; letting it vote would drag every accent toward nothing. */
    private const val MIN_ALPHA = 128

    // A pixel only votes if it carries actual chroma at a visible brightness: grays and near-black
    // are exactly the pixels that make a "dominant color" meaningless. There is deliberately no
    // upper brightness bound — white is already excluded by saturation, and a fully bright brand
    // color (#FF9900) is a perfectly good accent.
    private const val MIN_SATURATION = 0.22f
    private const val MIN_VALUE = 0.12f

    /** Below this share of chromatic pixels the icon reads as neutral (monochrome glyph): no usable accent. */
    private const val MIN_CHROMATIC_SHARE = 0.03f

    private const val HUE_BUCKETS = 24

    // The accent lands on a near-black matte tile, so it is pulled into a legible-but-restrained
    // window instead of being used raw — a muddy brand brown or a neon green both end up readable
    // without turning the pack garish.
    private const val OUT_SATURATION_MIN = 0.55f
    private const val OUT_SATURATION_MAX = 0.92f
    private const val OUT_VALUE_MIN = 0.62f
    private const val OUT_VALUE_MAX = 0.95f

    /**
     * Deterministic restrained accents for apps whose icon yields no usable color. Muted, evenly
     * spread around the wheel, and chosen to sit calmly on the matte tile — the point is that two
     * neutral apps look distinct, not that they look loud.
     */
    private val FALLBACK_ACCENTS = intArrayOf(
        0xFFB2453C.toInt(), // clay
        0xFFC97B36.toInt(), // amber
        0xFFB79A3E.toInt(), // brass
        0xFF6E9C4B.toInt(), // moss
        0xFF3E9C7E.toInt(), // jade
        0xFF3D8FA8.toInt(), // teal
        0xFF4A7BC0.toInt(), // steel
        0xFF5B63BE.toInt(), // indigo
        0xFF8055B8.toInt(), // violet
        0xFFA84E96.toInt(), // orchid
        0xFFBE4E72.toInt(), // rose
        0xFF9C6B4A.toInt()  // copper
    )

    /**
     * The accent for one app: extracted from [pixels] (ARGB, row-major, any square sample of the
     * app's own icon) when the artwork carries usable color, otherwise the deterministic
     * package-derived color. Never fails, so the fallback composition always has a layer-2 color.
     */
    fun accentFor(pixels: IntArray?, packageName: String): Int =
        pixels?.let { extractAccent(it) } ?: deterministicAccent(packageName)

    /**
     * The dominant *vibrant* color of an icon, or null when there isn't one.
     *
     * Votes are bucketed by hue and weighted by saturation × value, so a small saturated logo beats
     * a large desaturated wash — which is what "the app's color" means to a human looking at it.
     * The winning bucket's hue is a circular mean (hues wrap; a plain average of 359° and 1° would
     * land on cyan). Returns null for fully transparent input and for icons that are essentially
     * monochrome, which is the caller's cue to use [deterministicAccent].
     */
    fun extractAccent(pixels: IntArray): Int? {
        val weights = FloatArray(HUE_BUCKETS)
        val sines = FloatArray(HUE_BUCKETS)
        val cosines = FloatArray(HUE_BUCKETS)
        val saturations = FloatArray(HUE_BUCKETS)
        val values = FloatArray(HUE_BUCKETS)
        val hsv = FloatArray(3)
        var opaque = 0
        var chromatic = 0

        for (pixel in pixels) {
            if ((pixel ushr 24 and 0xFF) < MIN_ALPHA) continue
            opaque++
            rgbToHsv(pixel shr 16 and 0xFF, pixel shr 8 and 0xFF, pixel and 0xFF, hsv)
            val hue = hsv[0]
            val saturation = hsv[1]
            val value = hsv[2]
            if (saturation < MIN_SATURATION || value < MIN_VALUE) continue
            chromatic++
            val weight = saturation * value
            val bucket = ((hue / 360f) * HUE_BUCKETS).toInt().coerceIn(0, HUE_BUCKETS - 1)
            val radians = Math.toRadians(hue.toDouble())
            weights[bucket] += weight
            sines[bucket] += (sin(radians) * weight).toFloat()
            cosines[bucket] += (cos(radians) * weight).toFloat()
            saturations[bucket] += saturation * weight
            values[bucket] += value * weight
        }

        if (opaque == 0) return null
        if (chromatic < opaque * MIN_CHROMATIC_SHARE) return null

        // Strict `>` keeps the lowest-index bucket on a tie, so the result is order-independent.
        var best = 0
        for (bucket in 1 until HUE_BUCKETS) if (weights[bucket] > weights[best]) best = bucket
        val weight = weights[best]
        if (weight <= 0f) return null

        val hue = normalizeHue(Math.toDegrees(atan2(sines[best].toDouble(), cosines[best].toDouble())).toFloat())
        return hsvToRgb(
            hue,
            (saturations[best] / weight).coerceIn(OUT_SATURATION_MIN, OUT_SATURATION_MAX),
            (values[best] / weight).coerceIn(OUT_VALUE_MIN, OUT_VALUE_MAX)
        )
    }

    /**
     * The restrained per-package accent used when extraction fails. Derived from an explicit
     * FNV-1a hash rather than [String.hashCode] so the mapping is a documented, stable part of the
     * cache key's meaning — the same package must pick the same color on every device and every
     * launch, forever.
     */
    fun deterministicAccent(packageName: String): Int {
        val hash = fnv1a32(packageName).toLong() and 0xFFFFFFFFL
        return FALLBACK_ACCENTS[(hash % FALLBACK_ACCENTS.size).toInt()]
    }

    /** Exposed for tests: the palette the deterministic fallback draws from. */
    fun fallbackAccents(): IntArray = FALLBACK_ACCENTS.copyOf()

    private fun fnv1a32(value: String): Int {
        var hash = -0x7EE3623B // 2166136261 (FNV offset basis) as a signed Int
        for (byte in value.toByteArray(Charsets.UTF_8)) {
            hash = hash xor (byte.toInt() and 0xFF)
            hash *= 16777619
        }
        return hash
    }

    private fun normalizeHue(degrees: Float): Float {
        val wrapped = degrees % 360f
        return if (wrapped < 0f) wrapped + 360f else wrapped
    }

    /** Writes hue (0..360), saturation (0..1), value (0..1) of an 8-bit RGB triple into [out]. */
    private fun rgbToHsv(r: Int, g: Int, b: Int, out: FloatArray) {
        val rf = r / 255f
        val gf = g / 255f
        val bf = b / 255f
        val maxComponent = max(rf, max(gf, bf))
        val minComponent = min(rf, min(gf, bf))
        val delta = maxComponent - minComponent
        val hue = when {
            delta == 0f -> 0f
            maxComponent == rf -> 60f * (((gf - bf) / delta) % 6f)
            maxComponent == gf -> 60f * (((bf - rf) / delta) + 2f)
            else -> 60f * (((rf - gf) / delta) + 4f)
        }
        out[0] = normalizeHue(hue)
        out[1] = if (maxComponent == 0f) 0f else delta / maxComponent
        out[2] = maxComponent
    }

    /** Opaque ARGB for a hue (0..360)/saturation/value triple. */
    fun hsvToRgb(hue: Float, saturation: Float, value: Float): Int {
        val h = normalizeHue(hue)
        val c = value * saturation
        val x = c * (1f - abs((h / 60f) % 2f - 1f))
        val m = value - c
        val (r1, g1, b1) = when {
            h < 60f -> Triple(c, x, 0f)
            h < 120f -> Triple(x, c, 0f)
            h < 180f -> Triple(0f, c, x)
            h < 240f -> Triple(0f, x, c)
            h < 300f -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }
        return (0xFF shl 24) or
            (channel(r1 + m) shl 16) or
            (channel(g1 + m) shl 8) or
            channel(b1 + m)
    }

    private fun channel(value: Float): Int = (value * 255f + 0.5f).toInt().coerceIn(0, 255)
}
