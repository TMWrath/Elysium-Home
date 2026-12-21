package com.tmwrath.elysiumhome

import java.util.Locale

/** Offline evidence, never an allowlist of packages. Uncertain apps stay explicitly reviewable. */
object SmartAppOrganizer {
    data class Match(val category: String, val reason: String)
    private val declared = mapOf(0 to "Games", 1 to "Audio", 2 to "Video", 3 to "Photography", 4 to "Social", 5 to "News & Reading", 6 to "Travel", 7 to "Productivity", 8 to "Tools")
    private val hints = linkedMapOf(
        "Games" to "game games puzzle arcade racing rpg",
        "Audio" to "audio music podcast radio recorder",
        "Video" to "video movies television cinema",
        "Photography" to "photo photography camera gallery image",
        "Social" to "social community dating",
        "Communication" to "chat messenger messages messaging sms mail email dialer contacts",
        "News & Reading" to "news reader reading books ebook rss",
        "Travel" to "maps navigation transit travel flights hotel",
        "Productivity" to "notes calendar document documents spreadsheet tasks todo office",
        "Shopping" to "shopping shop store marketplace auction coupons",
        "Finance" to "bank banking wallet finance financial payment payments",
        "Health & Fitness" to "health fitness workout exercise medical running",
        "Tools" to "calculator flashlight files terminal settings keyboard scanner",
        "Food & Drink" to "recipe recipes cooking restaurant food",
        "Education" to "education learning language courses study"
    )
    val categories: List<String> = hints.keys.toList() + "Needs review"
    fun classify(packageName: String, label: String, category: Int, correction: String? = null): Match {
        if (correction in categories) return Match(correction!!, "Your saved category")
        declared[category]?.let { return Match(it, "Android app category") }
        val tokens = (label + " " + packageName.replace(Regex("([a-z])([A-Z])"), "$1 $2"))
            .lowercase(Locale.ROOT).split(Regex("[^\\p{L}\\p{N}]+" )).toSet()
        val matches = hints.filterValues { words -> words.split(' ').any { it in tokens } }.keys
        return if (matches.size == 1) Match(matches.first(), "App name/package hint · review suggested")
        else Match("Needs review", if (matches.isEmpty()) "No reliable category metadata" else "Conflicting category hints")
    }
    /** Replace only memberships previously owned by this organizer. Manual items and nesting survive. */
    fun merge(existing: List<String>, previouslyManaged: Set<String>, assigned: List<String>): List<String> =
        (existing.filterNot { it in previouslyManaged } + assigned).distinct()
}
