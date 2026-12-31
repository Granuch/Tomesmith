package io.github.granuch.tomesmith.translation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MarksTest {
    private fun marked(html: String): String? = unmarked(html).let { answer -> answer.marked?.let { answer.text.substring(it.first, it.last + 1) } }

    @Test
    fun theSentenceGoesInWithItsWordMarked() {
        assertEquals("Fish &amp; <b>chips</b> &lt;3", markedHtml("Fish & chips <3", 7, 12))
        assertEquals("Without a word", "a &gt; b", markedHtml("a > b", 2, 2))
        assertEquals("Places outside are kept inside", "<b>ab</b>", markedHtml("ab", -1, 9))
    }

    @Test
    fun theAnswerComesOutAsText() {
        val answer = unmarked("Лодка медленно дрейфовала к <b>берегу</b> реки.")
        assertEquals("Лодка медленно дрейфовала к берегу реки.", answer.text)
        assertEquals("берегу", marked("Лодка медленно дрейфовала к <b>берегу</b> реки."))
        assertEquals("Рыба & чипсы <3", unmarked("Рыба &amp; чипсы &lt;3").text)
        assertEquals("a\u00A0b é é", unmarked("a&nbsp;b &#233; &#xE9;").text)
        assertEquals("Unknown names stay", "&nope; & ;", unmarked("&nope; & ;").text)
    }

    @Test
    fun aMarkWithoutWordsIsNoMark() {
        assertEquals("Signs at the ends are left out", "Ты тянешь меня за ногу", marked("«<b>Ты тянешь меня за ногу»,</b> — сказал моряк."))
        assertNull("Lost", unmarked("Корабль был на виду у земли.").marked)
        assertNull("Empty", unmarked("Он <b> </b>пришёл.").marked)
        assertNull("Not closed", unmarked("Он <b>пришёл.").marked)
        assertNull("Twice", unmarked("<b>Он</b> <b>пришёл</b>.").marked)
        assertEquals("Он пришёл.", unmarked("<b>Он</b> <b>пришёл</b>.").text)
        assertEquals("Other tags are left out", "a b", unmarked("<i>a</i> <span class=\"x\">b</span>").text)
    }
}
