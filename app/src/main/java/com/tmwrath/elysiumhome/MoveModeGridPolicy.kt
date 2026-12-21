package com.tmwrath.elysiumhome

/**
 * Pure decision rules for the move-mode grid overlays and the post-drop action menu, lifted out of
 * MainActivity so the rules stay JVM-testable without Android views. The view layers read these at
 * draw/drop time against the real move/edit state (homeMoveItemId / activeWidgetEditId).
 */
object MoveModeGridPolicy {

    /** Sidebar grid shows only while a widget there is being moved/resized (edit chrome up). */
    fun sidebarGridVisible(activeWidgetEditId: String?): Boolean = activeWidgetEditId != null

    /** Home icon grid shows only while an app/folder is in move mode. */
    fun homeIconGridVisible(homeMoveItemId: String?): Boolean = homeMoveItemId != null

    /** Home widget grid shows only while a widget on that surface is being moved/resized. */
    fun homeWidgetGridVisible(activeWidgetEditId: String?): Boolean = activeWidgetEditId != null

    /**
     * After a drop the layer is rebuilt and the dragged view is stale. The menu may only show when
     * the moved item still exists AND its freshly laid-out replacement view was re-resolved by
     * stable id — never anchored to the dragged view or its old coordinates.
     */
    fun shouldShowPostDropMenu(itemStillExists: Boolean, freshAnchorResolved: Boolean): Boolean =
        itemStillExists && freshAnchorResolved
}
