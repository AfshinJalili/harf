package designsystem

/** A place in a source file that defines a design value instead of reading it from the theme. */
data class Violation(val path: String, val line: Int, val message: String)

/**
 * The design values [text] (the contents of the file at [path]) defines itself instead of reading
 * from the theme. Kotlin is checked for colours, lengths, shapes and fonts; XML in res/values* for
 * colours and sizes. Other files, such as vector drawables, are not checked.
 */
fun designSystemViolations(path: String, text: String): List<Violation> {
    val normalized = path.replace('\\', '/')
    val (code, rules) = when {
        normalized.endsWith(".kt") -> kotlinCode(text) to RULES
        normalized.endsWith(".xml") && Regex("""/res/values[^/]*/""").containsMatchIn(normalized) -> xmlCode(text) to VALUES_RULES
        else -> return emptyList()
    }
    return code.lines().flatMapIndexed { index, line ->
        rules.filter { it.pattern.containsMatchIn(line) }.map { Violation(path, index + 1, it.message) }
    }
}

private class Rule(val pattern: Regex, val message: String)

private val VALUES_RULES = listOf(
    Rule(Regex("""#[0-9A-Fa-f]{3,8}\b"""), "a literal colour; generate it from the tokens (GenerateDesignTokens) instead"),
    Rule(Regex("""(?<![\w.])\d+(\.\d+)?(dp|dip|sp|px)\b"""), "a literal size; generate it from the tokens (GenerateDesignTokens) instead"),
)

private val RULES = listOf(
    Rule(
        Regex("""\bColor\s*\(|\bColor\.(?!Transparent\b|Unspecified\b)[A-Z]\w*"""),
        "a literal colour; use MaterialTheme.colorScheme or HarfTheme.colors",
    ),
    Rule(
        Regex("""\b(Absolute)?(RoundedCorner|CutCorner)Shape\s*\(|\bCircleShape\b"""),
        "a literal corner shape; use HarfShape or MaterialTheme.shapes",
    ),
    Rule(Regex("""\bFontFamily\b|\bFont\s*\("""), "a font outside the theme; use MaterialTheme.typography (Vazirmatn)"),
    Rule(
        Regex("""(?<![\w.])\d+(\.\d+)?[fF]?\s*\.dp\b|\bDp\s*\("""),
        "a literal dp; use HarfSpacing, HarfSize or HarfElevation",
    ),
    Rule(Regex("""(?<![\w.])\d+(\.\d+)?[fF]?\s*\.sp\b|\bTextUnit\s*\("""), "a literal sp; use MaterialTheme.typography"),
)

/**
 * [source] with comments and string and character literals blanked to spaces, so only code is left.
 * Line breaks stay, so line numbers still match the file.
 */
private fun kotlinCode(source: String): String {
    val code = StringBuilder(source.length)
    var i = 0
    fun blankUntil(end: Int) {
        while (i < end && i < source.length) {
            code.append(if (source[i] == '\n') '\n' else ' ')
            i++
        }
    }
    /** The index just past the [quote] that closes a literal opened before [from], skipping escapes. */
    fun closing(quote: Char, from: Int): Int {
        var j = from
        while (j < source.length && source[j] != quote && source[j] != '\n') j += if (source[j] == '\\') 2 else 1
        return j + 1
    }
    while (i < source.length) {
        when {
            source.startsWith("//", i) -> blankUntil(source.indexOf('\n', i).let { if (it < 0) source.length else it })
            source.startsWith("/*", i) -> blankUntil(source.indexOf("*/", i + 2).let { if (it < 0) source.length else it + 2 })
            source.startsWith("\"\"\"", i) -> blankUntil(source.indexOf("\"\"\"", i + 3).let { if (it < 0) source.length else it + 3 })
            source[i] == '"' -> blankUntil(closing('"', i + 1))
            source[i] == '\'' -> blankUntil(closing('\'', i + 1))
            else -> code.append(source[i++])
        }
    }
    return code.toString()
}

/** [source] with XML comments blanked to spaces; line breaks stay. */
private fun xmlCode(source: String): String =
    Regex("""<!--.*?-->""", RegexOption.DOT_MATCHES_ALL).replace(source) { it.value.replace(Regex("[^\n]"), " ") }
