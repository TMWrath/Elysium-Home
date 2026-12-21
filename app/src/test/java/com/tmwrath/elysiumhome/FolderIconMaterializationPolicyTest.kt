package com.tmwrath.elysiumhome

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FolderIconMaterializationPolicyTest {
    @Test
    fun hiddenPreviewGridDoesNotResolveChildIcons() {
        assertFalse(FolderIconMaterializationPolicy.needsChildIcons(showAppPreviewGrid = false))
        assertTrue(FolderIconMaterializationPolicy.needsChildIcons(showAppPreviewGrid = true))
    }

    @Test
    fun customBitmapLoadsOnlyForEffectiveCustomSource() {
        assertTrue(FolderIconMaterializationPolicy.needsCustomBitmap(FolderIconSource.CUSTOM))
        assertFalse(FolderIconMaterializationPolicy.needsCustomBitmap(FolderIconSource.BUILT_IN))
        assertFalse(FolderIconMaterializationPolicy.needsCustomBitmap(FolderIconSource.DEFAULT))
    }
}
