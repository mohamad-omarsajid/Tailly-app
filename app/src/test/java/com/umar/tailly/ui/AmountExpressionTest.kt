package com.umar.tailly.ui

import com.umar.tailly.ui.common.AmountExpression
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The Add entry keypad: typing, quick sums and their result in paisa. */
class AmountExpressionTest {

    private fun type(keys: String): AmountExpression = AmountExpression().apply {
        keys.split(' ').filter { it.isNotEmpty() }.forEach { k ->
            if (k in AmountExpression.OPERATORS) operator(k) else k.forEach { digit(it) }
        }
    }

    @Test fun `plain number`() = assertEquals(45_000L, type("450").resultPaisa())
    @Test fun `figma example 300 plus 150`() = assertEquals(45_000L, type("300 + 150").resultPaisa())
    @Test fun `times before plus`() = assertEquals(70_000L, type("100 + 200 × 3").resultPaisa())
    @Test fun `decimals stop at two places`() = assertEquals(15_055L, type("150.555").resultPaisa())
    @Test fun `trailing operator is ignored`() = assertEquals(30_000L, type("300 +").resultPaisa())
    @Test fun `nothing typed means no amount`() = assertNull(type("").resultPaisa())
    @Test fun `zero is not an amount`() = assertNull(type("0").resultPaisa())
    @Test fun `negative result is not an amount`() = assertNull(type("100 − 300").resultPaisa())
    @Test fun `divide by zero is not an amount`() = assertNull(type("100 ÷ 0").resultPaisa())

    @Test fun `backspace removes a digit then an operator`() {
        val e = type("300 + 15")
        e.backspace(); assertEquals("300 + 1", e.text)
        e.backspace(); e.backspace(); assertEquals("300", e.text)
    }

    @Test fun `a second operator replaces the first`() = assertEquals("300 −", type("300 + −").text)

    @Test fun `editing an amount puts it back as typed`() {
        assertEquals("150.5", AmountExpression.plain(15_050))
        assertEquals("450", AmountExpression(45_000).text)
    }
}
