package com.tmwrath.elysiumhome

/** Pure visibility rules shared by Elysium's main drawer and Sideblade drawer. */
object AppVisibilityPolicy {
    const val PREF_HIDDEN_APPS = "hidden_app_components"

    fun isVisible(componentKey: String, hiddenKeys: Set<String>): Boolean {
        if (componentKey in hiddenKeys) return false
        val packageName = componentKey.substringBefore('/')
        return packageName !in hiddenKeys
    }

    fun summary(hiddenCount: Int): String = when (hiddenCount) {
        0 -> "No apps hidden"
        1 -> "1 app hidden"
        else -> "$hiddenCount apps hidden"
    }

    /** Projection for the Hidden apps settings page: hidden entries first, then the visible
     *  ones, each section ordered case-insensitively by label (component key breaks ties).
     *  An entry appears in exactly one section. */
    fun <T> partitionForPicker(
        entries: List<T>,
        hiddenKeys: Set<String>,
        componentKey: (T) -> String,
        label: (T) -> String,
    ): Pair<List<T>, List<T>> {
        val hidden = mutableListOf<T>()
        val visible = mutableListOf<T>()
        entries.forEach { entry ->
            if (isVisible(componentKey(entry), hiddenKeys)) visible += entry else hidden += entry
        }
        val byLabel = Comparator<T> { a, b ->
            val labelOrder = String.CASE_INSENSITIVE_ORDER.compare(label(a), label(b))
            if (labelOrder != 0) labelOrder else componentKey(a).compareTo(componentKey(b))
        }
        return hidden.sortedWith(byLabel) to visible.sortedWith(byLabel)
    }
}
