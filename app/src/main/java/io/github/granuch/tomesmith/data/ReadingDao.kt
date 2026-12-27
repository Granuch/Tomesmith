package io.github.granuch.tomesmith.data

import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.Query
import androidx.room3.Transaction
import androidx.room3.Update
import androidx.room3.Upsert
import io.github.granuch.tomesmith.book.BookFormat
import kotlinx.coroutines.flow.Flow

data class ReadTime(
    val bookId: Long,
    val zone: String,
    val startedAt: Long,
    val readMs: Long,
    /** For the speed: how much was read, in the unit of the book, and the whole time it took; see [ReadingDao.paces]. */
    val length: Long = 0,
    val paceMs: Long = 0,
)

/** How much of a book was read, in its own unit, and how long it took. */
data class BookPace(val bookId: Long, val format: BookFormat, val length: Long, val readMs: Long)

/** How long a book was read. */
data class BookReadTime(val bookId: Long, val readMs: Long)

/** A page that was read, from [start] to [end] in the text. */
data class ReadPage(val openedAt: Long, val zone: String, val readMs: Long, val start: Int, val end: Int)

data class SessionTime(val id: Long, val bookId: Long, val zone: String, val startedAt: Long, val readMs: Long)

/** The whole reading history in a few numbers. */
data class ReadingSummary(val books: Int, val reading: Int, val finished: Int, val readMs: Long, val lastReadAt: Long?)

/** A place and a status that come from another reader. */
data class TransferredBook(val position: ReadingPositionEntity, val status: BookStatus)

@Dao
interface ReadingDao {
    /** All books together or none. */
    @Transaction
    suspend fun takeOver(books: List<TransferredBook>) {
        for (book in books) {
            savePosition(book.position)
            setStatus(book.position.bookId, book.status)
        }
    }

    @Query("UPDATE book SET status = :status WHERE id = :bookId")
    suspend fun setStatus(bookId: Long, status: BookStatus)

    /**
     * The last page of a book of this [length] was turned to. Somebody who only leafs back and forth has not read
     * the book again: that takes at least half of it since the last time.
     */
    @Transaction
    suspend fun finish(bookId: Long, time: Long, zone: String, length: Int) {
        setStatus(bookId, BookStatus.FINISHED)
        val last = lastFinish(bookId)
        if (last == null || readSince(bookId, last) >= length / 2) saveFinish(BookFinishEntity(bookId = bookId, finishedAt = time, zone = zone))
    }

    /** A year without a day says nothing about when it was, so then everything that was read here counts as later. */
    @Query("SELECT MAX(CASE WHEN yearOnly THEN 0 ELSE finishedAt END) FROM book_finish WHERE bookId = :bookId")
    suspend fun lastFinish(bookId: Long): Long?

    @Query(
        """
        SELECT COALESCE(SUM(v.endOffset - v.startOffset), 0) FROM page_visit v JOIN reading_session s ON s.id = v.sessionId
        WHERE s.bookId = :bookId AND v.countedMs > 0 AND v.openedAt > :time
        """,
    )
    suspend fun readSince(bookId: Long, time: Long): Long

    @Upsert
    suspend fun saveFinish(finish: BookFinishEntity)

    @Query("DELETE FROM book_finish WHERE id = :id")
    suspend fun removeFinish(id: Long)

    /** What the user says about a finished book without a day. [old] is what they have said before, and null for [new] takes it back. */
    @Transaction
    suspend fun answer(bookId: Long, old: BookFinishEntity?, new: BookFinishEntity?, leftOut: Boolean) {
        if (new != null) saveFinish(new.copy(id = old?.id ?: 0)) else if (old != null) removeFinish(old.id)
        if (leftOut) leaveOut(WithoutYearEntity(bookId)) else takeIn(bookId)
    }

    @Upsert
    suspend fun leaveOut(book: WithoutYearEntity)

    @Query("DELETE FROM without_year WHERE bookId = :bookId")
    suspend fun takeIn(bookId: Long)

    @Query("SELECT bookId FROM without_year")
    fun leftOut(): Flow<List<Long>>

    @Query("SELECT * FROM book_finish ORDER BY finishedAt")
    fun finishes(): Flow<List<BookFinishEntity>>

    @Query("SELECT * FROM book_finish WHERE bookId = :bookId ORDER BY finishedAt")
    fun finishesOf(bookId: Long): Flow<List<BookFinishEntity>>

    @Query("SELECT * FROM reading_position WHERE bookId = :bookId")
    suspend fun position(bookId: Long): ReadingPositionEntity?

    @Upsert
    suspend fun savePosition(position: ReadingPositionEntity)

    /** The book to open on launch: the one read last, if its file is still there and it is not over. */
    @Query(
        """
        SELECT p.bookId FROM reading_position p JOIN book b ON b.id = p.bookId
        WHERE b.status NOT IN ('FINISHED', 'DROPPED') AND EXISTS (SELECT 1 FROM book_file f WHERE f.bookId = p.bookId)
        ORDER BY p.updatedAt DESC LIMIT 1
        """,
    )
    suspend fun lastBook(): Long?

    @Query(
        """
        SELECT (SELECT COUNT(*) FROM book) AS books,
            (SELECT COUNT(*) FROM book WHERE status = 'READING') AS reading,
            (SELECT COUNT(*) FROM book WHERE status = 'FINISHED') AS finished,
            (SELECT COALESCE(SUM(countedMs), 0) FROM page_visit) AS readMs,
            (SELECT MAX(openedAt) FROM page_visit WHERE countedMs > 0) AS lastReadAt
        """,
    )
    suspend fun summary(): ReadingSummary

    @Insert
    suspend fun startSession(session: ReadingSessionEntity): Long

    @Insert
    suspend fun addVisit(visit: PageVisitEntity): Long

    @Update
    suspend fun updateVisit(visit: PageVisitEntity)

    /**
     * Counts the whole time of a page and not only the part that counts as reading: otherwise the limit
     * for idle time would decide about the speed that it depends on. After five minutes nobody was there.
     */
    @Query(
        """
        SELECT s.bookId, b.format, SUM(v.endOffset - v.startOffset) AS length, SUM(v.shownMs) AS readMs
        FROM page_visit v JOIN reading_session s ON s.id = v.sessionId JOIN book b ON b.id = s.bookId
        WHERE v.countedMs > 0 AND v.shownMs <= 300000
        GROUP BY s.bookId
        """,
    )
    fun paces(): Flow<List<BookPace>>

    @Query("SELECT s.bookId AS bookId, SUM(v.countedMs) AS readMs FROM page_visit v JOIN reading_session s ON s.id = v.sessionId GROUP BY s.bookId")
    fun bookTimes(): Flow<List<BookReadTime>>

    /** Everything that was read in [bookIds], in the order of time. */
    @Query(
        """
        SELECT v.openedAt, s.zone, v.countedMs AS readMs, v.startOffset AS start, v.endOffset AS `end`
        FROM page_visit v JOIN reading_session s ON s.id = v.sessionId
        WHERE s.bookId IN (:bookIds) AND v.countedMs > 0 ORDER BY v.openedAt
        """,
    )
    fun readPages(bookIds: List<Long>): Flow<List<ReadPage>>

    @Query("SELECT finishedAt FROM book_finish WHERE bookId IN (:bookIds) ORDER BY finishedAt")
    fun finishTimes(bookIds: List<Long>): Flow<List<Long>>

    /** Removes a session with its pages. The place in the book stays. */
    @Query("DELETE FROM reading_session WHERE id = :id")
    suspend fun deleteSession(id: Long)

    /** Sessions in which something was really read. */
    @Query(
        """
        SELECT s.id, s.bookId, s.zone, s.startedAt, SUM(v.countedMs) AS readMs
        FROM reading_session s JOIN page_visit v ON v.sessionId = s.id
        GROUP BY s.id HAVING SUM(v.countedMs) > 0
        """,
    )
    fun sessionTimes(): Flow<List<SessionTime>>

    /**
     * Reading time in pieces of a quarter of an hour. Every time zone differs from UTC by whole
     * quarters, so a piece always belongs to one local day and one local hour.
     */
    @Query(
        """
        SELECT s.bookId AS bookId, s.zone AS zone, v.openedAt / 900000 * 900000 AS startedAt, SUM(v.countedMs) AS readMs,
            SUM(CASE WHEN v.shownMs <= 300000 THEN v.endOffset - v.startOffset ELSE 0 END) AS length,
            SUM(CASE WHEN v.shownMs <= 300000 THEN v.shownMs ELSE 0 END) AS paceMs
        FROM page_visit v JOIN reading_session s ON s.id = v.sessionId
        WHERE v.countedMs > 0
        GROUP BY s.bookId, s.zone, v.openedAt / 900000
        """,
    )
    fun readTimes(): Flow<List<ReadTime>>
}
