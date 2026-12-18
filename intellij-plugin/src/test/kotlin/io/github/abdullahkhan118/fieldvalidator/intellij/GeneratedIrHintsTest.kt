package io.github.abdullahkhan118.fieldvalidator.intellij

import com.intellij.codeInsight.hints.presentation.PresentationFactory
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import org.jetbrains.kotlin.psi.KtFile

/** The IR-only parts the IntelliJ plugin draws as grey blocks, computed from the source. */
class GeneratedIrHintsTest : BasePlatformTestCase() {

    private val imports = "import io.github.abdullahkhan118.fieldvalidator.annotations.*\n\n"

    private fun hints(source: String): List<GeneratedIrHints.Hint> {
        val file = myFixture.configureByText("T.kt", imports + source) as KtFile
        return GeneratedIrHints.collect(file)
    }

    private fun GeneratedIrHints.Hint.text() = lines.joinToString("\n")

    private fun lineOf(offset: Int) = myFixture.editor.document.getLineNumber(offset)

    private fun lineContaining(text: String) = lineOf(myFixture.file.text.indexOf(text))

    fun testClassWithoutBodyGetsJustTheInitBlockAtMemberIndentation() {
        val hints = hints("data class User(\n    @Range(min = 18) val age: Int,\n    @Email val email: String,\n)")
        assertEquals(1, hints.size)
        val hint = hints.single()
        assertEquals(myFixture.file.text.length, hint.offset)
        // No braces of our own: the Kotlin plugin draws them around its generated block for body-less classes.
        assertEquals(listOf("init {", "    validate()", "}"), hint.lines)
        assertEquals(4, hint.extraIndent)
        assertTrue(hint.tooltip, hint.tooltip.contains("runs right after the constructor properties are assigned"))
    }

    fun testClassWithBodyGetsStartAndEndBlocksAndSetterChecks() {
        val hints = hints(
            """
            class Settings(@Range(min = 1, max = 10) var retries: Int) {
                @NotBlank val label: String = "x"
                fun other() = 1
            }
            """.trimIndent(),
        )
        val start = hints.single { "validate()" in it.text() }
        assertEquals(lineContaining("class Settings"), lineOf(start.offset))
        assertFalse(start.above)
        assertEquals(4, start.extraIndent)

        val end = hints.single { "validateBody()" in it.text() }
        assertTrue("shown above the closing brace", end.above)
        assertEquals(listOf("init {", "    validateBody()", "}"), end.lines)
        assertTrue(end.tooltip.contains("runs after every property initializer"))

        val setter = hints.single { "set(value)" in it.text() }
        assertEquals(listOf("set(value) {", "    check(value) // @Range(min = 1, max = 10)", "    field = value", "}"), setter.lines)
    }

    fun testUseSiteTargetsAreShownAsTheConstraint() {
        val setter = hints("class A(@field:Range(min = 18) var age: Int)").single { "set(value)" in it.text() }
        assertTrue(setter.text(), setter.text().contains("check(value) // @Range(min = 18)"))
    }

    fun testOwnValidateFunctionMakesTheGeneratedOneValidateConstraints() {
        val start = hints(
            """
            class Order(@Range(min = 1) val quantity: Int) {
                fun validate() {}
            }
            """.trimIndent(),
        ).single()
        assertTrue(start.text(), start.text().contains("validateConstraints()"))
    }

    fun testPlainParametersAreCheckedFirst() {
        val hint = hints("class Account(@Range(min = 1) amount: Int)").single()
        assertTrue(hint.tooltip, hint.tooltip.contains("before any field is assigned"))
        assertTrue(hint.text(), hint.text().contains("check(amount) // @Range(min = 1)"))
        assertFalse("no init block without constructor properties", hint.text().contains("init {"))
    }

    fun testFunctionsShowTheirEntryChecks() {
        val hints = hints(
            """
            fun register(@NotBlank handle: String, other: Int) {
                println(handle)
            }
            fun short(@Positive n: Int) = n
            fun plain(n: Int) = n
            """.trimIndent(),
        )
        assertEquals(2, hints.size)
        val register = hints.first()
        assertEquals(lineContaining("fun register"), lineOf(register.offset))
        assertEquals(listOf("check(handle) // @NotBlank"), register.lines)
        assertTrue(register.tooltip.contains("checked on entry"))
        assertEquals(listOf("check(n) // @Positive"), hints.last().lines)
    }

    fun testWithoutPrimaryConstructorTheCallIsShownAtTheEndOfSuperDelegatingConstructors() {
        val hints = hints(
            """
            class Person {
                @NotBlank val name: String
                constructor(name: String) { this.name = name }
                constructor() : this("x")
            }
            """.trimIndent(),
        )
        val calls = hints.filter { "validateBody()" in it.text() }
        assertEquals("only the constructor that delegates to super", 1, calls.size)
        assertEquals(lineContaining("constructor(name: String)"), lineOf(calls.single().offset))
        assertEquals(listOf("validateBody()"), calls.single().lines)
        assertTrue(calls.single().tooltip.contains("appended to the end of this constructor"))
    }

    fun testNothingForUnconstrainedCode() {
        assertEquals(emptyList<GeneratedIrHints.Hint>(), hints("class Plain(val a: Int) { var b = 2 }\nfun f(x: Int) = x"))
    }

    fun testCodeIsColouredLikeKotlin() {
        fun keys(line: String) = CodeBlockPresentation.tokens(line).filter { it.first.isNotBlank() }.associate { it.first to it.second }
        assertEquals(com.intellij.openapi.editor.DefaultLanguageHighlighterColors.KEYWORD, keys("init {")["init"])
        assertEquals(com.intellij.openapi.editor.DefaultLanguageHighlighterColors.FUNCTION_CALL, keys("    validate()")["validate"])
        val comment = CodeBlockPresentation.tokens("check(value) // @Range(min = 1)").last()
        assertEquals("// @Range(min = 1)", comment.first)
        assertEquals(com.intellij.openapi.editor.DefaultLanguageHighlighterColors.LINE_COMMENT, comment.second)
        assertEquals("tokens cover the whole line", "    set(value) {", CodeBlockPresentation.tokens("    set(value) {").joinToString("") { it.first })
    }

    fun testHintsRenderAsPresentations() {
        val hint = hints("data class User(@Range(min = 18) val age: Int)").single()
        val presentation = GeneratedIrInlayProvider.render(PresentationFactory(myFixture.editor), myFixture.editor, hint)
        assertTrue(presentation.width > 0)
        assertTrue(presentation.height > 0)
    }
}
