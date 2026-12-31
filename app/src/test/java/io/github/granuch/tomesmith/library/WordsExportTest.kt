package io.github.granuch.tomesmith.library

import io.github.granuch.tomesmith.book.BookFormat
import io.github.granuch.tomesmith.data.BookStatus
import io.github.granuch.tomesmith.data.LibraryBook
import io.github.granuch.tomesmith.data.WordEntity
import io.github.granuch.tomesmith.translation.Translated
import org.junit.Assert.assertEquals
import org.junit.Test

class WordsExportTest {
    private val book = LibraryBook(3, "Treasure Island", "R. L. Stevenson", null, BookFormat.FB2, BookStatus.READING, 1, null, null, null)
    private fun word(id: Long, word: String, meaning: String?, sentence: String, found: String) =
        BookWord(WordEntity(id, 3, word, meaning, sentence, sentence.indexOf(found), found.length, 0, 0, null, null, 1_000 + id), book, true)

    @Test
    fun everyWordBecomesACardThatAnkiKnowsAgain() {
        val words = listOf(
            word(1, "kick the bucket", "to die", "Old Tom kicked the bucket.", "kicked the bucket"),
            word(2, "tab", null, "A <tab>\there & \"there\"\nand on.", "tab"),
        )
        val text = wordsForAnki(words, mapOf(1L to Translated("El viejo Tom estiró la pata.", 13..26)))
        assertEquals(
            listOf(
                "#separator:tab", "#html:true", "#guid column:1", "#tags column:4",
                "tomesmith-1-1001\tOld Tom <b>kicked the bucket</b>.\t<b>kick the bucket</b><br><br>to die<br><br>El viejo Tom <b>estiró la pata</b>.<br><br><small>Treasure Island, R. L. Stevenson</small>\tTomesmith",
                "tomesmith-2-1002\tA &lt;<b>tab</b>&gt; here &amp; &quot;there&quot; and on.\t<b>tab</b><br><br><small>Treasure Island, R. L. Stevenson</small>\tTomesmith",
            ),
            text.trimEnd('\n').split('\n'),
        )
    }
}
