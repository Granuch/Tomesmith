package io.github.granuch.tomesmith.library

import io.github.granuch.tomesmith.book.folded
import io.github.granuch.tomesmith.data.VersionFacts

/** Several files of one book that was changed over time. [old] begins with the newest of them. */
data class VersionGroup(val newest: VersionFacts, val old: List<VersionFacts>)

/**
 * Finds older versions of the same book. The title alone says little: many files are called "Unknown".
 * The number that programs write into a book stays the same in all its versions, so it decides when
 * there is one, and the authors when there is none. What the user wanted to keep is not offered again.
 */
fun versions(books: List<VersionFacts>): List<VersionGroup> = groups(books)
    .map { VersionGroup(it.first(), it.drop(1).filterNot(VersionFacts::kept)) }
    .filter { it.old.isNotEmpty() }
    .sortedByDescending { it.newest.modifiedAt }

/** Versions of one book together, the newest of them first. Those whose file is gone come last. */
private fun groups(books: List<VersionFacts>): List<List<VersionFacts>> = books
    .groupBy { book ->
        val mark = book.identifier?.let { "id $it" } ?: book.authors?.let { "by ${folded(it)}" } ?: "book ${book.id}"
        listOf(book.format, folded(book.title), book.seriesNumber, mark)
    }
    .values.filter { it.size > 1 }
    .map { group -> group.sortedWith(compareByDescending<VersionFacts> { it.modifiedAt }.thenByDescending { it.id }) }

/**
 * The id of the version that stands for all of them, for every older version of a book. The time that was read before a
 * book was changed belongs to the same book. What the user wanted to keep is a book of its own.
 */
fun sameBooks(books: List<VersionFacts>): Map<Long, Long> = buildMap {
    for (group in groups(books.filterNot(VersionFacts::kept))) group.drop(1).forEach { put(it.id, group.first().id) }
}

/** The book [id] with all its other versions. */
fun allVersions(id: Long, books: List<VersionFacts>): List<Long> {
    val same = sameBooks(books)
    val one = same[id] ?: id
    return (listOf(id, one) + same.filterValues { it == one }.keys).distinct()
}
