package io.github.granuch.tomesmith.book

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** On a device, because the rules for sentences are a part of Android. */
@RunWith(AndroidJUnit4::class)
class SentencesTest {
    /** The word between the brackets is the selected one. */
    private fun find(marked: String, language: String? = "en"): FoundWord? {
        val start = marked.indexOf('[')
        val end = marked.indexOf(']') - 1
        return foundWord(Passage(marked.replace("[", "").replace("]", ""), start, end), language)?.also {
            assertEquals("The place in the sentence", it.word, it.sentence.substring(it.at, it.at + it.word.length))
        }
    }

    private fun sentence(marked: String, language: String? = "en") = find(marked, language)?.sentence

    @Test fun theSentenceBeginsAndEndsAtItsOwnSigns() {
        assertEquals("It was a [b]right day.".replace("[b]", "b"), sentence("He came home. It was a [bright] day. Nobody spoke."))
        assertEquals("He came home.", sentence("[He] came home. It was a bright day."))
        assertEquals("Nobody spoke", sentence("It was a bright day! Nobody [spoke]"))
        assertEquals("Лодка ушла.", sentence("Стемнело. [Лодка] ушла. Никто не вышел.", "ru"))
    }

    @Test fun abbreviationsInitialsAndSpeechDoNotEndIt() {
        assertEquals("Then Mr. Example closed the door.", sentence("It rained. Then Mr. Example closed the [door]. It was late."))
        assertEquals("Then Mr. Example closed the door.", sentence("It rained. [Then] Mr. Example closed the door. It was late."))
        assertEquals("Там росли травы, т. е. полынь и мята.", sentence("Он молчал. Там росли травы, т. е. [полынь] и мята. Пахло дымом.", "ru"))
        assertEquals("Книгу написал А. П. Пример в деревне.", sentence("Он читал. Книгу написал А. П. Пример в [деревне]. Пахло дымом.", "ru"))
        assertEquals("— Где лодка? — спросил сторож.", sentence("Стемнело. — Где [лодка]? — спросил сторож. Никто не ответил.", "ru"))
        assertEquals("— Где лодка? — спросил сторож.", sentence("Стемнело. — Где лодка? — спросил [сторож]. Никто не ответил.", null))
        assertEquals("— Уплыла.", sentence("— Где лодка? — спросил сторож. — [Уплыла]. — Когда? — Ночью.", "ru"))
        assertEquals("The end of a word is no short form", "«Уплыла!»", sentence("Он крикнул. «[Уплыла]!» — Ночью?", "ru"))
        assertEquals("Они жили на ул. Лесной.", sentence("Он кивнул. Они жили на ул. [Лесной]. Пахло дымом.", "ru"))
    }

    @Test fun signsAndHyphensAroundTheWordDoNotBelongToIt() {
        assertEquals(FoundWord("bright", "It was a \u201Cbright\u201D day.", 10), find("It was a [\u201Cbright\u201D] day."))
        assertEquals("Invisible hyphens and line breaks", FoundWord("wellknown", "A wellknown place.", 2), find("A  [well\u00ADknown] \n place."))
        assertEquals(FoundWord("по-прежнему", "Всё по-прежнему тихо.", 4), find("Всё [по-прежнему] тихо.", "ru"))
    }

    @Test fun onlyAFewWordsAreAWord() {
        assertEquals("in spite of", find("He went [in spite of] the rain.")?.word)
        assertNull(find("He [went in spite of] the rain."))
        assertNull(find("He went[, ]but he came back."))
        assertNull(find("In [1925] he came back."))
    }

    @Test fun aVeryLongSentenceIsCutAroundTheWord() {
        val long = (1..60).joinToString(" ") { "word$it," } + " [here] " + (61..120).joinToString(" ") { "word$it," } + " end."
        val found = find(long)!!
        assertEquals("here", found.word)
        assertTrue(found.sentence, found.sentence.length in 200..300 && found.sentence.startsWith("\u2026word") && found.sentence.endsWith(",\u2026"))
        val early = find("[Here] " + (1..120).joinToString(" ") { "word$it," } + " end.")!!
        assertTrue(early.sentence, early.at == 0 && early.sentence.endsWith("\u2026"))
    }
}
