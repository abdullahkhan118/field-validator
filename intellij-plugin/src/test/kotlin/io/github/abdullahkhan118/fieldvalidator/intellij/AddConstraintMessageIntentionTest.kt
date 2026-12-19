package io.github.abdullahkhan118.fieldvalidator.intellij

import com.intellij.testFramework.fixtures.BasePlatformTestCase

class AddConstraintMessageIntentionTest : BasePlatformTestCase() {

    private val name = "field-validator: add a message to the constraint"

    private fun apply(before: String): String {
        myFixture.configureByText("T.kt", before)
        myFixture.launchAction(myFixture.findSingleIntention(name))
        return myFixture.file.text
    }

    fun testAddsToExistingArguments() {
        assertEquals("class User(@Range(min = 18, message = \"\") val age: Int)", apply("class User(@Ra<caret>nge(min = 18) val age: Int)"))
        assertEquals("message = \"".length, myFixture.caretOffset - myFixture.file.text.indexOf("message = \""))
    }

    fun testAddsArgumentsWhenThereAreNone() {
        assertEquals("class User(@NotBlank(message = \"\") val name: String)", apply("class User(@Not<caret>Blank val name: String)"))
    }

    fun testNotOfferedWithAMessageOrOnOtherAnnotations() {
        myFixture.configureByText("T.kt", "class User(@Range(min = 1, message = \"x\") val a: Int, @Deprecated(\"\") val b: Int)")
        myFixture.editor.caretModel.moveToOffset(myFixture.file.text.indexOf("Range"))
        assertTrue(myFixture.filterAvailableIntentions(name).isEmpty())
        myFixture.editor.caretModel.moveToOffset(myFixture.file.text.indexOf("Deprecated"))
        assertTrue(myFixture.filterAvailableIntentions(name).isEmpty())
    }
}
