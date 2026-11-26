package com.umar.tailly.ui.voice

import org.junit.Assert.assertEquals
import org.junit.Test

class VoiceWordsTest {

    private val vocab = VoiceWords.vocabulary(
        listOf("Meezan Bank", "JazzCash", "Easypaisa", "Faysal Bank", "HBL", "Cash", "Food", "Transport", "Ali", "petrol", "rupees"),
    )

    @Test fun `amazon is Meezan`() = assertEquals("Meezan 500", VoiceWords.fix("amazon 500", vocab))

    @Test fun `mason is Meezan too`() = assertEquals("Meezan 500", VoiceWords.fix("mason 500", vocab))

    @Test fun `jazz cash is one word`() = assertEquals("1000 from JazzCash", VoiceWords.fix("1000 from jazz cash", vocab))

    @Test fun `easy paisa`() = assertEquals("Easypaisa 200", VoiceWords.fix("easy paisa 200", vocab))

    @Test fun `facial is Faysal`() = assertEquals("paid 300 from Faysal", VoiceWords.fix("paid 300 from facial", vocab))

    @Test fun `ordinary words stay`() = assertEquals("lunch 450 cash", VoiceWords.fix("lunch 450 cash", vocab))

    @Test fun `numbers are never names`() = assertEquals("rickshaw 300", VoiceWords.fix("rickshaw 300", vocab))

    @Test fun `patrol is petrol`() = assertEquals("bike petrol 3000", VoiceWords.fix("bike patrol 3000", vocab))

    @Test fun `pick prefers the guess in your words`() {
        val got = VoiceWords.pick(listOf("I'm a son 500", "amazon 500"), vocab) { it.any(Char::isDigit) }
        assertEquals("Meezan 500", got)
    }

    @Test fun `pick keeps the most likely when equal`() {
        val got = VoiceWords.pick(listOf("lunch 450", "launch 450"), vocab) { true }
        assertEquals("lunch 450", got)
    }

    // More ways the recognizer writes these names
    @Test fun `easy pesa`() = assertEquals("Easypaisa 200", VoiceWords.fix("easy pesa 200", vocab))

    @Test fun `mizan is Meezan`() = assertEquals("Meezan 500", VoiceWords.fix("mizan 500", vocab))

    @Test fun `me zan is Meezan`() = assertEquals("Meezan 500", VoiceWords.fix("me zan 500", vocab))

    @Test fun `jazz cache is JazzCash`() = assertEquals("JazzCash 500", VoiceWords.fix("jazz cache 500", vocab))

    @Test fun `EZ paisa`() = assertEquals("Easypaisa 200", VoiceWords.fix("EZ paisa 200", vocab))
}
