package com.tmwrath.elysiumhome

/** Projects the complete folder collection into only folders that do not belong to another folder. */
object FolderRootVisibilityPolicy {
    fun rootFolderIds(
        allFolderIds: List<String>,
        memberships: Iterable<List<String>>
    ): List<String> {
        val nestedFolderIds = memberships.asSequence()
            .flatten()
            .filter { it.startsWith("folder:") }
            .map { it.removePrefix("folder:") }
            .toHashSet()
        return allFolderIds.filterNot(nestedFolderIds::contains)
    }
}
