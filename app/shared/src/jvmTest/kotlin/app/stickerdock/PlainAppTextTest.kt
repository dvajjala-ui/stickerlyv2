package app.stickerdock

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * Plain app text (owner decision, 9 Dec 2026): no long dashes in what the app says. Where a sentence wants one, it gets
 * a full stop, a comma or "and" instead. This reads the UI sources and the Android strings and fails on an em dash or
 * an en dash in a string or char literal, written out or as a \u escape. Comments may keep theirs.
 *
 * Gradle runs the JVM tests in the shared module's folder (app/shared), so the paths below start there.
 */
class PlainAppTextTest {
    private val uiSources = File("src/commonMain/kotlin/app/stickerdock/ui")
    private val androidStrings = File("../androidApp/src/main/res/values/strings.xml")

    @Test fun appTextHasNoLongDashes() {
        val sources = uiSources.walkTopDown().filter { it.isFile && it.extension == "kt" }.sortedBy { it.name }.toList()
        assertTrue(sources.size >= 10, "the UI sources were not found under ${uiSources.absolutePath}")
        val found = sources.flatMap { file ->
            KotlinText.dashes(file.readText()).map { (line, text) -> "shared/${file.invariantSeparatorsPath}:$line: $text" }
        }.toMutableList()
        if (androidStrings.isFile) {
            found += AndroidText.dashes(androidStrings.readText()).map { (line, text) -> "androidApp/src/main/res/values/strings.xml:$line: $text" }
        }
        if (found.isNotEmpty()) {
            fail("Long dashes in app text. Write a full stop, a comma or \"and\" instead:\n" + found.joinToString("\n"))
        }
    }

    /** The check itself: dashes in comments never count; in a string, a template, a raw string or a char they do. */
    @Test fun theCheckIgnoresCommentsAndFindsEveryKindOfLiteral() {
        val em = "\u2014"
        val en = "\u2013"
        val sample = listOf(
            "// a line comment $em with a dash",                                  // 1
            "/* a block $em /* nested $en */ still a comment $em */",              // 2
            "/** KDoc $em with a dash */",                                         // 3
            "val ok = \"plain text, no dash\"",                                    // 4
            "val bad = \"Hello $em world\"",                                       // 5: flagged
            "val tpl = \"a \${if (x) \"b $en c\" else \"\"} d\"",                  // 6: flagged, inside a template
            "val raw = \"\"\"first line",                                          // 7
            "second $em line\"\"\"",                                               // 8: flagged, a raw string's 2nd line
            "val ch = '$em'",                                                      // 9: flagged, a char
            "val esc = \"\\u2014\"",                                               // 10: flagged, an escape
            "val quote = '\"'; val tick = '\\'' // \"not a string $em comment\"",   // 11
            "val url = \"http://example.com $em\" // a comment $em",              // 12: flagged, // in a string is no comment
            "fun `don't stop here`() = \"after a backtick name $en\"",           // 13: flagged
        ).joinToString("\n")
        assertEquals(listOf(5, 6, 8, 9, 10, 12, 13), KotlinText.dashes(sample).map { it.first })

        val xml = listOf(
            "<resources>",
            "    <!-- a comment $em is fine -->",
            "    <string name=\"a\">Plain</string>",
            "    <string name=\"b\">Not $em plain</string>",
            "    <string name=\"c\">Written as &#8212; an entity</string>",
            "</resources>",
        ).joinToString("\n")
        assertEquals(listOf(4, 5), AndroidText.dashes(xml).map { it.first })
    }
}

private val DASHES = listOf("\u2014", "\u2013", "\\u2014", "\\u2013", "&#8212;", "&#8211;", "&#x2014;", "&#x2013;")

private fun String.hasDash() = DASHES.any { contains(it, ignoreCase = true) }

/** Reads Kotlin source the way the compiler splits it into code, comments and literals; only the literals are checked. */
private object KotlinText {
    /** Every literal (or literal part between templates) that holds a long dash: the dash's line and the literal. */
    fun dashes(source: String): List<Pair<Int, String>> = Scanner(source).also { it.code(stopAtBrace = false) }.found
        .filter { (_, text) -> text.hasDash() }
        .map { (line, text) ->
            val at = DASHES.mapNotNull { dash -> text.indexOf(dash, ignoreCase = true).takeIf { it >= 0 } }.min()
            (line + text.substring(0, at).count { it == '\n' }) to text.replace('\n', ' ').take(120)
        }

    private class Scanner(private val src: String) {
        /** Literal text with the line it starts on. */
        val found = mutableListOf<Pair<Int, String>>()
        private var i = 0
        private var line = 1

        private fun at(text: String) = src.startsWith(text, i)

        private fun advance(count: Int = 1) = repeat(count) {
            if (i < src.length) { if (src[i] == '\n') line++; i++ }
        }

        /** Code to the end, or to the `}` that closes the template a `${` opened when [stopAtBrace]. */
        fun code(stopAtBrace: Boolean) {
            var depth = 0
            while (i < src.length) {
                when {
                    at("//") -> while (i < src.length && src[i] != '\n') advance()
                    at("/*") -> blockComment()
                    at("\"\"\"") -> { advance(3); string(raw = true) }
                    src[i] == '"' -> { advance(); string(raw = false) }
                    src[i] == '\'' -> char()
                    // A name in backticks may hold an apostrophe; it is no char literal.
                    src[i] == '`' -> { advance(); while (i < src.length && src[i] != '`' && src[i] != '\n') advance(); advance() }
                    src[i] == '{' -> { depth++; advance() }
                    src[i] == '}' -> {
                        advance()
                        if (stopAtBrace && depth == 0) return
                        depth--
                    }
                    else -> advance()
                }
            }
        }

        /** Kotlin block comments nest. */
        private fun blockComment() {
            var depth = 0
            while (i < src.length) {
                when {
                    at("/*") -> { depth++; advance(2) }
                    at("*/") -> { depth--; advance(2); if (depth == 0) return }
                    else -> advance()
                }
            }
        }

        private fun string(raw: Boolean) {
            val text = StringBuilder()
            var start = line
            fun keep() {
                if (text.isNotEmpty()) found += start to text.toString()
                text.clear()
            }
            while (i < src.length) {
                when {
                    raw && at("\"\"\"") -> {
                        // Quotes just before the closing three belong to the string.
                        while (at("\"\"\"\"")) { text.append('"'); advance() }
                        advance(3); keep(); return
                    }
                    !raw && src[i] == '"' -> { advance(); keep(); return }
                    !raw && src[i] == '\\' -> { text.append(src, i, minOf(i + 2, src.length)); advance(2) }
                    at("\${") -> { keep(); advance(2); code(stopAtBrace = true); start = line }
                    else -> { text.append(src[i]); advance() }
                }
            }
            keep()
        }

        private fun char() {
            val start = line
            advance()
            val text = StringBuilder()
            while (i < src.length && src[i] != '\'' && src[i] != '\n') {
                if (src[i] == '\\') { text.append(src, i, minOf(i + 2, src.length)); advance(2) } else { text.append(src[i]); advance() }
            }
            advance()
            found += start to text.toString()
        }
    }
}

/** Android string resources: every line with a long dash outside an XML comment. */
private object AndroidText {
    fun dashes(xml: String): List<Pair<Int, String>> {
        // Comments become spaces, keeping their line breaks, so line numbers stay true.
        val text = Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL).replace(xml) { match ->
            match.value.map { if (it == '\n') '\n' else ' ' }.joinToString("")
        }
        return text.lines().withIndex().filter { (_, line) -> line.hasDash() }.map { (index, line) -> (index + 1) to line.trim() }
    }
}
