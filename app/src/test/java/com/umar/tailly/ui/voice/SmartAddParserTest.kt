package com.umar.tailly.ui.voice

import com.umar.tailly.data.local.EntryType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** What the SmartAddBox and voice entry understand (Figma "Smart add", "Voice review"). */
class SmartAddParserTest {

    // A Monday
    private val today = LocalDate.of(2026, 11, 9)

    private fun one(text: String): SmartItem {
        val items = SmartAddParser.parse(text, today)
        assertEquals("items for \"$text\": $items", 1, items.size)
        return items.single()
    }

    private fun money(text: String) = one(text) as SmartItem.Money
    private fun task(text: String) = one(text) as SmartItem.TaskItem
    @Test
    fun `spoken 4 for and patrol for petrol are cleaned up`() {
        // What the phone's speech service wrote for "3,000 rupees for bike petrol"
        val m = money("3,000 rupees 4 bike Patrol")
        assertEquals(300000L, m.amountPaisa)
        assertEquals("Bike Petrol", m.title)
        assertEquals("Transport", m.categoryHint)
    }


    @Test
    fun `rickshaw 300 is a transport expense`() {
        val m = money("Rickshaw 300")
        assertEquals(EntryType.EXPENSE, m.type)
        assertEquals(30000L, m.amountPaisa)
        assertEquals("Rickshaw", m.title)
        assertEquals("Transport", m.categoryHint)
        assertNull(m.accountHint)
    }

    @Test
    fun `lunch 450 cash picks food and the cash account`() {
        val m = money("lunch 450 cash")
        assertEquals(45000L, m.amountPaisa)
        assertEquals("Lunch", m.title)
        assertEquals("Food", m.categoryHint)
        assertEquals("cash", m.accountHint)
    }

    @Test
    fun `got 25000 from client is freelance income`() {
        val m = money("got 25000 from client")
        assertEquals(EntryType.INCOME, m.type)
        assertEquals(2_500_000L, m.amountPaisa)
        assertEquals("Client", m.title)
        assertEquals("Freelance", m.categoryHint)
    }

    @Test
    fun `thousands separators, k and rupee words`() {
        assertEquals(2_500_000L, money("got 25,000 from client").amountPaisa)
        assertEquals(150_000L, money("groceries 1.5k").amountPaisa)
        assertEquals(500_000L, money("rent 5 hazar").amountPaisa)
        assertEquals(30_050L, money("Rs. 300.50 chai").amountPaisa)
        assertEquals("Chai", money("Rs 120 chai").title)
    }

    @Test
    fun `call Ali tomorrow opens a task due tomorrow`() {
        val t = task("Call Ali tomorrow")
        assertEquals("Call Ali", t.title)
        assertEquals(today.plusDays(1), t.due)
        assertNull(t.timeMinutes)
    }

    @Test
    fun `kal means tomorrow and baje sets the time`() {
        val t = task("Ali ko call karna kal 5 baje")
        assertEquals(today.plusDays(1), t.due)
        assertEquals(17 * 60, t.timeMinutes)
    }

    @Test
    fun `figma voice sentence gives an expense and a task`() {
        val items = SmartAddParser.parse("Rickshaw 300 from cash, and remind me to call Ali tomorrow at 10", today)
        assertEquals(2, items.size)
        val m = items[0] as SmartItem.Money
        assertEquals(EntryType.EXPENSE, m.type)
        assertEquals(30000L, m.amountPaisa)
        assertEquals("Rickshaw", m.title)
        assertEquals("Transport", m.categoryHint)
        assertEquals("cash", m.accountHint)
        val t = items[1] as SmartItem.TaskItem
        assertEquals("Call Ali", t.title)
        assertEquals(today.plusDays(1), t.due)
        assertEquals(10 * 60, t.timeMinutes)
    }

    @Test
    fun `at 10 is a time, never an amount`() {
        val t = task("Call Ali at 10")
        assertEquals(10 * 60, t.timeMinutes)
        assertEquals(today, t.due)
    }

    @Test
    fun `pm and colon times`() {
        assertEquals(17 * 60 + 30, task("submit assignment friday 5:30pm").timeMinutes)
        assertEquals(today.plusDays(4), task("submit assignment on friday").due)
        assertEquals(21 * 60, task("call ammi tonight at 9 pm").timeMinutes)
    }

    @Test
    fun `and inside a title is kept`() {
        val m = money("lunch with friends and family 450")
        assertEquals(45000L, m.amountPaisa)
        assertEquals("Lunch with friends and family", m.title)
    }

    @Test
    fun `roman urdu debts`() {
        assertEquals(EntryType.LENT, money("Ali ko 500 udhaar diye").type)
        assertEquals("Ali", money("Ali ko 500 udhaar diye").title)
        assertEquals(EntryType.BORROWED, money("Bilal se 2000 udhaar liye").type)
        assertEquals(EntryType.GOT_BACK, money("Ali se 500 wapas mile").type)
        assertEquals(EntryType.INCOME, money("salary 80000 mili").type)
        assertEquals("Salary", money("salary 80000 mili").categoryHint)
    }

    @Test
    fun `english debts`() {
        assertEquals(EntryType.LENT, money("lent Ahmed 2000").type)
        assertEquals(EntryType.GOT_BACK, money("got back 1000 from Ahmed").type)
        assertEquals(EntryType.PAID_BACK, money("paid back Sara 700").type)
    }

    @Test
    fun `accounts with two words`() {
        assertEquals("jazzcash", money("internet bill 3200 jazz cash").accountHint)
        assertEquals("easypaisa", money("load 100 from easy paisa").accountHint)
    }

    @Test
    fun `nonsense is not read`() {
        assertTrue(SmartAddParser.parse("hello there", today).isEmpty())
        assertTrue(SmartAddParser.parse("   ", today).isEmpty())
    }

    @Test
    fun `remind me forces a task even with a number`() {
        val t = task("remind me to pay rent 5000 tomorrow")
        assertEquals("Pay rent 5000", t.title)
        assertEquals(today.plusDays(1), t.due)
    }

    // ---------- Numbers that are not amounts ----------

    @Test
    fun `a huge number never becomes a wrong amount`() {
        // Used to wrap around into a small or negative amount
        val items = SmartAddParser.parse("999999999999999999999 rupees", today)
        assertTrue("$items", items.none { it is SmartItem.Money })
    }

    @Test
    fun `a phone number in a task is not an expense`() {
        val items = SmartAddParser.parse("Call Ali 03001234567", today)
        assertTrue("$items", items.none { it is SmartItem.Money })
    }

    @Test
    fun `the biggest amount allowed still reads as money`() {
        assertEquals(10_000_000_000L, money("rent 100000000").amountPaisa)
    }

    // ---------- Spoken commands ----------

    @Test
    fun `add a task makes a task and the command is not part of its name`() {
        assertEquals("Buy milk", task("add a task buy milk").title)
        assertEquals("Buy milk", task("Add task buy milk").title)
        assertEquals("Pay the fee", task("new task pay the fee").title)
        assertEquals("Call Ali", task("create a reminder call Ali").title)
    }

    @Test
    fun `add a task keeps its date and time`() {
        val t = task("add a task submit assignment tomorrow at 5")
        assertEquals(today.plusDays(1), t.due)
    }

    @Test
    fun `a task command wins even when a number is spoken`() {
        // Without the command "buy 2 breads" could read as an expense of 2
        assertTrue(one("add a task buy 2 breads") is SmartItem.TaskItem)
    }

    @Test
    fun `add an expense is money and the command is not part of its name`() {
        val m = money("add an expense lunch 450")
        assertEquals(45000L, m.amountPaisa)
        assertEquals(EntryType.EXPENSE, m.type)
        assertEquals("Lunch", m.title)
    }

    @Test
    fun `a sentence that only starts with add is left alone`() {
        // "add" followed by something that is neither a task word nor a money word
        assertEquals(30000L, money("add rickshaw 300").amountPaisa)
    }

    @Test
    fun `add income is income`() {
        val m = money("add income salary 50000")
        assertEquals(EntryType.INCOME, m.type)
        assertEquals(5000000L, m.amountPaisa)
    }

    @Test
    fun `add a payment is an expense`() {
        val m = money("add a payment electricity 2000")
        assertEquals(EntryType.EXPENSE, m.type)
        assertEquals(200000L, m.amountPaisa)
    }

    @Test
    fun `a command after a pause starts a new item`() {
        // Spoken with a pause in between, so no "and" joins them
        val items = SmartAddParser.parse("rickshaw 300 add a task call Ali", today)
        assertEquals(2, items.size)
        assertEquals(30000L, (items[0] as SmartItem.Money).amountPaisa)
        assertEquals("Call Ali", (items[1] as SmartItem.TaskItem).title)
    }

    @Test
    fun `task then expense`() {
        val items = SmartAddParser.parse("add a task buy milk and add an expense lunch 450", today)
        assertEquals(2, items.size)
        assertEquals("Buy milk", (items[0] as SmartItem.TaskItem).title)
        assertEquals(45000L, (items[1] as SmartItem.Money).amountPaisa)
    }
}
