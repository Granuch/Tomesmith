package io.github.granuch.tomesmith.settings

/** What can stand above and below the page. Stored by name. */
enum class LineItem {
    CLOCK, BATTERY, BOOK_TITLE, CHAPTER_TITLE, CHAPTER, PAGE, PAGES_LEFT_IN_CHAPTER, PERCENT, TIME_LEFT_IN_CHAPTER, TIME_LEFT_IN_BOOK, READ_TODAY
}

/** Where it can stand. There is no middle at the top, because the camera is there. */
enum class LinePlace(val isTop: Boolean) { TOP_LEFT(true), TOP_RIGHT(true), BOTTOM_LEFT(false), BOTTOM_MIDDLE(false), BOTTOM_RIGHT(false) }

/** The lines above and below the page, the same for all books. A place that is missing in [items] is as it was at the beginning. */
data class PageLines(val items: Map<LinePlace, List<LineItem>> = emptyMap(), val chapterBar: Boolean = true) {
    fun at(place: LinePlace): List<LineItem> = items[place] ?: DEFAULT.getValue(place)

    operator fun contains(item: LineItem): Boolean = LinePlace.entries.any { item in at(it) }

    val hasTop: Boolean get() = LinePlace.entries.any { it.isTop && at(it).isNotEmpty() }
    val hasBottom: Boolean get() = LinePlace.entries.any { !it.isTop && at(it).isNotEmpty() }

    /**
     * Puts [item] to this [place] or takes it away. Nothing stands on the page twice, so it leaves the place where it was
     * before. When the place is full, what has been there the longest makes room.
     */
    fun toggled(place: LinePlace, item: LineItem): PageLines {
        val here = at(place)
        val now = if (item in here) here - item else (here + item).takeLast(MOST)
        return copy(items = LinePlace.entries.associateWith { if (it == place) now else at(it) - item })
    }

    /** One line of text for the settings and the backup. */
    fun encode(): String = LinePlace.entries.joinToString(";") { "${it.name}=${at(it).joinToString(",")}" } + ";$BAR=$chapterBar"

    companion object {
        /** So many things fit into one place. */
        const val MOST = 2
        private const val BAR = "CHAPTER_BAR"

        private val DEFAULT = mapOf(
            LinePlace.TOP_LEFT to listOf(LineItem.CLOCK, LineItem.CHAPTER),
            LinePlace.TOP_RIGHT to listOf(LineItem.BATTERY),
            LinePlace.BOTTOM_LEFT to listOf(LineItem.PAGE),
            LinePlace.BOTTOM_MIDDLE to listOf(LineItem.TIME_LEFT_IN_CHAPTER, LineItem.TIME_LEFT_IN_BOOK),
            LinePlace.BOTTOM_RIGHT to listOf(LineItem.PERCENT),
        )

        /** What is unknown, for example from a newer version, is left out, and what is missing is as at the beginning. */
        fun decode(text: String?): PageLines {
            val values = text.orEmpty().split(';').filter { '=' in it }.associate { it.substringBefore('=') to it.substringAfter('=') }
            val items = LinePlace.entries.mapNotNull { place ->
                values[place.name]?.let { names -> place to names.split(',').mapNotNull { name -> LineItem.entries.find { it.name == name } }.distinct().take(MOST) }
            }.toMap()
            return PageLines(items, values[BAR]?.toBooleanStrictOrNull() ?: true)
        }
    }
}
