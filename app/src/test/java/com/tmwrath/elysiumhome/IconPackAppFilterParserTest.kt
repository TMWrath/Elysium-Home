package com.tmwrath.elysiumhome

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.kxml2.io.KXmlParser
import org.xmlpull.v1.XmlPullParser
import java.io.StringReader

class IconPackAppFilterParserTest {

    private fun parserFor(xml: String): XmlPullParser =
        KXmlParser().apply { setInput(StringReader(xml)) }

    // ---- Full document parsing ----

    @Test
    fun `well-formed appfilter parses componentToDrawable, iconBacks, mask, upon, scaleFactor`() {
        val xml = """
            <resources>
                <iconback img1="back1" img2="back2"/>
                <iconmask img1="mask"/>
                <iconupon img1="upon"/>
                <scale factor="0.85"/>
                <item component="ComponentInfo{com.foo/com.foo.Main}" drawable="foo_icon"/>
                <item component="ComponentInfo{com.bar/com.bar.Act}" drawable="bar_icon"/>
            </resources>
        """.trimIndent()

        val result = IconPackAppFilterParser.parse(parserFor(xml))

        assertEquals(
            mapOf("com.foo/com.foo.Main" to "foo_icon", "com.bar/com.bar.Act" to "bar_icon"),
            result.componentToDrawable
        )
        assertEquals(listOf("back1", "back2"), result.iconBackDrawables)
        assertEquals("mask", result.iconMaskDrawable)
        assertEquals("upon", result.iconUponDrawable)
        assertNotNull(result.scaleFactor)
        assertEquals(0.85, result.scaleFactor!!.toDouble(), 0.001)
    }

    @Test
    fun `shorthand relative class name expands to fully qualified`() {
        val xml = """
            <resources>
                <item component="ComponentInfo{com.foo/.Main}" drawable="foo_icon"/>
            </resources>
        """.trimIndent()

        val result = IconPackAppFilterParser.parse(parserFor(xml))

        assertEquals(mapOf("com.foo/com.foo.Main" to "foo_icon"), result.componentToDrawable)
    }

    @Test
    fun `bare component without ComponentInfo wrapper is parsed`() {
        val xml = """
            <resources>
                <item component="com.bar/com.bar.Act" drawable="bar_icon"/>
            </resources>
        """.trimIndent()

        val result = IconPackAppFilterParser.parse(parserFor(xml))

        assertEquals(mapOf("com.bar/com.bar.Act" to "bar_icon"), result.componentToDrawable)
    }

    @Test
    fun `malformed items are skipped without aborting, valid items before and after are kept`() {
        val xml = """
            <resources>
                <item component="ComponentInfo{com.before/com.before.A}" drawable="before"/>
                <item drawable="missing_component"/>
                <item component="ComponentInfo{com.nosplit}" drawable="no_slash"/>
                <item component="" drawable="empty_component"/>
                <item component="ComponentInfo{com.after/com.after.B}" drawable="after"/>
            </resources>
        """.trimIndent()

        val result = IconPackAppFilterParser.parse(parserFor(xml))

        assertEquals(2, result.componentToDrawable.size)
        assertEquals("before", result.componentToDrawable["com.before/com.before.A"])
        assertEquals("after", result.componentToDrawable["com.after/com.after.B"])
    }

    @Test
    fun `item missing drawable attribute is skipped, surrounding items kept`() {
        val xml = """
            <resources>
                <item component="ComponentInfo{com.good/com.good.A}" drawable="good"/>
                <item component="ComponentInfo{com.nodrawable/com.nodrawable.B}"/>
                <item component="ComponentInfo{com.also.good/com.also.good.C}" drawable="also_good"/>
            </resources>
        """.trimIndent()

        val result = IconPackAppFilterParser.parse(parserFor(xml))

        assertEquals(2, result.componentToDrawable.size)
        assertEquals("good", result.componentToDrawable["com.good/com.good.A"])
        assertEquals("also_good", result.componentToDrawable["com.also.good/com.also.good.C"])
    }

    @Test
    fun `duplicate component first entry wins`() {
        val xml = """
            <resources>
                <item component="ComponentInfo{com.dup/com.dup.A}" drawable="first"/>
                <item component="ComponentInfo{com.dup/com.dup.A}" drawable="second"/>
            </resources>
        """.trimIndent()

        val result = IconPackAppFilterParser.parse(parserFor(xml))

        assertEquals(1, result.componentToDrawable.size)
        assertEquals("first", result.componentToDrawable["com.dup/com.dup.A"])
    }

    @Test
    fun `calendar tag and unknown tags are ignored`() {
        val xml = """
            <resources>
                <calendar component="ComponentInfo{com.cal/com.cal.C}" prefix="cal_"/>
                <unknown_tag foo="bar"/>
                <item component="ComponentInfo{com.valid/com.valid.V}" drawable="valid"/>
            </resources>
        """.trimIndent()

        val result = IconPackAppFilterParser.parse(parserFor(xml))

        assertEquals(mapOf("com.valid/com.valid.V" to "valid"), result.componentToDrawable)
    }

    @Test
    fun `truncated malformed document mid-stream returns items parsed before failure`() {
        // Incomplete opening tag after valid items — parser throws, outer runCatching keeps prior items
        val xml = "<resources>\n" +
                """    <item component="ComponentInfo{com.first/com.first.A}" drawable="first"/>""" + "\n" +
                """    <item component="ComponentInfo{com.second/com.second.B}" drawable="second"/>""" + "\n" +
                "    <unclosed\n"

        val result = IconPackAppFilterParser.parse(parserFor(xml))

        assertTrue(result.componentToDrawable.containsKey("com.first/com.first.A"))
        assertTrue(result.componentToDrawable.containsKey("com.second/com.second.B"))
    }

    @Test
    fun `5000 items are all parsed and spot-checks on first and last key pass`() {
        val xml = buildString {
            appendLine("<resources>")
            repeat(5000) { i ->
                appendLine("""    <item component="ComponentInfo{com.pkg$i/com.pkg$i.Act}" drawable="icon$i"/>""")
            }
            appendLine("</resources>")
        }

        val result = IconPackAppFilterParser.parse(parserFor(xml))

        assertEquals(5000, result.componentToDrawable.size)
        assertEquals("icon0", result.componentToDrawable["com.pkg0/com.pkg0.Act"])
        assertEquals("icon4999", result.componentToDrawable["com.pkg4999/com.pkg4999.Act"])
    }

    @Test
    fun `empty document returns EMPTY-equivalent with empty collections and null fields`() {
        val result = IconPackAppFilterParser.parse(parserFor("<resources/>"))

        assertTrue(result.componentToDrawable.isEmpty())
        assertTrue(result.iconBackDrawables.isEmpty())
        assertNull(result.iconMaskDrawable)
        assertNull(result.iconUponDrawable)
        assertNull(result.scaleFactor)
    }

    // ---- componentKeyFrom direct tests ----

    @Test
    fun `componentKeyFrom null returns null`() {
        assertNull(IconPackAppFilterParser.componentKeyFrom(null))
    }

    @Test
    fun `componentKeyFrom blank string returns null`() {
        assertNull(IconPackAppFilterParser.componentKeyFrom("   "))
    }

    @Test
    fun `componentKeyFrom ComponentInfo form returns flattened key`() {
        assertEquals("a.b/c.D", IconPackAppFilterParser.componentKeyFrom("ComponentInfo{a.b/c.D}"))
    }

    @Test
    fun `componentKeyFrom bare pkg slash class returns flattened key`() {
        assertEquals("com.foo/com.foo.Bar", IconPackAppFilterParser.componentKeyFrom("com.foo/com.foo.Bar"))
    }

    @Test
    fun `componentKeyFrom relative class starting with dot expands to fully qualified`() {
        assertEquals("a.b/a.b.D", IconPackAppFilterParser.componentKeyFrom("a.b/.D"))
    }

    @Test
    fun `componentKeyFrom ComponentInfo with empty class after slash returns null`() {
        assertNull(IconPackAppFilterParser.componentKeyFrom("ComponentInfo{a.b/}"))
    }

    @Test
    fun `componentKeyFrom leading slash with no package returns null`() {
        assertNull(IconPackAppFilterParser.componentKeyFrom("/x.Y"))
    }

    @Test
    fun `componentKeyFrom component with no slash returns null`() {
        assertNull(IconPackAppFilterParser.componentKeyFrom("ComponentInfo{com.nosplit}"))
    }

    @Test
    fun `componentKeyFrom whitespace-padded input is trimmed before parsing`() {
        assertEquals("a.b/c.D", IconPackAppFilterParser.componentKeyFrom("  ComponentInfo{a.b/c.D}  "))
    }
}
