package com.sourcegrabber.app.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.withStyle

data class CodePalette(
    val keyword: Color,
    val string: Color,
    val comment: Color,
    val number: Color,
    val plain: Color,
) {
    companion object {
        // All >=4.5:1 on #FFFFFF.
        val light = CodePalette(
            keyword = Color(0xFF6D28D9),
            string = Color(0xFF15803D),
            comment = Color(0xFF475569),
            number = Color(0xFF92400E),
            plain = Color(0xFF0F172A),
        )
        // All >=4.5:1 on #0B1220.
        val dark = CodePalette(
            keyword = Color(0xFFC4B5FD),
            string = Color(0xFF86EFAC),
            comment = Color(0xFF94A3B8),
            number = Color(0xFFFBBF24),
            plain = Color(0xFFE6EDF5),
        )
    }
}

private val SearchBg = Color(0xFFFDE68A)
private val SearchText = Color(0xFF1F2937)

private val Keywords = setOf(
    "fun", "val", "var", "class", "interface", "object", "package", "import", "return",
    "if", "else", "when", "for", "while", "do", "try", "catch", "finally", "throw",
    "new", "public", "private", "protected", "static", "final", "void", "int", "long",
    "boolean", "char", "byte", "short", "float", "double", "this", "super", "extends",
    "implements", "abstract", "override", "suspend", "internal", "companion", "data",
    "sealed", "enum", "typeof", "instanceof", "async", "await", "yield", "from", "print",
    "def", "lambda", "true", "false", "null", "None", "True", "False", "const", "let",
    "function", "break", "continue", "switch", "case", "default", "in", "of",
    "type", "namespace", "using", "include", "require", "module", "export", "get", "set",
    "struct", "impl", "mut", "pub", "fn", "match", "where", "unsafe", "goto", "sizeof",
    "go", "chan", "map", "range", "select", "defer", "fallthrough", "func",
    "SELECT", "FROM", "WHERE", "INSERT", "UPDATE", "DELETE", "JOIN", "LEFT", "RIGHT",
    "INNER", "OUTER", "GROUP", "ORDER", "BY", "LIMIT", "CREATE", "TABLE", "PRIMARY", "KEY",
)

private val TokenRegex = Regex(
    """(?m)(//.*$|#.*$|/\*.*?\*/)|("(?:\\.|[^"\\])*"|'(?:\\.|[^'\\])*'|`(?:\\.|[^`\\])*`)|\b(\d[\w.]*)\b|\b([A-Za-z_][A-Za-z0-9_]*)\b"""
)

/** Lightweight per-line highlighting: comments, strings, numbers, keywords, plus search hits. */
fun highlightLine(line: String, query: String = ""): AnnotatedString =
    highlightLine(line, query, CodePalette.light)

fun highlightLine(line: String, query: String, palette: CodePalette): AnnotatedString {
    if (line.isEmpty()) return AnnotatedString("")
    return buildAnnotatedString {
        var pos = 0
        for (m in TokenRegex.findAll(line)) {
            if (m.range.first > pos) withStyle(SpanStyle(color = palette.plain)) { append(line.substring(pos, m.range.first)) }
            val (comment, string, number, word) = m.destructured
            when {
                comment.isNotEmpty() -> withStyle(SpanStyle(color = palette.comment, fontStyle = FontStyle.Italic)) { append(m.value) }
                string.isNotEmpty() -> withStyle(SpanStyle(color = palette.string)) { append(m.value) }
                number.isNotEmpty() -> withStyle(SpanStyle(color = palette.number)) { append(m.value) }
                word in Keywords -> withStyle(SpanStyle(color = palette.keyword)) { append(m.value) }
                else -> withStyle(SpanStyle(color = palette.plain)) { append(m.value) }
            }
            pos = m.range.last + 1
        }
        if (pos < line.length) withStyle(SpanStyle(color = palette.plain)) { append(line.substring(pos)) }
        if (query.isNotBlank()) {
            var idx = line.indexOf(query, ignoreCase = true)
            while (idx >= 0) {
                addStyle(SpanStyle(background = SearchBg, color = SearchText), idx, minOf(idx + query.length, length))
                idx = line.indexOf(query, idx + maxOf(query.length, 1), ignoreCase = true)
            }
        }
    }
}

fun languageDotColor(language: String?): Color = when (language) {
    "Kotlin" -> Color(0xFF6D28D9)
    "Java" -> Color(0xFFC2410C)
    "Python" -> Color(0xFF1D4ED8)
    "TypeScript" -> Color(0xFF0369A1)
    "JavaScript" -> Color(0xFFA16207)
    "HTML" -> Color(0xFFC2410C)
    "CSS" -> Color(0xFFBE185D)
    "JSON" -> Color(0xFF475569)
    "Go" -> Color(0xFF0E7490)
    "Rust" -> Color(0xFF92400E)
    "PHP" -> Color(0xFF5B21B6)
    "Ruby" -> Color(0xFFB91C1C)
    "Swift" -> Color(0xFFC2410C)
    "Dart" -> Color(0xFF0369A1)
    "C", "C++" -> Color(0xFF334155)
    "C#" -> Color(0xFF6D28D9)
    "Markdown" -> Color(0xFF1E293B)
    else -> Color(0xFF64748B)
}
