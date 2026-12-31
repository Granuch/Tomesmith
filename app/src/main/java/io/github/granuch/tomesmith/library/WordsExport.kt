package io.github.granuch.tomesmith.library

import io.github.granuch.tomesmith.translation.Translated

internal const val PLAIN_TEXT = "text/plain"

/** The name of the file for Anki. */
internal const val ANKI_FILE = "Tomesmith words.txt"

/**
 * The words as a text file that Anki imports into its basic kind of card: on the front the sentence with the word in
 * bold, on the back the word, its meaning and the sentence in the language of the user, if [translations] has it.
 * Every card has an id of its own, made of the number of the word and the time when it was kept, so that importing
 * the file again updates the cards instead of making new ones, and a word that a restored backup gives the same
 * number is still another card.
 */
fun wordsForAnki(words: List<BookWord>, translations: Map<Long, Translated>): String = buildString {
    append("#separator:tab\n#html:true\n#guid column:1\n#tags column:4\n")
    for (item in words) {
        val word = item.word
        val start = word.foundAt.coerceIn(0, word.sentence.length)
        val end = (word.foundAt + word.foundLength).coerceIn(start, word.sentence.length)
        val front = html(word.sentence.substring(0, start)) + "<b>" + html(word.sentence.substring(start, end)) + "</b>" + html(word.sentence.substring(end))
        val back = buildList {
            add("<b>" + html(word.word) + "</b>")
            word.meaning?.let { add(html(it)) }
            translations[word.id]?.let { translated ->
                val marked = translated.marked
                add(
                    if (marked == null) html(translated.text)
                    else html(translated.text.substring(0, marked.first)) + "<b>" + html(translated.text.substring(marked.first, marked.last + 1)) + "</b>" + html(translated.text.substring(marked.last + 1)),
                )
            }
            add("<small>" + html(listOfNotNull(item.book.title, item.book.authors).joinToString(", ")) + "</small>")
        }.joinToString("<br><br>")
        append("tomesmith-").append(word.id).append('-').append(word.createdAt).append('\t').append(front).append('\t').append(back).append("\tTomesmith\n")
    }
}

/** Text in HTML on one line, without the signs that would end a field or a card. */
private fun html(text: String): String = buildString(text.length) {
    for (c in text) {
        when (c) {
            '&' -> append("&amp;")
            '<' -> append("&lt;")
            '>' -> append("&gt;")
            '"' -> append("&quot;")
            '\t', '\n', '\r', '\u2028', '\u2029' -> append(' ')
            else -> append(c)
        }
    }
}
