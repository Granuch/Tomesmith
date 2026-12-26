package io.github.granuch.tomesmith.stats

/** Books that stand side by side: how high the shelves are, and how thick the books on each of them. All in dp. */
data class Shelves(val height: Float, val rows: List<List<Float>>)

internal const val SPINE_GAP = 2f

/** How shelves look with up to [books] books: the [height], the [thinnest] book, and the room that one takes on average. */
private enum class ShelfSize(val books: Int, val height: Float, val thinnest: Float, val room: Float) {
    FEW(12, 228f, 34f, 62f),
    SOME(30, 176f, 26f, 37f),
    MANY(Int.MAX_VALUE, 150f, 20f, 28.5f),
}

private const val THICKEST = 100f

/**
 * Puts books on shelves of this [width], in their order. The longer one of [times] is, the thicker is its book. The
 * more books there are, the lower are the shelves and the thinner the books, so that a whole year stays in sight. All
 * shelves are about equally full: no book stands alone on the last one.
 */
fun shelve(times: List<Long>, width: Float): Shelves {
    val size = ShelfSize.entries.first { times.size <= it.books }
    if (times.isEmpty()) return Shelves(size.height, emptyList())
    // On a very narrow screen one book still has its place.
    val perShelf = (width / size.room).toInt().coerceAtLeast(1)
    val shelves = (times.size + perShelf - 1) / perShelf
    val longest = times.max().coerceAtLeast(1)
    fun books(scale: Float) = times.map { size.thinnest + (THICKEST - size.thinnest) * scale * it / longest }
    // As thick as the shelves allow.
    var low = 0f
    var high = 1f
    repeat(20) {
        val middle = (low + high) / 2
        if (shelvesFor(books(middle), width) <= shelves) low = middle else high = middle
    }
    val all = books(low)
    var from = 0
    return Shelves(size.height, evenly(all, shelves, width).map { count -> all.subList(from, from + count).also { from += count } })
}

private fun shelvesFor(books: List<Float>, width: Float): Int {
    var shelves = 1
    var used = 0f
    for (book in books) {
        if (used > 0 && used + book > width) {
            shelves++
            used = 0f
        }
        used += book + SPINE_GAP
    }
    return shelves
}

/** How many books stand on each of the [shelves], so that the empty rest is spread over all of them. */
private fun evenly(books: List<Float>, shelves: Int, width: Float): List<Int> {
    val count = books.size
    val sums = FloatArray(count + 1)
    books.forEachIndexed { i, book -> sums[i + 1] = sums[i] + book + SPINE_GAP }
    // The least waste when the first books stand on so many shelves, and how many of them are on the last one.
    var waste = DoubleArray(count + 1) { if (it == 0) 0.0 else Double.POSITIVE_INFINITY }
    val taken = Array(shelves) { IntArray(count + 1) }
    for (shelf in 0 until shelves) {
        val next = DoubleArray(count + 1) { Double.POSITIVE_INFINITY }
        for (end in 1..count) {
            for (from in end - 1 downTo 0) {
                val rest = width - (sums[end] - sums[from] - SPINE_GAP)
                // A single book may be wider than the shelf. A shelf that is just full may look too full by a rounding error.
                if (rest < -0.1 && from < end - 1) break
                val sum = waste[from] + rest.toDouble() * rest
                if (sum < next[end]) {
                    next[end] = sum
                    taken[shelf][end] = end - from
                }
            }
        }
        waste = next
    }
    val rows = ArrayDeque<Int>()
    var end = count
    for (shelf in shelves - 1 downTo 0) {
        rows.addFirst(taken[shelf][end])
        end -= taken[shelf][end]
    }
    return rows
}
