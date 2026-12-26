package io.github.granuch.tomesmith.library

import io.github.granuch.tomesmith.book.BookFormat
import io.github.granuch.tomesmith.data.BookStatus
import io.github.granuch.tomesmith.data.LibraryBook
import io.github.granuch.tomesmith.data.WordEntity
import org.junit.Assert.assertEquals
import org.junit.Test

class WordsTest {
    private fun word(id: Long, word: String, sentence: String, meaning: String? = null, title: String = "Книга") = BookWord(
        WordEntity(id, 1, word, meaning, sentence, 0, 0, 0, 0, null, null, 0),
        LibraryBook(1, title, "Анна Пример", null, BookFormat.FB2, BookStatus.READING, 0, null, null, null), true,
    )

    private val all = listOf(word(1, "бричка", "Вдали ехала бричку."), word(2, "полынь", "Пахло полынью.", "Горькая трава"), word(3, "ёлка", "Стояла ёлка.", title = "Зима"))

    private fun found(query: String) = all.only(query).map { it.word.id }

    @Test fun everyWordOfTheSearchHasToBeThere() {
        assertEquals(listOf(1L, 2L, 3L), found("  "))
        assertEquals("In the word and the sentence", listOf(1L), found("ВДАЛИ брич"))
        assertEquals("In the meaning", listOf(2L), found("горькая"))
        assertEquals("With or without its dots", listOf(3L), found("елка"))
        assertEquals("In the title and the authors", listOf(3L), found("зима пример"))
        assertEquals(emptyList<Long>(), found("бричка горькая"))
    }
}
