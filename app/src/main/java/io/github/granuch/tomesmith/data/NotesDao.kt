package io.github.granuch.tomesmith.data

import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.Query
import androidx.room3.Transaction
import io.github.granuch.tomesmith.book.folded
import kotlinx.coroutines.flow.Flow

/** What the user leaves in the books. */
@Dao
interface NotesDao {
    /** In the order of the book. */
    @Query("SELECT * FROM bookmark WHERE bookId = :bookId ORDER BY charOffset")
    fun bookmarks(bookId: Long): Flow<List<BookmarkEntity>>

    /**
     * Puts [bookmark] on the page that ends before [end], or takes away what is there. With another font a
     * page may hold several old bookmarks; they go together, because the page shows only one.
     */
    @Transaction
    suspend fun toggle(bookmark: BookmarkEntity, end: Int) {
        if (removeBookmarks(bookmark.bookId, bookmark.charOffset, end) == 0) add(bookmark)
    }

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun add(bookmark: BookmarkEntity)

    @Query("DELETE FROM bookmark WHERE bookId = :bookId AND charOffset >= :start AND charOffset < :end")
    suspend fun removeBookmarks(bookId: Long, start: Int, end: Int): Int

    @Query("DELETE FROM bookmark WHERE id = :id")
    suspend fun removeBookmark(id: Long)

    /** In the order of the book. */
    @Query("SELECT * FROM quote WHERE bookId = :bookId ORDER BY startOffset, startLetter, endOffset, endLetter")
    fun quotes(bookId: Long): Flow<List<QuoteEntity>>

    /** Marking the same words twice makes one quote, in the color of the last time. A note that is already there is never replaced. */
    @Transaction
    suspend fun save(quote: QuoteEntity) {
        val same = sameQuotes(quote.bookId, quote.startOffset, quote.endOffset, quote.startLetter, quote.endLetter)
        val free = same.firstOrNull { it.note == null }
        when {
            same.isEmpty() || quote.note != null && free == null -> add(quote)
            quote.note != null && free != null -> setNote(free.id, quote.note)
            else -> same.forEach { setColor(it.id, quote.color) }
        }
    }

    @Query("SELECT * FROM quote WHERE bookId = :bookId AND startOffset = :start AND endOffset = :end AND startLetter IS :startLetter AND endLetter IS :endLetter")
    suspend fun sameQuotes(bookId: Long, start: Int, end: Int, startLetter: Int?, endLetter: Int?): List<QuoteEntity>

    @Insert
    suspend fun add(quote: QuoteEntity)

    @Query("UPDATE quote SET note = :note WHERE id = :id")
    suspend fun setNote(id: Long, note: String?)

    @Query("UPDATE quote SET color = :color WHERE id = :id")
    suspend fun setColor(id: Long, color: QuoteColor)

    @Query("DELETE FROM quote WHERE id = :id")
    suspend fun removeQuote(id: Long)

    @Query("SELECT * FROM quote ORDER BY startOffset, startLetter, endOffset, endLetter")
    fun allQuotes(): Flow<List<QuoteEntity>>

    /** Null while the user has said nothing about the book. */
    @Query("SELECT * FROM book_review WHERE bookId = :bookId")
    fun review(bookId: Long): Flow<BookReviewEntity?>

    @Query("SELECT * FROM book_review WHERE rating IS NOT NULL")
    fun ratings(): Flow<List<BookReviewEntity>>

    /** When every quote was made. */
    @Query("SELECT createdAt FROM quote")
    fun quoteTimes(): Flow<List<Long>>

    /** Null takes the rating away. The review stays as it is. */
    @Transaction
    suspend fun rate(bookId: Long, rating: Int?, time: Long) {
        require(rating == null || rating in 1..BEST_RATING) { "No rating: $rating" }
        beginReview(bookId, time)
        setRating(bookId, rating, time)
        removeEmptyReview(bookId)
    }

    /** An empty review is the same as none. The rating stays as it is. */
    @Transaction
    suspend fun review(bookId: Long, words: String, time: Long) {
        beginReview(bookId, time)
        setReview(bookId, words.trim().ifEmpty { null }, time)
        removeEmptyReview(bookId)
    }

    @Query("INSERT OR IGNORE INTO book_review (bookId, rating, review, changedAt) VALUES (:bookId, NULL, NULL, :time)")
    suspend fun beginReview(bookId: Long, time: Long)

    @Query("UPDATE book_review SET rating = :rating, changedAt = :time WHERE bookId = :bookId")
    suspend fun setRating(bookId: Long, rating: Int?, time: Long)

    @Query("UPDATE book_review SET review = :review, changedAt = :time WHERE bookId = :bookId")
    suspend fun setReview(bookId: Long, review: String?, time: Long)

    @Query("DELETE FROM book_review WHERE bookId = :bookId AND rating IS NULL AND review IS NULL")
    suspend fun removeEmptyReview(bookId: Long)

    /** The newest one first. */
    @Query("SELECT * FROM word ORDER BY createdAt DESC, id DESC")
    fun words(): Flow<List<WordEntity>>

    @Query("SELECT * FROM word WHERE id = :id")
    fun word(id: Long): Flow<WordEntity?>

    @Query("SELECT * FROM word WHERE bookId = :bookId ORDER BY id")
    suspend fun wordsOf(bookId: Long): List<WordEntity>

    /**
     * A word that is looked up once more in the same book stays as it is, with its first sentence. Only a meaning that
     * is missing is filled in. Returns the number of the word when it is new, and null otherwise.
     */
    @Transaction
    suspend fun keep(word: WordEntity): Long? {
        val same = setOf(folded(word.word), folded(word.found))
        val old = wordsOf(word.bookId).find { folded(it.word) in same || folded(it.found) in same } ?: return add(word)
        if (old.meaning == null && word.meaning != null) fillMeaning(old.id, word.meaning)
        return null
    }

    @Insert
    suspend fun add(word: WordEntity): Long

    @Query("UPDATE word SET meaning = :meaning WHERE id = :id AND meaning IS NULL")
    suspend fun fillMeaning(id: Long, meaning: String)

    @Query("UPDATE word SET word = :word, meaning = :meaning WHERE id = :id")
    suspend fun correctWord(id: Long, word: String, meaning: String?)

    /** How the repetition of every word went until now. */
    @Query("SELECT * FROM word_review")
    fun reviews(): Flow<List<WordReviewEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun setReview(review: WordReviewEntity)

    /** The word is new again. */
    @Query("DELETE FROM word_review WHERE wordId = :wordId")
    suspend fun removeReview(wordId: Long)

    @Query("DELETE FROM word WHERE id = :id")
    suspend fun removeWord(id: Long)

    @Query("UPDATE word SET bookId = :bookId, startOffset = :start, endOffset = :end WHERE id = :id")
    suspend fun placeWord(id: Long, bookId: Long, start: Int, end: Int)

    /** What another version of the book takes over, already with its new places. */
    @Transaction
    suspend fun move(to: Long, bookmarks: List<BookmarkEntity>, quotes: List<QuoteEntity>, words: List<WordEntity> = emptyList()) {
        for (bookmark in bookmarks) {
            removeBookmark(bookmark.id)
            // The page may have one already.
            add(bookmark.copy(bookId = to))
        }
        for (quote in quotes) place(quote.id, to, quote.startOffset, quote.endOffset)
        for (word in words) placeWord(word.id, to, word.startOffset, word.endOffset)
    }

    @Query("UPDATE quote SET bookId = :bookId, startOffset = :start, endOffset = :end WHERE id = :id")
    suspend fun place(id: Long, bookId: Long, start: Int, end: Int)
}
