package io.github.granuch.tomesmith.reader

/**
 * Divides a text that is scrolled into pieces that are read one after another, like pages. Without this every
 * small movement would be a page of its own, mostly too short to count, and the lines that stay on the screen
 * would be counted again and again.
 */
class ReadingWindow {
    private var current: Page? = null

    /** What was on the screen before, also when it was no piece of its own. */
    private var screen: Page? = null

    /**
     * [shown] is on the screen and [middle] is the character in the middle of it. Returns the next piece when
     * the reading has left the last one, and null while it goes on.
     */
    fun shown(shown: Page, middle: Int, length: Int, jumped: Boolean): Page? {
        val before = current
        val last = screen
        screen = shown
        val next = when {
            before == null -> shown
            // Text that was laid out late has appeared below the last piece, and one step has led over it. It was on the screen.
            shown.start >= before.end -> if (!jumped && last != null && last.start < before.end && last.end >= shown.start) Page(before.end, shown.end) else shown
            shown.end <= before.start -> if (!jumped && last != null && last.end > before.start && last.start <= shown.end) Page(shown.start, before.start) else shown
            // With another font the same place is shown again.
            jumped -> if (shown.start in before.start until before.end) null else shown
            // The end of the last piece has gone up over the middle, or there is nothing more to come.
            shown.end > before.end && (before.end <= middle || shown.end >= length) -> Page(before.end, shown.end)
            // Back so far that most of the last piece is below the screen.
            shown.start < before.start && shown.end - before.start < (before.end - before.start) / 2 -> Page(shown.start, before.start)
            else -> null
        } ?: return null
        current = next
        return next
    }
}
