package io.github.granuch.tomesmith.translation

/** A translated sentence. [marked] is where the looked-up words are in [text], when the engine has kept their mark. */
data class Translated(val text: String, val marked: IntRange?)

/** [sentence] as the engine takes it: HTML, with the words from [start] up to [end] marked. */
internal fun markedHtml(sentence: String, start: Int, end: Int): String {
    val from = start.coerceIn(0, sentence.length)
    val to = end.coerceIn(from, sentence.length)
    if (from == to) return escaped(sentence)
    return escaped(sentence.substring(0, from)) + "<b>" + escaped(sentence.substring(from, to)) + "</b>" + escaped(sentence.substring(to))
}

/**
 * The answer of the engine as plain text, and where its mark is. A mark that is lost, empty or broken is no mark: the
 * words are then simply not marked, rather than marked in a wrong place.
 */
internal fun unmarked(html: String): Translated {
    val text = StringBuilder()
    var open = -1
    var marked: IntRange? = null
    var broken = false
    var i = 0
    while (i < html.length) {
        val c = html[i]
        when {
            c == '<' -> {
                val end = html.indexOf('>', i)
                if (end < 0) {
                    text.append(html, i, html.length)
                    break
                }
                when (html.substring(i + 1, end).trim().lowercase()) {
                    "b" -> if (open < 0 && marked == null) open = text.length else broken = true
                    "/b" -> if (open >= 0) {
                        marked = open until text.length
                        open = -1
                    } else {
                        broken = true
                    }
                }
                i = end + 1
            }
            c == '&' -> {
                val end = html.indexOf(';', i)
                val entity = if (end in i + 2..i + 10) entity(html.substring(i + 1, end)) else null
                if (entity == null) {
                    text.append(c)
                    i++
                } else {
                    text.append(entity)
                    i = end + 1
                }
            }
            else -> {
                text.append(c)
                i++
            }
        }
    }
    val result = text.toString()
    val range = marked?.takeIf { !broken && open < 0 }?.let { trimmed(result, it) }
    return Translated(result, range)
}

/** Without spaces and signs at both ends: the engine sometimes takes a quotation mark or a comma along. */
private fun trimmed(text: String, range: IntRange): IntRange? {
    var first = range.first
    var last = range.last
    while (first <= last && !text[first].isLetterOrDigit()) first++
    while (last >= first && !text[last].isLetterOrDigit()) last--
    return if (first <= last) first..last else null
}

private fun escaped(text: String): String = buildString(text.length) {
    for (c in text) {
        when (c) {
            '&' -> append("&amp;")
            '<' -> append("&lt;")
            '>' -> append("&gt;")
            else -> append(c)
        }
    }
}

private fun entity(name: String): String? = when {
    name == "amp" -> "&"
    name == "lt" -> "<"
    name == "gt" -> ">"
    name == "quot" -> "\""
    name == "apos" -> "'"
    name == "nbsp" -> "\u00A0"
    name.startsWith("#x") || name.startsWith("#X") -> name.drop(2).toIntOrNull(16)?.let(::character)
    name.startsWith("#") -> name.drop(1).toIntOrNull()?.let(::character)
    else -> null
}

private fun character(code: Int): String? = if (Character.isValidCodePoint(code) && code != 0) String(Character.toChars(code)) else null
