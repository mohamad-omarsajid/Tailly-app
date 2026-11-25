package com.umar.tailly.ui.common

import org.junit.Assert.assertEquals
import org.junit.Test

/** How paisa turn into the text on screen. Whole rupees show no decimals; anything with paisa shows two. */
class MoneyFormatTest {

    @Test fun `whole rupees have no decimals`() = assertEquals("1,500", MoneyFormat.amount(1_500_00))

    @Test fun `paisa always show two digits`() {
        assertEquals("150.50", MoneyFormat.amount(150_50))
        assertEquals("150.05", MoneyFormat.amount(150_05))
        assertEquals("0.07", MoneyFormat.amount(7))
    }

    @Test fun `thousands are grouped with commas`() = assertEquals("1,203,340", MoneyFormat.amount(1_203_340_00))

    @Test fun `the biggest amount is exact to the last paisa`() =
        assertEquals("99,999,999.99", MoneyFormat.amount(9_999_999_999))

    @Test fun `negative amounts use a real minus sign`() = assertEquals("−900", MoneyFormat.amount(-900_00))

    @Test fun `zero is zero`() = assertEquals("0", MoneyFormat.amount(0))
}
