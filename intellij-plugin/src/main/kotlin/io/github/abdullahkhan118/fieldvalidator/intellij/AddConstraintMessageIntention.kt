package io.github.abdullahkhan118.fieldvalidator.intellij

import com.intellij.codeInsight.intention.PsiElementBaseIntentionAction
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.project.Project
import com.intellij.psi.PsiElement
import com.intellij.psi.util.PsiTreeUtil
import org.jetbrains.kotlin.name.Name
import org.jetbrains.kotlin.psi.KtAnnotationEntry
import org.jetbrains.kotlin.psi.KtPsiFactory
import org.jetbrains.kotlin.psi.KtStringTemplateExpression

/**
 * Alt+Enter on a constraint annotation without a message: adds `message = ""` and puts the caret between the quotes.
 * Pairs with `requireMessages`, which makes a missing message a compile error.
 */
class AddConstraintMessageIntention : PsiElementBaseIntentionAction() {

    override fun getFamilyName(): String = "field-validator: add a message to the constraint"

    override fun getText(): String = familyName

    override fun isAvailable(project: Project, editor: Editor?, element: PsiElement): Boolean {
        val entry = entry(element) ?: return false
        return entry.shortName?.asString() in GeneratedCode.CONSTRAINT_ANNOTATIONS + RULE &&
            entry.valueArguments.none { it.getArgumentName()?.asName?.asString() == "message" }
    }

    override fun invoke(project: Project, editor: Editor?, element: PsiElement) {
        val entry = entry(element) ?: return
        val factory = KtPsiFactory(project)
        val argument = factory.createArgument(factory.createExpression("\"\""), Name.identifier("message"))
        val list = entry.valueArgumentList
        val added = if (list == null) {
            entry.add(factory.createCallArguments("(message = \"\")"))
        } else {
            list.addArgument(argument)
        }
        val literal = PsiTreeUtil.findChildOfType(added, KtStringTemplateExpression::class.java) ?: return
        editor?.caretModel?.moveToOffset(literal.textRange.startOffset + 1)
    }

    private fun entry(element: PsiElement): KtAnnotationEntry? = PsiTreeUtil.getParentOfType(element, KtAnnotationEntry::class.java, false)

    private companion object {
        val RULE = setOf("Check")
    }
}
