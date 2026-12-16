package com.sourcegrabber.app

import com.sourcegrabber.app.core.MarkdownParser
import com.sourcegrabber.app.core.MdBlock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownTest {
    @Test fun headings() {
        val blocks = MarkdownParser.parse("# Title\n\n## Sub ##\n\n### Deep")
        assertEquals(listOf(MdBlock.Heading(1, "Title"), MdBlock.Heading(2, "Sub"), MdBlock.Heading(3, "Deep")), blocks)
    }

    @Test fun fencedCodeWithLanguage() {
        val blocks = MarkdownParser.parse("```kotlin\nval x = 1\n```")
        assertEquals(listOf(MdBlock.Code("kotlin", "val x = 1")), blocks)
    }

    @Test fun tildeFenceWithoutLanguage() {
        val blocks = MarkdownParser.parse("~~~\nplain\n~~~")
        assertEquals(listOf(MdBlock.Code(null, "plain")), blocks)
    }

    @Test fun unorderedListGrouping() {
        val blocks = MarkdownParser.parse("- a\n* b\n+ c\n\nafter")
        assertEquals(MdBlock.BulletList(listOf("a", "b", "c"), false), blocks[0])
        assertEquals(MdBlock.Paragraph("after"), blocks[1])
    }

    @Test fun orderedListGrouping() {
        val blocks = MarkdownParser.parse("1. one\n2. two\n10) ten")
        assertEquals(listOf(MdBlock.BulletList(listOf("one", "two", "ten"), true)), blocks)
    }

    @Test fun mixedListKindsSplit() {
        val blocks = MarkdownParser.parse("- a\n1. b")
        assertEquals(2, blocks.size)
        assertEquals(false, (blocks[0] as MdBlock.BulletList).ordered)
        assertEquals(true, (blocks[1] as MdBlock.BulletList).ordered)
    }

    @Test fun quoteJoinsLines() {
        val blocks = MarkdownParser.parse("> first\n> second")
        assertEquals(listOf(MdBlock.Quote("first second")), blocks)
    }

    @Test fun divider() {
        val blocks = MarkdownParser.parse("a\n\n---\n\n***\n\nb")
        assertEquals(MdBlock.Divider, blocks[1])
        assertEquals(MdBlock.Divider, blocks[2])
    }

    @Test fun paragraphJoinWrappedLines() {
        val blocks = MarkdownParser.parse("hello\nworld\n\nnext")
        assertEquals(listOf(MdBlock.Paragraph("hello world"), MdBlock.Paragraph("next")), blocks)
    }

    @Test fun malformedUnclosedFenceStillYieldsCode() {
        val blocks = MarkdownParser.parse("```kotlin\nval x = 1")
        assertEquals(listOf(MdBlock.Code("kotlin", "val x = 1")), blocks)
    }

    @Test fun inlineMarkdownPreservedRaw() {
        val blocks = MarkdownParser.parse("This is **bold**, *italic*, `code` and [link](https://example.com).")
        assertEquals(listOf(MdBlock.Paragraph("This is **bold**, *italic*, `code` and [link](https://example.com).")), blocks)
    }

    @Test fun emptyInput() {
        assertTrue(MarkdownParser.parse("").isEmpty())
        assertTrue(MarkdownParser.parse("\n\n  \n").isEmpty())
    }

    @Test fun capAt512Kb() {
        val input = "x".repeat(600 * 1024)
        val blocks = MarkdownParser.parse(input)
        assertEquals(1, blocks.size)
        assertEquals(512 * 1024, (blocks[0] as MdBlock.Paragraph).text.length)
    }

    @Test fun malformedInputTolerated() {
        val blocks = MarkdownParser.parse("#NoSpace\n****\n> \n- \n```\n")
        assertTrue(blocks.isNotEmpty())
    }
}
