package com.tmwrath.elysiumhome

/**
 * Explicit code references to bundled icon-pack resources so release shrinking cannot strip them.
 */
object BundledIconPackRefs {
    val ALL: IntArray = intArrayOf(
        R.drawable.bipack_com_google_android_gm,
        R.drawable.bipack_com_affirm_central,
        R.drawable.bipack_com_amazon_mshop_android_shopping,
        R.drawable.bipack_com_audible_application,
        R.drawable.bipack_bbl_intl_bambulab_com,
        R.drawable.bipack_com_x8bit_bitwarden,
    )

    fun touch(): Int = ALL.size + R.xml.appfilter
}
