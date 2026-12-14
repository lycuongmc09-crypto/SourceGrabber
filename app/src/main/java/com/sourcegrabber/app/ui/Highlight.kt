package com.sourcegrabber.app.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.withStyle

private val KeywordColor = Color(0xFF7C3AED)
private val StringColor = Color(0xFF15803D)
private val NumberColor = Color(0xFFD97706)
private val CommentColor = Color(0xFF94A3B8)
private val SearchBg = Color(0xFFFDE68A)

private val Keywords = setOf(
    "fun", "val", "var", "class", "interface", "object", "package", "import", "return",
    "if", "else", "when", "for", "while", "do", "try", "catch", "finally", "throw",
    "new", "public", "private", "protected", "static", "final", "void", "int", "long",
    "boolean", "char", "byte", "short", "float", "double", "this", "super", "extends",
    "implements", "abstract", "override", "suspend", "internal", "companion", "data",
    "sealed", "enum", "typeof", "instanceof", "async", "await", "yield", "from", "print",
    "def", "lambda", "true", "false", "null", "None", "True", "False", "const", "let",
    "function", "var", "break", "continue", "switch", "case", "default", "in", "of",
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
fun highlightLine(line: String, query: String = ""): AnnotatedString {
    if (line.isEmpty()) {
        return if (query.isEmpty()) AnnotatedString("") else AnnotatedString("")
    }
    return buildAnnotatedString {
        var pos = 0
        for (m in TokenRegex.findAll(line)) {
            if (m.range.first > pos) append(line.substring(pos, m.range.first))
            val (comment, string, number, word) = m.destructured
            when {
                comment.isNotEmpty() -> withStyle(SpanStyle(color = CommentColor, fontStyle = FontStyle.Italic)) { append(m.value) }
                string.isNotEmpty() -> withStyle(SpanStyle(color = StringColor)) { append(m.value) }
                number.isNotEmpty() -> withStyle(SpanStyle(color = NumberColor)) { append(m.value) }
                word in Keywords -> withStyle(SpanStyle(color = KeywordColor)) { append(m.value) }
                else -> append(m.value)
            }
            pos = m.range.last + 1
        }
        if (pos < line.length) append(line.substring(pos))
        if (query.isNotBlank()) {
            var idx = line.indexOf(query, ignoreCase = true)
            while (idx >= 0) {
                addStyle(SpanStyle(background = SearchBg), idx, minOf(idx + query.length, length))
                idx = line.indexOf(query, idx + maxOf(query.length, 1), ignoreCase = true)
            }
        }
    }
}

fun languageDotColor(language: String): Color = when (language) {
    "Kotlin" -> Color(0xFF7F52FF)
    "Java" -> Color(0xFFF97316)
    "Python" -> Color(0xFF2563EB)
    "TypeScript" -> Color(0xFF0284C7)
    "JavaScript" -> Color(0xFFCA8A04)
    "HTML" -> Color(0xFFEA580C)
    "CSS" -> Color(0xFFDB2777)
    "JSON" -> Color(0xFF64748B)
    "Go" -> Color(0xFF0891B2)
    "Rust" -> Color(0xFFB45309)
    "PHP" -> Color(0xFF6D28D9)
    "Ruby" -> Color(0xFFDC2626)
    "Swift" -> Color(0xFFF97316)
    "Dart" -> Color(0xFF0284C7)
    "C", "C++" -> Color(0xFF475569)
    "C#" -> Color(0xFF7C3AED)
    "Markdown" -> Color(0xFF334155)
    else -> Color(0xFF94A3B8)
}
