package com.sourcegrabber.app.core

sealed interface MdBlock {
    data class Heading(val level: Int, val text: String) : MdBlock
    data class Paragraph(val text: String) : MdBlock
    data class Code(val language: String?, val code: String) : MdBlock
    data class BulletList(val items: List<String>, val ordered: Boolean) : MdBlock
    data class Quote(val text: String) : MdBlock
    data object Divider : MdBlock
}

object MarkdownParser {
    private const val MAX_CHARS = 512 * 1024

    private val fenceRegex = Regex("""^(\s{0,3})(`{3,}|~{3,})(.*)$""")
    private val headingRegex = Regex("""^(\s{0,3})(#{1,6})(?:\s+(.*?))?\s*$""")
    private val unorderedRegex = Regex("""^\s*[-*+]\s+(.*)$""")
    private val orderedRegex = Regex("""^\s*\d+[.)]\s+(.*)$""")
    private val quoteRegex = Regex("""^\s{0,3}>\s?(.*)$""")

    fun parse(markdown: String): List<MdBlock> {
        if (markdown.isEmpty()) return emptyList()
        val input = if (markdown.length > MAX_CHARS) markdown.substring(0, MAX_CHARS) else markdown
        val lines = input.lineSequence()
        val blocks = mutableListOf<MdBlock>()
        val paragraph = mutableListOf<String>()
        val listItems = mutableListOf<String>()
        var listOrdered: Boolean? = null
        val quoteLines = mutableListOf<String>()

        fun flushParagraph() {
            if (paragraph.isNotEmpty()) {
                blocks += MdBlock.Paragraph(paragraph.joinToString(" ") { it.trim() }.trim())
                paragraph.clear()
            }
        }
        fun flushList() {
            val ord = listOrdered
            if (ord != null && listItems.isNotEmpty()) {
                blocks += MdBlock.BulletList(listItems.toList(), ord)
            }
            listItems.clear(); listOrdered = null
        }
        fun flushQuote() {
            if (quoteLines.isNotEmpty()) {
                blocks += MdBlock.Quote(quoteLines.joinToString(" ") { it.trim() }.trim())
                quoteLines.clear()
            }
        }
        fun flushAll() { flushParagraph(); flushList(); flushQuote() }

        var i = 0
        val lineList = lines.toList()
        while (i < lineList.size) {
            val line = lineList[i]
            val trimmed = line.trim()

            val fence = fenceRegex.matchEntire(line)
            if (fence != null) {
                flushAll()
                val marker = fence.groupValues[2]
                val fenceChar = marker[0]
                val fenceLen = marker.length
                val language = fence.groupValues[3].trim().substringBefore(' ').takeIf { it.isNotBlank() }
                val codeLines = mutableListOf<String>()
                i++
                while (i < lineList.size) {
                    val inner = lineList[i]
                    val close = fenceRegex.matchEntire(inner)
                    if (close != null) {
                        val m = close.groupValues[2]
                        if (m[0] == fenceChar && m.length >= fenceLen && close.groupValues[3].isBlank()) break
                    }
                    codeLines += inner
                    i++
                }
                if (i < lineList.size) i++ // closing fence, if present
                blocks += MdBlock.Code(language, codeLines.joinToString("\n"))
                continue
            }

            if (trimmed.isEmpty()) { flushAll(); i++; continue }

            if (isDivider(trimmed)) { flushAll(); blocks += MdBlock.Divider; i++; continue }

            val heading = headingRegex.matchEntire(line)
            if (heading != null && (heading.groupValues[3].isNotBlank() || trimmed.startsWith("#"))) {
                // Require space after #'s unless line is only #'s; regex allows "# foo" / "#foo" ambiguity handled below
                val afterHashes = trimmed.removePrefix(heading.groupValues[2])
                if (afterHashes.isEmpty() || afterHashes.startsWith(" ") || afterHashes.startsWith("\t")) {
                    flushAll()
                    var text = heading.groupValues[3].trim()
                    text = text.replace(Regex("""\s+#+\s*$"""), "").trim()
                    blocks += MdBlock.Heading(heading.groupValues[2].length, text)
                    i++; continue
                }
            }

            val quote = quoteRegex.matchEntire(line)
            if (quote != null) {
                flushParagraph(); flushList()
                quoteLines += quote.groupValues[1]
                i++; continue
            }
            flushQuote()

            val unordered = unorderedRegex.matchEntire(line)
            val ordered = orderedRegex.matchEntire(line)
            if (unordered != null || ordered != null) {
                flushParagraph()
                val isOrdered = ordered != null
                if (listOrdered != null && listOrdered != isOrdered) flushList()
                listOrdered = isOrdered
                listItems += (unordered?.groupValues?.get(1) ?: ordered!!.groupValues[1]).trim()
                i++; continue
            }
            flushList()
            paragraph += line
            i++
        }
        flushAll()
        return blocks
    }

    private fun isDivider(trimmed: String): Boolean {
        val compact = trimmed.replace(" ", "").replace("\t", "")
        if (compact.length < 3) return false
        val c = compact[0]
        return (c == '-' || c == '*' || c == '_') && compact.all { it == c }
    }
}
