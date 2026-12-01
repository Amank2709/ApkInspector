package ai.protectt.apkinspector.util

import ai.protectt.apkinspector.R
import android.content.Context
import android.graphics.Typeface
import android.text.Spannable
import android.text.SpannableStringBuilder
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.util.TypedValue
import androidx.core.content.ContextCompat

/** Colours pulled once from the active (day/night) theme. */
data class CodeColors(
    val bg: Int,
    val fg: Int,
    val directive: Int,
    val opcode: Int,
    val string: Int,
    val register: Int,
    val comment: Int,
    val type: Int,
    val label: Int,
    val number: Int,
    val gutter: Int,
    val currentLine: Int,
    val hit: Int,
    val hitActive: Int
) {
    companion object {
        fun from(context: Context): CodeColors {
            fun attr(id: Int): Int {
                val out = TypedValue()
                return if (context.theme.resolveAttribute(id, out, true)) {
                    if (out.resourceId != 0) ContextCompat.getColor(context, out.resourceId)
                    else out.data
                } else 0
            }
            return CodeColors(
                bg = attr(R.attr.codeBg),
                fg = attr(R.attr.codeFg),
                directive = attr(R.attr.codeDirective),
                opcode = attr(R.attr.codeOpcode),
                string = attr(R.attr.codeString),
                register = attr(R.attr.codeRegister),
                comment = attr(R.attr.codeComment),
                type = attr(R.attr.codeType),
                label = attr(R.attr.codeLabel),
                number = attr(R.attr.codeNumber),
                gutter = attr(R.attr.codeGutter),
                currentLine = attr(R.attr.codeCurrentLine),
                hit = ContextCompat.getColor(context, R.color.search_hit),
                hitActive = ContextCompat.getColor(context, R.color.search_hit_active)
            )
        }
    }
}

interface Highlighter {
    fun highlight(line: String, colors: CodeColors): CharSequence
}

private fun SpannableStringBuilder.paint(
    range: IntRange,
    color: Int,
    bold: Boolean = false
) {
    if (range.isEmpty()) return
    val end = (range.last + 1).coerceAtMost(length)
    if (range.first >= end || range.first < 0) return
    setSpan(ForegroundColorSpan(color), range.first, end, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
    if (bold) {
        setSpan(StyleSpan(Typeface.BOLD), range.first, end, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
    }
}

object PlainHighlighter : Highlighter {
    override fun highlight(line: String, colors: CodeColors): CharSequence = line
}

object SmaliHighlighter : Highlighter {

    private val COMMENT = Regex("#.*")
    private val DIRECTIVE = Regex("""(^|\s)\.[a-zA-Z][a-zA-Z0-9_-]*""")
    private val LABEL = Regex("""(^\s*):[\w\u0024\-.]+""")
    private val OPCODE = Regex("""^\s{2,}([a-z][a-z0-9\-/]*)""")
    private val REGISTER = Regex("""\b[vp]\d{1,3}\b""")
    private val TYPE = Regex("""L[\w\u0024/\-.]+;""")
    private val NUMBER = Regex("""(?<![\w.])(0x[0-9a-fA-F]+|-?\d+(\.\d+)?[LlFfDdSst]?)\b""")
    private val STRING = Regex("\"([^\"\\\\]|\\\\.)*\"")

    override fun highlight(line: String, colors: CodeColors): CharSequence {
        if (line.isEmpty()) return line
        val sb = SpannableStringBuilder(line)
        val trimmed = line.trimStart()
        if (trimmed.startsWith("#")) {
            sb.paint(line.indices, colors.comment)
            return sb
        }

        NUMBER.findAll(line).forEach { sb.paint(it.range, colors.number) }
        REGISTER.findAll(line).forEach { sb.paint(it.range, colors.register) }
        TYPE.findAll(line).forEach { sb.paint(it.range, colors.type) }

        OPCODE.find(line)?.groups?.get(1)?.let { g ->
            if (!trimmed.startsWith(".") && !trimmed.startsWith(":")) {
                sb.paint(g.range, colors.opcode, bold = true)
            }
        }
        DIRECTIVE.findAll(line).forEach {
            val start = it.range.first + (if (it.value.startsWith(".")) 0 else 1)
            sb.paint(start..it.range.last, colors.directive, bold = trimmed.startsWith("."))
        }
        LABEL.find(line)?.let {
            val start = line.indexOf(':', it.range.first)
            if (start >= 0) sb.paint(start..it.range.last, colors.label)
        }
        STRING.findAll(line).forEach { sb.paint(it.range, colors.string) }
        COMMENT.find(line)?.let { match ->
            val insideString = STRING.findAll(line).any { match.range.first in it.range }
            if (!insideString) sb.paint(match.range, colors.comment)
        }
        return sb
    }
}

object JavaHighlighter : Highlighter {

    private val KEYWORDS = setOf(
        "abstract", "assert", "boolean", "break", "byte", "case", "catch", "char", "class",
        "const", "continue", "default", "do", "double", "else", "enum", "extends", "final",
        "finally", "float", "for", "goto", "if", "implements", "import", "instanceof", "int",
        "interface", "long", "native", "new", "package", "private", "protected", "public",
        "return", "short", "static", "strictfp", "super", "switch", "synchronized", "this",
        "throw", "throws", "transient", "try", "void", "volatile", "while", "var", "record",
        "sealed", "permits", "yield", "true", "false", "null"
    )

    private val WORD = Regex("""[A-Za-z_\u0024][A-Za-z0-9_\u0024]*""")
    private val NUMBER = Regex("""(?<![\w.])(0[xX][0-9a-fA-F_]+|\d[\d_]*(\.[\d_]+)?([eE][+-]?\d+)?[LlFfDd]?)""")
    private val STRING = Regex("\"([^\"\\\\]|\\\\.)*\"")
    private val CHAR = Regex("'([^'\\\\]|\\\\.)*'")
    private val ANNOTATION = Regex("""@[A-Za-z_][A-Za-z0-9_.]*""")
    private val LINE_COMMENT = Regex("//.*")
    private val BLOCK_COMMENT = Regex("""/\*.*|.*\*/|^\s*\*.*""")
    private val CALL = Regex("""([A-Za-z_\u0024][A-Za-z0-9_\u0024]*)\s*\(""")

    override fun highlight(line: String, colors: CodeColors): CharSequence {
        if (line.isEmpty()) return line
        val sb = SpannableStringBuilder(line)
        val trimmed = line.trimStart()

        // Whole-line comments first: nothing else in them needs colour.
        if (trimmed.startsWith("//") || trimmed.startsWith("/*") || trimmed.startsWith("*")) {
            sb.paint(line.indices, colors.comment)
            return sb
        }

        NUMBER.findAll(line).forEach { sb.paint(it.range, colors.number) }

        CALL.findAll(line).forEach { match ->
            val name = match.groupValues[1]
            if (name !in KEYWORDS) {
                match.groups[1]?.let { sb.paint(it.range, colors.opcode) }
            }
        }

        WORD.findAll(line).forEach { match ->
            val word = match.value
            when {
                word in KEYWORDS -> sb.paint(match.range, colors.directive, bold = true)
                // Types start with a capital letter by convention.
                word.first().isUpperCase() -> sb.paint(match.range, colors.type)
            }
        }

        ANNOTATION.findAll(line).forEach { sb.paint(it.range, colors.label) }
        CHAR.findAll(line).forEach { sb.paint(it.range, colors.string) }
        STRING.findAll(line).forEach { sb.paint(it.range, colors.string) }
        LINE_COMMENT.find(line)?.let { match ->
            val insideString = STRING.findAll(line).any { match.range.first in it.range }
            if (!insideString) sb.paint(match.range, colors.comment)
        }
        BLOCK_COMMENT.find(line)?.let { sb.paint(it.range, colors.comment) }
        return sb
    }
}

object XmlHighlighter : Highlighter {

    private val TAG = Regex("""</?[\w:.\-]+|/?>""")
    private val ATTR = Regex("""[\w:.\-]+(?==)""")
    private val STRING = Regex("\"([^\"]*)\"")
    private val COMMENT = Regex("""<!--.*?-->""")
    private val DECL = Regex("""<\?.*?\?>""")

    override fun highlight(line: String, colors: CodeColors): CharSequence {
        if (line.isEmpty()) return line
        val sb = SpannableStringBuilder(line)
        TAG.findAll(line).forEach { sb.paint(it.range, colors.directive) }
        ATTR.findAll(line).forEach { sb.paint(it.range, colors.opcode) }
        STRING.findAll(line).forEach { sb.paint(it.range, colors.string) }
        DECL.findAll(line).forEach { sb.paint(it.range, colors.comment) }
        COMMENT.findAll(line).forEach { sb.paint(it.range, colors.comment) }
        return sb
    }
}
