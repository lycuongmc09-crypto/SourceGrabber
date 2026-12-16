package com.sourcegrabber.app.core

enum class TokenType { COMMENT, STRING, NUMBER, KEYWORD, TYPE, ANNOTATION, TAG, ATTRIBUTE, PUNCTUATION }

data class TokenSpan(val start: Int, val end: Int, val type: TokenType)

object CodeHighlighter {

    fun highlight(text: String, language: String?): List<TokenSpan> {
        val lang = normalize(language) ?: return emptyList()
        val cfg = CONFIGS[lang] ?: return emptyList()
        val limit = minOf(text.length, 2_000_000)
        val out = ArrayList<TokenSpan>()
        var i = 0
        while (i < limit) {
            val c = text[i]

            // HTML / XML
            if (cfg.html && c == '<') {
                val endComment = matchHtmlComment(text, i, limit)
                if (endComment != null) { out += TokenSpan(i, endComment, TokenType.COMMENT); i = endComment; continue }
                val tagEnd = parseHtmlTag(text, i, limit, out)
                if (tagEnd != null) { i = tagEnd; continue }
            }

            // Block comments
            var consumed = false
            for ((open, close) in cfg.blockComments) {
                if (matchesAt(text, i, limit, open)) {
                    val end = findBlockEnd(text, i + open.length, limit, open, close, cfg.nestedBlock)
                    out += TokenSpan(i, end, TokenType.COMMENT); i = end; consumed = true; break
                }
            }
            if (consumed) continue

            // Line comments (longest marker first in config order ensured below)
            for (m in cfg.lineComments) {
                if (matchesAt(text, i, limit, m)) {
                    var end = i + m.length
                    while (end < limit && text[end] != '\n') end++
                    out += TokenSpan(i, end, TokenType.COMMENT); i = end; consumed = true; break
                }
            }
            if (consumed) continue

            // Ruby block comment
            if (cfg.rubyBlock && i == 0 || cfg.rubyBlock && text[i - 1] == '\n') {
                if (matchesAt(text, i, limit, "=begin")) {
                    val idx = findFrom(text, "\n=end", i + 6, limit)
                    val end = if (idx < 0) limit else idx + 5
                    out += TokenSpan(i, end, TokenType.COMMENT); i = end; continue
                }
            }

            // Rust raw strings: r"..." r#"..."# r##"..."##
            if (cfg.rustRaw && c == 'r') {
                val rawEnd = rustRawEnd(text, i, limit)
                if (rawEnd != null) { out += TokenSpan(i, rawEnd, TokenType.STRING); i = rawEnd; continue }
            }

            // Strings: triple first (python/ruby), template (js/ts), then single/double
            if (cfg.tripleQuotes.isNotEmpty() && (c == '\'' || c == '"')) {
                val q = tripleAt(text, i, limit, cfg)
                if (q != null) { out += TokenSpan(i, q, TokenType.STRING); i = q; continue }
            }
            if (cfg.templateLiteral && c == '`') {
                val end = scanQuoted(text, i, limit, '`', '`')
                out += TokenSpan(i, end, TokenType.STRING); i = end; continue
            }
            if (c == '"' && cfg.doubleQuote) {
                val end = scanQuoted(text, i, limit, '"', '"')
                out += TokenSpan(i, end, TokenType.STRING); i = end; continue
            }
            if (c == '\'' && cfg.singleQuote) {
                if (cfg.rustRaw) {
                    // Only char literals; lifetimes ('a, 'static) are not strings.
                    val end = scanQuoted(text, i, limit, '\'', '\'')
                    if (end > i + 2 && end - i <= 4 && !text.subSequence(i + 1, end - 1).contains(' ')) {
                        out += TokenSpan(i, end, TokenType.STRING); i = end; continue
                    }
                } else {
                    val end = if (cfg.sql) scanSqlString(text, i, limit) else scanQuoted(text, i, limit, '\'', '\'')
                    if (end > i + 1) { out += TokenSpan(i, end, TokenType.STRING); i = end; continue }
                }
            }
            if (cfg.backtick && c == '`') {
                val end = scanQuoted(text, i, limit, '`', '`')
                out += TokenSpan(i, end, TokenType.STRING); i = end; continue
            }

            // Numbers
            if (c.isDigit()) {
                val end = scanNumber(text, i, limit)
                out += TokenSpan(i, end, TokenType.NUMBER); i = end; continue
            }

            // Annotations
            if (cfg.annotations && c == '@' && i + 1 < limit && isIdentStart(text[i + 1])) {
                var end = i + 1
                while (end < limit && isIdentPart(text[end])) end++
                out += TokenSpan(i, end, TokenType.ANNOTATION); i = end; continue
            }
            // Python decorators also @Name (annotations flag enabled there)

            // Identifiers / keywords / types
            if (isIdentStart(c)) {
                var end = i
                while (end < limit && isIdentPart(text[end])) end++
                val word = text.substring(i, end)
                val type = when {
                    word in cfg.keywords -> TokenType.KEYWORD
                    cfg.capitalizedTypes && word[0].isUpperCase() && !isAllCaps(word) -> TokenType.TYPE
                    else -> null
                }
                if (type != null) out += TokenSpan(i, end, type)
                i = end; continue
            }

            if (c in ",;:,.(){}[]") out += TokenSpan(i, i + 1, TokenType.PUNCTUATION)
            i++
        }
        return sanitize(out, limit)
    }

    private data class Config(
        val lineComments: List<String> = emptyList(),
        val blockComments: List<Pair<String, String>> = emptyList(),
        val nestedBlock: Boolean = false,
        val tripleQuotes: Boolean = false,
        val templateLiteral: Boolean = false,
        val doubleQuote: Boolean = true,
        val singleQuote: Boolean = true,
        val backtick: Boolean = false,
        val rustRaw: Boolean = false,
        val rubyBlock: Boolean = false,
        val sql: Boolean = false,
        val html: Boolean = false,
        val annotations: Boolean = false,
        val capitalizedTypes: Boolean = false,
        val keywords: Set<String> = emptySet(),
    )

    private fun normalize(language: String?): String? {
        if (language.isNullOrBlank()) return null
        return when (language.trim().lowercase()) {
            "kotlin", "kt", "kts" -> "kotlin"
            "java" -> "java"
            "scala", "sc" -> "scala"
            "javascript", "js", "jsx", "typescript", "ts", "tsx", "node" -> "js"
            "python", "py", "python3" -> "python"
            "rust", "rs" -> "rust"
            "go", "golang" -> "go"
            "c", "h" -> "c"
            "cpp", "c++", "cxx", "cc", "hpp" -> "cpp"
            "csharp", "c#", "cs" -> "csharp"
            "php" -> "php"
            "ruby", "rb" -> "ruby"
            "swift" -> "swift"
            "sql", "mysql", "postgres", "postgresql", "sqlite" -> "sql"
            "shell", "bash", "sh", "zsh", "console" -> "shell"
            "json", "json5" -> "json"
            "yaml", "yml" -> "yaml"
            "xml", "html", "htm", "svg" -> "html"
            "css", "scss", "less" -> "css"
            "markdown", "md" -> "markdown"
            else -> null
        }
    }

    private val CONFIGS: Map<String, Config> = buildConfigs()

    private fun buildConfigs(): Map<String, Config> {
        val cStyle = listOf("/*" to "*/")
        val kotlinKw = setOf("fun","val","var","class","object","interface","package","import","return","if","else","when","for","while","do","try","catch","finally","throw","throws","new","this","super","null","true","false","is","as","in","out","typealias","data","sealed","enum","companion","init","constructor","private","public","protected","internal","open","final","abstract","override","suspend","inline","reified","operator","infix","external","actual","expect","lateinit","by","lazy","break","continue","yield","typeof","get","set")
        fun cLike(kw: Set<String>, nested: Boolean = false, annotations: Boolean = false, caps: Boolean = false) =
            Config(lineComments = listOf("//"), blockComments = cStyle, nestedBlock = nested, annotations = annotations, capitalizedTypes = caps, keywords = kw)
        val javaKw = setOf("class","interface","enum","record","extends","implements","package","import","public","private","protected","static","final","abstract","void","int","long","short","byte","float","double","boolean","char","new","return","if","else","for","while","do","switch","case","default","break","continue","try","catch","finally","throw","throws","this","super","null","true","false","instanceof","var","yield","sealed","permits")
        val swiftKw = setOf("func","var","let","class","struct","enum","extension","protocol","typealias","import","package","return","if","else","guard","for","while","repeat","do","try","catch","throw","throws","rethrows","in","is","as","self","super","nil","true","false","break","continue","switch","case","default","where","defer","inout","some","any","actor","await","async","public","private","fileprivate","internal","open","static","final","lazy","weak","unowned","override","required","convenience")
        val goKw = setOf("package","import","func","var","const","type","struct","interface","map","chan","go","defer","return","if","else","for","range","switch","case","default","break","continue","fallthrough","select","goto","nil","true","false")
        val rustKw = setOf("fn","let","mut","pub","struct","enum","trait","impl","mod","use","crate","self","Self","super","type","const","static","ref","move","return","if","else","match","for","while","loop","break","continue","in","as","where","unsafe","async","await","dyn","true","false")
        val cKw = setOf("int","long","short","char","void","float","double","unsigned","signed","struct","union","enum","typedef","sizeof","const","static","extern","inline","volatile","register","auto","return","if","else","for","while","do","switch","case","default","break","continue","goto","true","false","nullptr","template","class","namespace","virtual","public","private","protected","friend","operator","new","delete","this","throw","try","catch","nullptr_t")
        val jsKw = setOf("const","let","var","function","class","extends","super","this","new","return","if","else","for","while","do","switch","case","default","break","continue","try","catch","finally","throw","typeof","instanceof","in","of","void","delete","yield","async","await","static","get","set","export","import","from","as","null","undefined","true","false")
        val pyKw = setOf("def","class","return","if","elif","else","for","while","try","except","finally","with","as","import","from","lambda","pass","break","continue","raise","yield","global","nonlocal","assert","del","in","is","not","and","or","None","True","False","async","await")
        val phpKw = setOf("function","class","interface","trait","enum","namespace","use","public","private","protected","static","final","abstract","const","var","new","return","if","else","elseif","for","foreach","while","do","switch","case","default","break","continue","try","catch","finally","throw","echo","print","extends","implements","instanceof","this","null","true","false","global","isset","unset","list","array")
        val rubyKw = setOf("def","class","module","end","if","elsif","else","unless","case","when","for","while","until","begin","rescue","ensure","raise","return","yield","break","next","redo","retry","self","super","nil","true","false","and","or","not","in","do","then","alias","undef","defined?","require","include","extend","attr_accessor","attr_reader","attr_writer")
        val sqlKw = setOf("select","from","where","insert","into","values","update","set","delete","create","table","drop","alter","add","column","primary","key","foreign","references","not","null","and","or","join","left","right","inner","outer","on","group","by","order","having","limit","offset","union","all","distinct","as","case","when","then","else","end","exists","between","like","in","is","asc","desc","index","view","trigger","begin","commit","rollback","transaction")
        val shellKw = setOf("if","then","else","elif","fi","for","while","until","do","done","case","esac","function","return","break","continue","echo","export","local","readonly","declare","typeset","select","in","source","exit","set","unset","shift","eval","exec","trap","true","false")

        val m = HashMap<String, Config>()
        m["kotlin"] = cLike(kotlinKw, nested = true, annotations = true, caps = true)
        m["scala"] = cLike(kotlinKw + setOf("object","trait","extends","with","override","implicit","lazy","sealed","macro"), nested = true, annotations = true, caps = true)
        m["java"] = cLike(javaKw, annotations = true, caps = true)
        m["js"] = Config(lineComments = listOf("//"), blockComments = cStyle, templateLiteral = true, annotations = true, capitalizedTypes = false, keywords = jsKw)
        m["python"] = Config(lineComments = listOf("#"), tripleQuotes = true, annotations = true, keywords = pyKw)
        m["rust"] = Config(lineComments = listOf("//"), blockComments = cStyle, nestedBlock = true, rustRaw = true, annotations = false, capitalizedTypes = true, keywords = rustKw)
        m["go"] = cLike(goKw, caps = true)
        m["c"] = cLike(cKw, caps = true)
        m["cpp"] = cLike(cKw + setOf("constexpr","noexcept","override","typename","using"), caps = true)
        m["csharp"] = cLike(cKw + setOf("using","namespace","get","set","value","var","async","await","partial","readonly","ref","out","base","bool","string","object","dynamic","event"), annotations = true, caps = true)
        m["php"] = Config(lineComments = listOf("//", "#"), blockComments = cStyle, templateLiteral = false, backtick = true, annotations = false, capitalizedTypes = true, keywords = phpKw)
        m["ruby"] = Config(lineComments = listOf("#"), tripleQuotes = true, rubyBlock = true, templateLiteral = false, singleQuote = false, keywords = rubyKw)
        // Ruby: double-quoted strings only among '...' handled via %w not needed; singleQuote false avoids treating apostrophes? Re-enable below by config copy logic: keep false to avoid lifetime issue none. Actually ruby '...' is string; handle via doubleQuote true and single handled separately would miss tests. Use singleQuote=true:
        m["ruby"] = m["ruby"]!!.copy(singleQuote = true)
        m["swift"] = cLike(swiftKw, nested = true, annotations = true, caps = true)
        m["sql"] = Config(lineComments = listOf("--", "#"), blockComments = cStyle, sql = true, keywords = sqlKw)
        m["shell"] = Config(lineComments = listOf("#"), keywords = shellKw)
        m["json"] = Config(keywords = setOf("true", "false", "null"))
        m["yaml"] = Config(lineComments = listOf("#"), singleQuote = true, keywords = setOf("true", "false", "null", "yes", "no", "on", "off"))
        m["html"] = Config(blockComments = listOf("<!--" to "-->"), html = true, doubleQuote = true, singleQuote = true)
        m["css"] = Config(blockComments = cStyle, keywords = setOf("important", "root"))
        m["markdown"] = Config(blockComments = listOf("<!--" to "-->"), doubleQuote = false, singleQuote = false, backtick = true)
        return m
    }

    private fun sanitize(spans: List<TokenSpan>, limit: Int): List<TokenSpan> {
        val sorted = spans.filter { it.start in 0 until limit && it.end > it.start && it.end <= limit }
            .sortedWith(compareBy<TokenSpan>({ it.start }, { it.end }))
        val result = ArrayList<TokenSpan>(sorted.size)
        var lastEnd = -1
        for (s in sorted) {
            if (s.start < lastEnd) continue
            result += s; lastEnd = s.end
        }
        return result
    }

    private fun matchesAt(text: String, i: Int, limit: Int, pat: String): Boolean =
        i + pat.length <= limit && text.regionMatches(i, pat, 0, pat.length)

    private fun findFrom(text: String, pat: String, from: Int, limit: Int): Int {
        val idx = text.indexOf(pat, from)
        return if (idx < 0 || idx + pat.length > limit) -1 else idx
    }

    private fun findBlockEnd(text: String, from: Int, limit: Int, open: String, close: String, nested: Boolean): Int {
        if (!nested) {
            val idx = findFrom(text, close, from, limit)
            return if (idx < 0) limit else idx + close.length
        }
        var depth = 1; var i = from
        while (i < limit) {
            if (matchesAt(text, i, limit, open)) { depth++; i += open.length }
            else if (matchesAt(text, i, limit, close)) { depth--; i += close.length; if (depth == 0) return i }
            else i++
        }
        return limit
    }

    private fun matchHtmlComment(text: String, i: Int, limit: Int): Int? {
        if (!matchesAt(text, i, limit, "<!--")) return null
        val idx = findFrom(text, "-->", i + 4, limit)
        return if (idx < 0) limit else idx + 3
    }

    private fun parseHtmlTag(text: String, i: Int, limit: Int, out: MutableList<TokenSpan>): Int? {
        var p = i + 1
        if (p < limit && text[p] == '/') p++
        if (p >= limit || !text[p].isLetter()) {
            // <!DOCTYPE ...> / <?...?> treat as tag-ish up to >
            if (p < limit && (text[p] == '!' || text[p] == '?')) {
                var e = p
                while (e < limit && text[e] != '>') e++
                if (e < limit) { out += TokenSpan(i, e + 1, TokenType.TAG); return e + 1 }
            }
            return null
        }
        var nameEnd = p
        while (nameEnd < limit && (text[nameEnd].isLetterOrDigit() || text[nameEnd] == '-' || text[nameEnd] == '_' || text[nameEnd] == ':')) nameEnd++
        // find closing '>' respecting quotes; bail if newline-less run too long / EOF without >
        var e = nameEnd; var quote: Char? = null; var gt = -1
        while (e < limit) {
            val ch = text[e]
            if (quote != null) { if (ch == quote) quote = null }
            else if (ch == '"' || ch == '\'') quote = ch
            else if (ch == '>') { gt = e; break }
            else if (ch == '<') break
            e++
        }
        if (gt < 0) return null
        out += TokenSpan(i, nameEnd, TokenType.TAG)
        // attributes between nameEnd and gt (excluding trailing /)
        var a = nameEnd
        while (a < gt) {
            if (isIdentStart(text[a])) {
                var ae = a
                while (ae < gt && (isIdentPart(text[ae]) || text[ae] == '-' || text[ae] == ':')) ae++
                out += TokenSpan(a, ae, TokenType.ATTRIBUTE)
                a = ae
            } else a++
        }
        out += TokenSpan(gt, gt + 1, TokenType.TAG)
        return gt + 1
    }

    private fun tripleAt(text: String, i: Int, limit: Int, cfg: Config): Int? {
        val q = text[i]
        val pat = if (q == '\'') "'''" else "\"\"\""
        if (!matchesAt(text, i, limit, pat)) return null
        var p = i + 3
        while (p < limit) {
            if (text[p] == '\\' && q == '"') { p += 2; continue }
            if (matchesAt(text, p, limit, pat)) return p + 3
            p++
        }
        return limit
    }

    private fun scanQuoted(text: String, i: Int, limit: Int, open: Char, close: Char): Int {
        var p = i + 1
        while (p < limit) {
            val ch = text[p]
            if (ch == '\\') { p += 2; continue }
            if (ch == close) return p + 1
            if (ch == '\n' && open != '`') return p // unterminated single-line string ends before newline
            p++
        }
        return limit
    }

    private fun scanSqlString(text: String, i: Int, limit: Int): Int {
        var p = i + 1
        while (p < limit) {
            if (text[p] == '\'') {
                if (p + 1 < limit && text[p + 1] == '\'') { p += 2; continue } // '' escape
                return p + 1
            }
            if (text[p] == '\n') return p
            p++
        }
        return limit
    }

    private fun rustRawEnd(text: String, i: Int, limit: Int): Int? {
        var p = i + 1; var hashes = 0
        while (p < limit && text[p] == '#') { hashes++; p++ }
        if (p >= limit || text[p] != '"') return null
        val close = "\"" + "#".repeat(hashes)
        val idx = findFrom(text, close, p + 1, limit)
        return if (idx < 0) limit else idx + close.length
    }

    private fun scanNumber(text: String, i: Int, limit: Int): Int {
        var p = i
        if (text[p] == '0' && p + 1 < limit && (text[p + 1] == 'x' || text[p + 1] == 'X')) {
            p += 2; while (p < limit && (text[p].isDigit() || text[p] in 'a'..'f' || text[p] in 'A'..'F' || text[p] == '_')) p++
            return p
        }
        if (text[p] == '0' && p + 1 < limit && (text[p + 1] == 'b' || text[p + 1] == 'B')) {
            p += 2; while (p < limit && (text[p] == '0' || text[p] == '1' || text[p] == '_')) p++; return p
        }
        while (p < limit && (text[p].isDigit() || text[p] == '_')) p++
        if (p < limit && text[p] == '.' && p + 1 < limit && text[p + 1].isDigit()) {
            p++; while (p < limit && (text[p].isDigit() || text[p] == '_')) p++
        }
        if (p < limit && (text[p] == 'e' || text[p] == 'E')) {
            var q = p + 1
            if (q < limit && (text[q] == '+' || text[q] == '-')) q++
            if (q < limit && text[q].isDigit()) { p = q; while (p < limit && text[p].isDigit()) p++ }
        }
        return p
    }

    private fun isIdentStart(c: Char): Boolean = c.isLetter() || c == '_' || c == '$'
    private fun isIdentPart(c: Char): Boolean = c.isLetterOrDigit() || c == '_' || c == '$'
    private fun isAllCaps(word: String): Boolean {
        if (word.length <= 1) return true // single uppercase treated as type? handled: length1 not allcaps exclusion below
        var hasLetter = false
        for (ch in word) { if (ch.isLetter()) { hasLetter = true; if (!ch.isUpperCase()) return false } }
        return hasLetter
    }
}
