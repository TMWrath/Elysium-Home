package com.tmwrath.elysiumhome
import org.junit.Assert.*
import org.junit.Test
class FavoriteDropOrderTest {
 @Test fun rankedDisplayBecomesManualWithoutDroppingHiddenApps(){assertEquals(listOf("c","hidden","b","a"),FavoriteDropOrder.move(listOf("a","hidden","b","c"),listOf("b","c","a"),"c","b"))}
 @Test fun forwardAndNoOp(){val l=listOf("a","b","c");assertEquals(listOf("b","c","a"),FavoriteDropOrder.move(l,l,"a","c"));assertNull(FavoriteDropOrder.move(l,l,"a","a"))}
}
