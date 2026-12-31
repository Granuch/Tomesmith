package io.github.granuch.tomesmith.dictionary

import org.junit.Assert.assertEquals
import org.junit.Test

class PhrasesTest {
    private val phrases = listOf(
        "kick the bucket", "put up with", "make up", "make out", "make up one's mind", "give someone the cold shoulder", "pull oneself together",
        "call it a day", "in spite of", "at least", "something else", "run out of steam", "give up", "turn down", "turn off",
    ).map { Phrase(it, it.split(' ').map(::wordKey)) }

    private fun bases(key: String): Set<String> = setOf(key) + englishFormBases(key)

    /** The phrases for the word [tapped] in [text], with the words of the text that they take. */
    private fun found(text: String, tapped: String): List<Pair<String, String>> {
        val at = Regex("\\b${Regex.escape(tapped)}\\b").find(text)!!.range
        return phrasesIn(text, at, phrases, ::bases).map { it.phrase.headword to text.substring(it.start, it.end) }
    }

    @Test
    fun aPhraseIsFoundInOtherForms() {
        assertEquals(listOf("kick the bucket" to "kicked the bucket"), found("Old Tom kicked the bucket last winter.", "bucket"))
        assertEquals(listOf("kick the bucket" to "kicked the bucket"), found("Old Tom kicked the bucket last winter.", "kicked"))
        assertEquals(listOf("put up with" to "put up with"), found("He put up with her mother for years.", "up"))
        assertEquals(listOf("give up" to "gave up"), found("She gave up at last.", "gave"))
        assertEquals("Not \"off\" in \"offer\"", listOf("turn down" to "turned down"), found("She turned down his offer without a word.", "turned"))
    }

    @Test
    fun wordsInBetweenAreAllowed() {
        assertEquals(listOf("make out" to "make his face out"), found("I could not make his face out in the dark.", "make"))
        assertEquals("No more than two", emptyList<Any>(), found("I could not make his old face out in the dark.", "make"))
        assertEquals("Not over a comma", emptyList<Any>(), found("They gave, up to a point, what they could.", "gave"))
    }

    @Test
    fun wordsThatStandForOthers() {
        assertEquals(listOf("make up one's mind" to "made up his mind", "make up" to "made up"), found("He made up his mind to leave before dawn.", "made"))
        assertEquals(listOf("give someone the cold shoulder" to "gave the old man the cold shoulder"), found("She gave the old man the cold shoulder all evening.", "shoulder"))
        assertEquals(listOf("pull oneself together" to "Pull yourself together"), found("Pull yourself together, man!", "together"))
        assertEquals("The tapped word has to belong to the phrase itself", emptyList<Any>(), found("She gave the old man the cold shoulder.", "man"))
        assertEquals("A phrase that begins with such a word means it", listOf("something else" to "something else"), found("He wanted something else.", "else"))
    }

    @Test
    fun aPhraseNeedsAllItsWords() {
        assertEquals(emptyList<Any>(), found("The bucket was empty.", "bucket"))
        assertEquals("The order counts", emptyList<Any>(), found("The bucket that he would kick was red.", "bucket"))
        assertEquals("At the edge of the sentence", listOf("at least" to "At least"), found("At least he came.", "At"))
        assertEquals(listOf("in spite of" to "in spite of"), found("He came in spite of the rain", "spite"))
    }

    @Test
    fun aSelectionHasToLieInsideOfThePhrase() {
        val text = "Let's call it a day, we are all tired."
        assertEquals(listOf("call it a day" to "call it a day"), phrasesIn(text, text.indexOf("call")..text.indexOf("day") + 2, phrases, ::bases).map { it.phrase.headword to text.substring(it.start, it.end) })
        assertEquals(emptyList<Any>(), phrasesIn(text, text.indexOf("day")..text.indexOf("we") + 1, phrases, ::bases))
    }

    @Test
    fun wordsOfTheText() {
        assertEquals(listOf("don't", "one's", "well-known", "boys", "toys"), textWords("Don\u2019t \u2014 one's well-known boys' toys").map { it.key })
        assertEquals(listOf(false, true, false), textWords("a, b c").map { it.cut })
    }
}
