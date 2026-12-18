package io.github.abdullahkhan118.fieldvalidator.intellij

import com.intellij.codeInsight.hints.FactoryInlayHintsCollector
import com.intellij.codeInsight.hints.ImmediateConfigurable
import com.intellij.codeInsight.hints.InlayHintsCollector
import com.intellij.codeInsight.hints.InlayHintsProvider
import com.intellij.codeInsight.hints.InlayHintsSink
import com.intellij.codeInsight.hints.NoSettings
import com.intellij.codeInsight.hints.SettingsKey
import com.intellij.codeInsight.hints.presentation.InlayPresentation
import com.intellij.codeInsight.hints.presentation.PresentationFactory
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.editor.colors.EditorFontType
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import org.jetbrains.kotlin.psi.KtFile
import javax.swing.JComponent
import javax.swing.JPanel

/**
 * Draws what field-validator's IR phase inserts as grey code blocks in the editor, next to the Kotlin plugin's own
 * block for FIR-declared members: `init { validate() }` after the constructor properties, `init { validateBody() }`
 * at the end of the class, the checks in constrained setters, and the checks at function entry.
 * Computed from the source (see [GeneratedIrHints]), so it shows without building.
 */
@Suppress("UnstableApiUsage")
class GeneratedIrInlayProvider : InlayHintsProvider<NoSettings> {

    override val key: SettingsKey<NoSettings> = KEY
    override val name: String = "field-validator: code added by the compiler plugin (IR)"
    override val previewText: String? = null

    override fun createSettings(): NoSettings = NoSettings()

    override fun createConfigurable(settings: NoSettings): ImmediateConfigurable = object : ImmediateConfigurable {
        override fun createComponent(listener: com.intellij.codeInsight.hints.ChangeListener): JComponent = JPanel()
    }

    override fun getCollectorFor(file: PsiFile, editor: Editor, settings: NoSettings, sink: InlayHintsSink): InlayHintsCollector? {
        if (file !is KtFile) return null
        return object : FactoryInlayHintsCollector(editor) {
            override fun collect(element: PsiElement, editor: Editor, sink: InlayHintsSink): Boolean {
                // Everything is computed in one pass over the file, at its root.
                if (element !is KtFile) return true
                GeneratedIrHints.collect(element).forEach { hint ->
                    sink.addBlockElement(
                        offset = hint.offset,
                        relatesToPrecedingText = !hint.above,
                        showAbove = hint.above,
                        priority = 0,
                        presentation = render(factory, editor, hint),
                    )
                }
                return false
            }
        }
    }

    companion object {
        val KEY: SettingsKey<NoSettings> = SettingsKey("field.validator.generated.ir")

        fun render(factory: PresentationFactory, editor: Editor, hint: GeneratedIrHints.Hint): InlayPresentation {
            // Line the code text up with the editor's columns: anchor indentation plus the member indentation.
            val columns = indentOf(editor, hint.anchor.textRange.startOffset) + hint.extraIndent
            val spaceWidth = editor.contentComponent.getFontMetrics(editor.colorsScheme.getFont(EditorFontType.PLAIN)).charWidth(' ')
            val left = (columns * spaceWidth - CodeBlockPresentation.PADDING_X).coerceAtLeast(0)
            val code = factory.withTooltip(hint.tooltip, CodeBlockPresentation(editor, hint.lines))
            return factory.inset(code, left = left, right = 0, top = 2, down = 2)
        }

        private fun indentOf(editor: Editor, offset: Int): Int {
            val document = editor.document
            if (offset !in 0..document.textLength) return 0
            val lineStart = document.getLineStartOffset(document.getLineNumber(offset))
            return document.charsSequence.subSequence(lineStart, offset).takeWhile { it == ' ' || it == '\t' }.length
        }
    }
}
