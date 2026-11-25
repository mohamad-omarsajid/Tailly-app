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

    // ---------- Exact maths: no Double anywhere ----------

    @Test fun `tenths add up exactly`() = assertEquals(30L, type("0.1 + 0.2").resultPaisa())
    @Test fun `a price times three is exact`() = assertEquals(59_97L, type("19.99 × 3").resultPaisa())
    @Test fun `dividing rounds to the nearest paisa`() = assertEquals(3_33L, type("10 ÷ 3").resultPaisa())
    @Test fun `a number ending in a dot still counts`() = assertEquals(15_000L, type("150.").resultPaisa())
    @Test fun `a second dot in one number is ignored`() = assertEquals(15_05L, type("15.0.5").resultPaisa())
    @Test fun `leading zero is replaced by the next digit`() = assertEquals("7", type("07").text)

    // ---------- The size limit (Rs 10 crore) ----------

    @Test fun `the biggest amount allowed can be typed and saved`() {
        val e = type("100000000")
        assertEquals(10_000_000_000L, e.resultPaisa())
        assertEquals(false, e.isTooLarge)
    }

    @Test fun `a tenth digit is not accepted`() = assertEquals("999999999", type("9999999999").text)

    @Test fun `over the limit is no amount and says so`() {
        val e = type("999999999")
        assertNull(e.resultPaisa())
        assertEquals(true, e.isTooLarge)
    }

    @Test fun `a sum that passes the limit is caught too`() {
        val e = type("90000000 + 90000000")
        assertNull(e.resultPaisa())
        assertEquals(true, e.isTooLarge)
    }

    @Test fun `an absurd product never crashes`() {
        val e = type("999999999 × 999999999 × 999999999")
        assertNull(e.resultPaisa())
        assertEquals(true, e.isTooLarge)
    }

    @Test fun `a balance may be zero when the screen allows it`() =
        assertEquals(0L, AmountExpression(allowZero = true).apply { digit('0') }.resultPaisa())
}
