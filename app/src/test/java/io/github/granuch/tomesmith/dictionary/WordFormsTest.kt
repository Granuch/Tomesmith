package io.github.granuch.tomesmith.dictionary

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WordFormsTest {
    @Test
    fun wordsAreComparedWithoutSmallDifferences() {
        assertEquals("ребенок", wordKey("  Ребёнок, "))
        assertEquals("замок", wordKey("за\u0301мок"))
        assertEquals("don't", wordKey("\u201Cdon\u2019t\u201D"))
        assertEquals("give up", wordKey("give\n up"))
        assertEquals("well-known", wordKey("well\u2011known"))
    }

    @Test
    fun theBasicWordIsAmongTheGuesses() {
        val forms = mapOf(
            "houses" to "house", "boys" to "boy", "cities" to "city", "ties" to "tie", "wolves" to "wolf", "knives" to "knife", "boxes" to "box", "watches" to "watch", "goes" to "go",
            "stopped" to "stop", "called" to "call", "loved" to "love", "cried" to "cry", "running" to "run", "making" to "make", "lying" to "lie", "studying" to "study", "falling" to "fall",
            "darkest" to "dark", "happier" to "happy", "larger" to "large", "bigger" to "big", "quickly" to "quick", "happily" to "happy", "gently" to "gentle", "possibly" to "possible",
            "ran" to "run", "went" to "go", "children" to "child", "saw" to "see", "better" to "good", "was" to "be", "thought" to "think", "boy's" to "boy", "boys'" to "boys", "goin'" to "going",
        )
        for ((form, base) in forms) assertTrue("$form: ${englishBases(form)}", base in englishBases(form))
    }

    @Test
    fun aFormTellsWhichPartOfSpeechIsMeant() {
        val parts = mapOf(
            ("ran" to "run") to "verb", ("running" to "run") to "verb", ("housed" to "house") to "verb", ("saw" to "see") to "verb", ("mice" to "mouse") to "noun", ("crises" to "crisis") to "noun",
            ("wolves" to "wolf") to "noun", ("better" to "good") to "adjective", ("better" to "well") to null, ("strangest" to "strange") to "adjective", ("houses" to "house") to null, ("leaves" to "leave") to null,
        )
        for ((pair, part) in parts) assertEquals("$pair", part, partOfSpeech(pair.first, pair.second))
    }

    @Test
    fun shortAndSimpleWordsAreLeftAlone() {
        for (word in listOf("glass", "bus", "this", "red", "king", "house", "thing", "she")) assertEquals(word, emptyList<String>(), englishBases(word).filter { it != "king" })
    }

    @Test
    fun theRulesAreOnlyForEnglish() {
        assertTrue(mayBeEnglish("houses", "en-GB"))
        assertTrue(mayBeEnglish("houses", null))
        assertFalse(mayBeEnglish("houses", "fr"))
        assertFalse(mayBeEnglish("дома", null))
        assertFalse(mayBeEnglish("stra\u00DFe", null))
    }

    @Test
    fun theDistanceCountsLetters() {
        assertEquals(0, distance("lamp", "lamp", 4))
        assertEquals(2, distance("бричечка", "бричка", 4))
        assertEquals(4, distance("lamp", "house", 4))
    }
}
