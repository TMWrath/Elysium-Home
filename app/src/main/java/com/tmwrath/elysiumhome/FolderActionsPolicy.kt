package com.tmwrath.elysiumhome

enum class FolderAction { ADD_TO_DOCK, REMOVE_FROM_DOCK, ADD_TO_HOME, EDIT, DELETE }

object FolderActionsPolicy {
    fun actions(isDocked: Boolean): List<FolderAction> = listOf(
        if (isDocked) FolderAction.REMOVE_FROM_DOCK else FolderAction.ADD_TO_DOCK,
        FolderAction.ADD_TO_HOME,
        FolderAction.EDIT,
        FolderAction.DELETE
    )
}

data class FolderReferenceCleanupResult(
    val folderIds: Set<String>,
    val dockKeys: List<String>,
    val homeKeys: List<String>,
    val childrenByFolder: Map<String, List<String>>
)

object FolderReferenceCleanup {
    fun remove(
        folderId: String,
        folderIds: Set<String>,
        dockKeys: List<String>,
        homeKeys: List<String>,
        childrenByFolder: Map<String, List<String>>
    ): FolderReferenceCleanupResult {
        val key = "folder:$folderId"
        return FolderReferenceCleanupResult(
            folderIds = folderIds - folderId,
            dockKeys = dockKeys.filterNot { it == key },
            homeKeys = homeKeys.filterNot { it == key },
            childrenByFolder = childrenByFolder
                .filterKeys { it != folderId }
                .mapValues { (_, children) -> children.filterNot { it == key } }
        )
    }
}
