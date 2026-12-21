package com.tmwrath.elysiumhome

import org.junit.Assert.*
import org.junit.Test

class SmartAppOrganizerTest {
    @Test fun unfamiliarAppUsesDeclaredCategory() {
        assertEquals("Games", SmartAppOrganizer.classify("org.unknown.nova", "Nova", 0).category)
    }
    @Test fun metadataBeatsMisleadingName() {
        assertEquals("Games", SmartAppOrganizer.classify("org.unknown", "Music Quest", 0).category)
    }
    @Test fun unknownAppUsesGenericHints() {
        assertEquals("Shopping", SmartAppOrganizer.classify("org.new.vendor", "Local Shopping", -1).category)
    }
    @Test fun substringsAreNotEvidence() {
        assertEquals("Needs review", SmartAppOrganizer.classify("org.new.display", "Display", -1).category)
    }
    @Test fun conflictingEvidenceNeedsReview() {
        assertEquals("Needs review", SmartAppOrganizer.classify("org.new", "Music Shopping", -1).category)
    }
    @Test fun correctionWins() {
        assertEquals("Tools", SmartAppOrganizer.classify("org.new", "Music", 1, "Tools").category)
    }
    @Test fun unknownHasExplicitFallback() {
        assertEquals("Needs review", SmartAppOrganizer.classify("org.unknown", "Zyq", -1).category)
    }
    @Test fun resortPreservesManualItemsAndNestedFolders() {
        val result = SmartAppOrganizer.merge(listOf("folder:child", "app:manual", "app:old"), setOf("app:old"), listOf("app:new", "app:new"))
        assertEquals(listOf("folder:child", "app:manual", "app:new"), result)
    }
}
