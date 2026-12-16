package com.sourcegrabber.app

import com.sourcegrabber.app.core.CodeHighlighter
import com.sourcegrabber.app.core.TokenType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CodeHighlighterTest {

    private fun slice(text: String, s: com.sourcegrabber.app.core.TokenSpan) = text.substring(s.start, s.end)

    private fun assertInvariant(text: String, spans: List<com.sourcegrabber.app.core.TokenSpan>) {
        var last = -1
        for (s in spans) {
            assertTrue(s.start >= 0 && s.start < s.end && s.end <= text.length)
            assertTrue("sorted non-overlapping", s.start >= last)
            last = s.end
        }
    }

    @Test fun multiLineKotlinBlockComment() {
        val text = "val x = 1\n/* start\nmiddle\nend */\nval y = 2"
        val spans = CodeHighlighter.highlight(text, "kotlin")
        val c = spans.single { it.type == TokenType.COMMENT }
        assertEquals("/* start\nmiddle\nend */", slice(text, c))
        assertInvariant(text, spans)
    }

    @Test fun nestedKotlinBlockComment() {
        val text = "/* a /* b */ c */ val x"
        val spans = CodeHighlighter.highlight(text, "kotlin")
        assertEquals("/* a /* b */ c */", slice(text, spans.first()))
    }

    @Test fun slashSlashInsideStringIsNotComment() {
        val text = "val s = \"http://x\" // real"
        val spans = CodeHighlighter.highlight(text, "kotlin")
        assertEquals("\"http://x\"", slice(text, spans.single { it.type == TokenType.STRING }))
        assertEquals("// real", slice(text, spans.single { it.type == TokenType.COMMENT }))
    }

    @Test fun pythonTripleQuoted() {
        val text = "s = '''a\nb # not comment'''\n# comment"
        val spans = CodeHighlighter.highlight(text, "python")
        assertEquals("'''a\nb # not comment'''", slice(text, spans.single { it.type == TokenType.STRING }))
        assertInvariant(text, spans)
    }

    @Test fun jsTemplateLiteralWithNewline() {
        val text = "const s = `a\nb ${'$'}x`;\n// c"
        val spans = CodeHighlighter.highlight(text, "typescript")
        assertEquals("`a\nb ${'$'}x`", slice(text, spans.single { it.type == TokenType.STRING }))
        assertInvariant(text, spans)
    }

    @Test fun rustRawString() {
        val text = "let s = r#\"a \"b\" c\"#;\nlet n = 42;"
        val spans = CodeHighlighter.highlight(text, "rust")
        assertEquals("r#\"a \"b\" c\"#", slice(text, spans.single { it.type == TokenType.STRING }))
        assertInvariant(text, spans)
    }

    @Test fun jsonKeysAndValues() {
        val text = "{\"name\": \"x\", \"n\": 12.5e3, \"ok\": true}"
        val spans = CodeHighlighter.highlight(text, "json")
        assertTrue(spans.any { slice(text, it) == "\"name\"" && it.type == TokenType.STRING })
        assertTrue(spans.any { slice(text, it) == "12.5e3" && it.type == TokenType.NUMBER })
        assertInvariant(text, spans)
    }

    @Test fun plainAndUnknownEmpty() {
        assertTrue(CodeHighlighter.highlight("hello world", null).isEmpty())
        assertTrue(CodeHighlighter.highlight("hello", "").isEmpty())
        assertTrue(CodeHighlighter.highlight("hello", "brainfuck").isEmpty())
    }

    @Test fun mixedInvariantAndSlicing() {
        val text = "@Annotation fun Foo(): Int { /* c */ return 0xFF } // end\nclass Bar {}"
        val spans = CodeHighlighter.highlight(text, "kotlin")
        assertInvariant(text, spans)
        assertTrue(spans.any { it.type == TokenType.ANNOTATION && slice(text, it) == "@Annotation" })
        assertTrue(spans.any { it.type == TokenType.KEYWORD && slice(text, it) == "fun" })
        assertTrue(spans.any { it.type == TokenType.TYPE && slice(text, it) == "Foo" })
        assertTrue(spans.any { it.type == TokenType.NUMBER && slice(text, it) == "0xFF" })
        assertTrue(spans.any { it.type == TokenType.PUNCTUATION })
        for (s in spans) assertFalse(slice(text, s).isEmpty())
    }

    @Test fun vietnameseIdentifiersNotSplit() {
        val text = "val biến = \"tiếng Việt\" // chú thích"
        val spans = CodeHighlighter.highlight(text, "kotlin")
        assertInvariant(text, spans)
        // identifier must not be mis-tokenized into fragments/numbers; string/comment slice intact
        assertEquals("\"tiếng Việt\"", slice(text, spans.single { it.type == TokenType.STRING }))
        assertEquals("// chú thích", slice(text, spans.single { it.type == TokenType.COMMENT }))
        assertTrue(spans.none { it.type == TokenType.NUMBER })
    }

    @Test fun htmlTagsAndAttributes() {
        val text = "<div class=\"x\">hi<!-- c --></div>"
        val spans = CodeHighlighter.highlight(text, "html")
        assertInvariant(text, spans)
        assertTrue(spans.any { it.type == TokenType.TAG && slice(text, it).contains("div") })
        assertTrue(spans.any { it.type == TokenType.ATTRIBUTE && slice(text, it) == "class" })
        assertTrue(spans.any { it.type == TokenType.COMMENT && slice(text, it) == "<!-- c -->" })
    }

    @Test fun offsetsSliceBackAndCapTypes() {
        val text = "MAX_VALUE Foo Int2 x1 abc123"
        val spans = CodeHighlighter.highlight(text, "java")
        assertInvariant(text, spans)
        assertTrue(spans.none { slice(text, it) == "MAX_VALUE" }) // all-caps constant excluded
        assertTrue(spans.any { slice(text, it) == "Foo" && it.type == TokenType.TYPE })
        assertTrue(spans.none { it.type == TokenType.NUMBER })
    }

    @Test fun sqlAndShellAndGoDoNotCrash() {
        val sql = "SELECT * FROM t WHERE x = 'it''s' -- hi\nAND y > 1.5;"
        val s1 = CodeHighlighter.highlight(sql, "sql")
        assertInvariant(sql, s1)
        assertTrue(s1.any { it.type == TokenType.COMMENT })
        val sh = "# comment\necho \"hi\" if_foo=1"
        val s2 = CodeHighlighter.highlight(sh, "bash")
        assertInvariant(sh, s2)
        val go = "package main\nfunc main() { s := \"//no\" }"
        val s3 = CodeHighlighter.highlight(go, "go")
        assertInvariant(go, s3)
        assertTrue(s3.single { it.type == TokenType.STRING }.let { slice(go, it) == "\"//no\"" })
    }
}
