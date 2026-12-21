package com.tmwrath.elysiumhome

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class IconSourceFingerprintMemoTest {

    @Test
    fun `compute is invoked exactly once for the same componentKey and stamp across repeated hashFor calls`() {
        val memo  = IconSourceFingerprintMemo()
        val calls = AtomicInteger(0)

        val first  = memo.hashFor("com.foo/SomeActivity", 1L) { calls.incrementAndGet(); "hash-abc" }
        val second = memo.hashFor("com.foo/SomeActivity", 1L) { calls.incrementAndGet(); "hash-abc" }
        val third  = memo.hashFor("com.foo/SomeActivity", 1L) { calls.incrementAndGet(); "hash-abc" }

        assertEquals("hash-abc", first)
        assertEquals("hash-abc", second)
        assertEquals("hash-abc", third)
        assertEquals("compute should be called exactly once", 1, calls.get())
    }

    @Test
    fun `stamp change forces compute to be re-invoked and the new value is returned`() {
        val memo  = IconSourceFingerprintMemo()
        val calls = AtomicInteger(0)

        val first  = memo.hashFor("com.foo/SomeActivity", 1L) { calls.incrementAndGet(); "hash-v1" }
        val second = memo.hashFor("com.foo/SomeActivity", 2L) { calls.incrementAndGet(); "hash-v2" }

        assertEquals("hash-v1", first)
        assertEquals("hash-v2", second)
        assertEquals("compute should be called once per distinct stamp", 2, calls.get())
    }

    @Test
    fun `compute returning null returns null and does not memoize - subsequent non-null compute succeeds then is cached`() {
        val memo = IconSourceFingerprintMemo()

        // null compute: returns null, stores nothing
        val nullResult = memo.hashFor("com.foo/SomeActivity", 1L) { null }
        assertNull(nullResult)

        // same key+stamp: nothing was memoized, so compute must run again
        val nonNullCalls = AtomicInteger(0)
        val nonNullResult = memo.hashFor("com.foo/SomeActivity", 1L) {
            nonNullCalls.incrementAndGet(); "hash-ok"
        }
        assertEquals("hash-ok", nonNullResult)
        assertEquals("non-null compute should have been called once", 1, nonNullCalls.get())

        // now memoized: same key+stamp → compute not called, cached value returned
        val cachedResult = memo.hashFor("com.foo/SomeActivity", 1L) { "should-not-run" }
        assertEquals("hash-ok", cachedResult)
    }

    @Test
    fun `invalidatePackage drops only the exact package prefix and leaves other packages intact`() {
        val memo = IconSourceFingerprintMemo()

        // Seed three entries across three distinct packages
        memo.hashFor("com.foo/SomeActivity", 1L)  { "hash-foo" }
        memo.hashFor("com.foobar/Other",     1L)  { "hash-foobar" }
        memo.hashFor("com.other/X",          1L)  { "hash-other" }

        memo.invalidatePackage("com.foo")

        // com.foo/SomeActivity must be evicted: compute runs again
        val fooCalls = AtomicInteger(0)
        val fooResult = memo.hashFor("com.foo/SomeActivity", 1L) { fooCalls.incrementAndGet(); "hash-foo-new" }
        assertEquals("hash-foo-new", fooResult)
        assertEquals("com.foo entry should have been invalidated", 1, fooCalls.get())

        // com.foobar/Other must be untouched: cached value returned, compute not called
        val foobarResult = memo.hashFor("com.foobar/Other", 1L) { "should-not-run-for-foobar" }
        assertEquals("hash-foobar", foobarResult)

        // com.other/X must be untouched: cached value returned, compute not called
        val otherResult = memo.hashFor("com.other/X", 1L) { "should-not-run-for-other" }
        assertEquals("hash-other", otherResult)
    }
}
