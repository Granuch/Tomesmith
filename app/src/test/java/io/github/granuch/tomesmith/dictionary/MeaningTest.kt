package io.github.granuch.tomesmith.dictionary

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MeaningTest {
    private fun meaning(type: Char, text: String) = meaningOf(listOf(MeaningPart(type, text)))

    private fun gray(sound: String) = "/<font color=\"gray\">$sound</font>/"

    private val lamp = meaning(
        'h',
        "<div>${listOf("a", "b", "c", "d").joinToString(", ", transform = ::gray)}<br>\n<div><font class=\"grammar\" color=\"green\">noun</font></div><ol><li><ol><li><div>лампа</div></li><li><div>лампочка</div></li></ol>" +
            "<div>device producing light</div></li><li><div>светильник</div></li></ol></div>",
    )

    @Test
    fun aMeaningOfFreeDictIsShort() {
        assertEquals("/a/, /b/\nnoun\n1. лампа, лампочка\ndevice producing light\n2. светильник", lamp.text)
        fun styled(style: MeaningStyle) = lamp.styles.filter { it.style == style }.map { lamp.text.substring(it.start, it.end) }
        assertEquals(listOf("noun"), styled(MeaningStyle.ITALIC))
        assertEquals(listOf("a", "b"), styled(MeaningStyle.FAINT))
        assertEquals("лампа, лампочка; device producing light; светильник", lamp.short)
    }

    private fun items(vararg words: String) = "<ol>${words.joinToString("") { "<li><div>$it</div></li>" }}</ol>"

    private val noun = "<div><font class=\"grammar\" color=\"green\">noun</font></div>"

    @Test
    fun whatStandsInsideOfASenseIsNotNumberedLikeASense() {
        val long = "one of the twelve divisions of an astrological chart"
        val house = meaning('h', "<div>$noun<ol><li><div>дом</div>${items("human abode", long)}</li><li>${items("дом", "династия")}<div>familiar descendance</div></li></ol></div>")
        assertEquals("noun\n1. дом\n\u2003\u2022 human abode\n\u2003\u2022 $long\n2. дом, династия\nfamiliar descendance", house.text)
        assertEquals("дом; human abode; $long; дом, династия; familiar descendance", house.short)
    }

    @Test
    fun theWordsOfAnOnlySenseAreNoSenses() {
        val goose = meaning('h', "<div>$noun${items("гусь", "гусыня")}<div>a grazing waterfowl</div></div>")
        assertEquals("noun\nгусь, гусыня\na grazing waterfowl", goose.text)
        val mouse = meaning('h', "<div>$noun${items("мышь", "мышка")}${items("computing: input device", "shy person")}</div>")
        assertEquals("noun\nмышь, мышка\n1. computing: input device\n2. shy person", mouse.text)
    }

    @Test
    fun thePartOfSpeechIsKnown() {
        assertEquals("noun", lamp.grammar)
        assertEquals("verb", meaning('m', "[rʌn]\nv.\nбежать").grammar)
        assertNull(meaning('m', "бежать").grammar)
    }

    @Test
    fun aMeaningOfWiktionaryIsAList() {
        val text = meaning('h', "<i>noun</i><br><ol><li>house, building (a residential building)</li><li>home &amp; hearth</li></ol>")
        assertEquals("noun\n1. house, building (a residential building)\n2. home & hearth", text.text)
        assertEquals("house, building (a residential building); home & hearth", text.short)
    }

    @Test
    fun nothingActiveGetsThrough() {
        val text = meaning('h', "word<script>alert(1)</script><img src=\"http://example.com/a.png\" alt=\"no\"><style>b{}</style> <a href=\"http://example.com\">link</a>")
        assertEquals("word link", text.text)
    }

    @Test
    fun linesOfPlainTextAndXdxfStay() {
        assertEquals("one\ntwo", meaning('m', "one\r\ntwo\n").text)
        val text = meaning('x', "<k>lamp</k>\n<co>(old)</co> лампа\n<ex>a small lamp</ex>")
        assertEquals("lamp\n(old) лампа\na small lamp", text.text)
        assertTrue(text.styles.any { it.style == MeaningStyle.BOLD && it.start == 0 && it.end == 4 })
        assertEquals("[læmp]\nлампа", meaningOf(listOf(MeaningPart('t', "læmp"), MeaningPart('m', "лампа"))).text)
    }

    @Test
    fun aLongMeaningIsCutAtAWord() {
        val short = meaning('m', "light ".repeat(100)).short!!
        assertTrue(short.length <= 161 && short.endsWith("light\u2026"))
        assertNull(meaning('m', "/læmp/\nnoun").short)
        assertFalse(meaning('m', "a".repeat(100_000)).text.length > 30_000)
    }
}
