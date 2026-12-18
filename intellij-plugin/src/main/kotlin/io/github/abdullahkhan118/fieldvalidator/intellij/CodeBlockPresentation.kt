package io.github.abdullahkhan118.fieldvalidator.intellij

import com.intellij.codeInsight.hints.presentation.BasePresentation
import com.intellij.openapi.editor.DefaultLanguageHighlighterColors
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.editor.HighlighterColors
import com.intellij.openapi.editor.colors.EditorFontType
import com.intellij.openapi.editor.colors.TextAttributesKey
import com.intellij.openapi.editor.markup.TextAttributes
import com.intellij.ui.JBColor
import com.intellij.util.ui.GraphicsUtil
import java.awt.Color
import java.awt.Font
import java.awt.FontMetrics
import java.awt.Graphics2D

/**
 * Kotlin code drawn like the Kotlin plugin draws compiler-plugin declarations: the editor's own font, Kotlin syntax
 * colours from the current colour scheme, on the inlay background with rounded corners.
 */
class CodeBlockPresentation(private val editor: Editor, val lines: List<String>) : BasePresentation() {

    private val scheme get() = editor.colorsScheme
    private val metrics: FontMetrics get() = editor.contentComponent.getFontMetrics(scheme.getFont(EditorFontType.PLAIN))

    override val width: Int get() = lines.maxOf { metrics.stringWidth(it) } + 2 * PADDING_X
    override val height: Int get() = lines.size * editor.lineHeight + 2 * PADDING_Y

    override fun paint(g: Graphics2D, attributes: TextAttributes) {
        val config = GraphicsUtil.setupAAPainting(g)
        try {
            g.color = background()
            g.fillRoundRect(0, 0, width, height, ARC, ARC)
            val ascent = metrics.ascent + (editor.lineHeight - metrics.height) / 2
            lines.forEachIndexed { index, line ->
                var x = PADDING_X
                val y = PADDING_Y + index * editor.lineHeight + ascent
                tokens(line).forEach { (text, key) ->
                    val tokenAttributes = scheme.getAttributes(key)
                    val font = scheme.getFont(EditorFontType.forJavaStyle(tokenAttributes?.fontType ?: Font.PLAIN))
                    g.font = font
                    g.color = tokenAttributes?.foregroundColor ?: scheme.defaultForeground
                    g.drawString(text, x, y)
                    x += editor.contentComponent.getFontMetrics(font).stringWidth(text)
                }
            }
        } finally {
            config.restore()
        }
    }

    override fun toString(): String = lines.joinToString("\n")

    private fun background(): Color =
        scheme.getAttributes(DefaultLanguageHighlighterColors.INLAY_DEFAULT)?.backgroundColor
            ?: JBColor(Color(0xF0, 0xF0, 0xF0), Color(0x3C, 0x3F, 0x41))

    companion object {
        /** Left padding inside the background, so callers can line the text up with the code columns. */
        const val PADDING_X = 6
        private const val PADDING_Y = 2
        private const val ARC = 8

        private val KEYWORDS = setOf("init", "private", "fun", "set", "get", "field", "val", "var", "constructor", "this", "return")
        private val TOKEN = Regex("""(//.*$)|("(?:[^"\\]|\\.)*")|([A-Za-z_][A-Za-z0-9_]*)|(\s+)|(.)""")

        /** Splits a line into coloured tokens: comments, strings, keywords, function calls and plain text. */
        fun tokens(line: String): List<Pair<String, TextAttributesKey>> = TOKEN.findAll(line).map { match ->
            val text = match.value
            val key = when {
                match.groups[1] != null -> DefaultLanguageHighlighterColors.LINE_COMMENT
                match.groups[2] != null -> DefaultLanguageHighlighterColors.STRING
                match.groups[3] != null && text in KEYWORDS -> DefaultLanguageHighlighterColors.KEYWORD
                match.groups[3] != null && line.substring(match.range.last + 1).trimStart().startsWith("(") ->
                    DefaultLanguageHighlighterColors.FUNCTION_CALL
                else -> HighlighterColors.TEXT
            }
            text to key
        }.toList()
    }
}
