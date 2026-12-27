package io.github.granuch.tomesmith.dictionary

import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import org.jsoup.parser.Parser

enum class MeaningStyle { BOLD, ITALIC, FAINT }

data class StyledPiece(val start: Int, val end: Int, val style: MeaningStyle)

/** The meaning of a word as text. Nothing of what a dictionary has written gets further than this: no scripts, no pictures, no links. */
class Meaning(val text: String, val styles: List<StyledPiece>) {
    /** The beginning without sounds and grammar, as one line for the user's own list of words. Null when nothing is left. */
    val short: String? by lazy {
        val lines = text.lines().map { NUMBER.replace(it.trim(), "") }.filter { it.isNotEmpty() && !SOUND.matches(it) && grammarOf(it) == null }
        val words = StringBuilder()
        for (line in lines) {
            if (words.isNotEmpty() && words.length + line.length > SHORT) break
            if (words.isNotEmpty()) words.append(if (words.last() in ".;:,") " " else "; ")
            words.append(line)
        }
        when {
            words.isEmpty() -> null
            words.length <= SHORT -> words.toString()
            else -> words.take(SHORT).toString().substringBeforeLast(' ').trimEnd(',', ';', ' ') + "\u2026"
        }
    }

    /** The first part of speech that is named, in its long form, as "verb". Null when there is none. */
    val grammar: String? by lazy { text.lineSequence().firstNotNullOfOrNull { grammarOf(it.trim()) }?.let { LONG_GRAMMAR[it] ?: it } }

    private fun grammarOf(line: String): String? = line.lowercase().trimEnd('.').takeIf { it in GRAMMAR }

    private companion object {
        const val SHORT = 160
        val NUMBER = Regex("^(?:\\d{1,3}[.)]|$BULLET) ?")
        val SOUND = Regex("[/\\[(].*[/\\])]")
        val GRAMMAR = setOf(
            "noun", "proper noun", "name", "verb", "adjective", "adverb", "pronoun", "preposition", "conjunction", "interjection", "numeral", "number", "particle", "phrase", "proverb",
            "determiner", "article", "abbreviation", "prefix", "suffix", "n", "v", "adj", "adv",
        )
        val LONG_GRAMMAR = mapOf("n" to "noun", "v" to "verb", "adj" to "adjective", "adv" to "adverb")
    }
}

private const val BULLET = '\u2022'

/** More than anybody would read in a panel, and a meaning of several megabytes must not stop the phone. */
private const val LONGEST_MEANING = 30_000

fun meaningOf(parts: List<MeaningPart>): Meaning {
    val writer = MeaningWriter()
    for (part in parts) {
        writer.line()
        val text = part.text.take(LONGEST_MEANING)
        when (part.type) {
            'h' -> writer.all(Jsoup.parseBodyFragment(MANY_SOUNDS.replace(text, "$1")).body(), keepLines = false)
            // Its line breaks are real ones.
            'x', 'g' -> writer.all(Jsoup.parse(text, "", Parser.xmlParser()), keepLines = true)
            'k' -> writer.all(Jsoup.parse(text, "", Parser.xmlParser()), keepLines = false)
            't', 'y' -> writer.plain(if (text.first() in "[/") text else "[$text]", MeaningStyle.FAINT)
            else -> writer.plain(text, null)
        }
    }
    return writer.finish()
}

/** FreeDict shows a dozen ways to say a word. Two are enough. */
private val MANY_SOUNDS = Regex("(/<font color=\"gray\">[^<]*</font>/, /<font color=\"gray\">[^<]*</font>/)(?:, /<font color=\"gray\">[^<]*</font>/)+")

private class MeaningWriter {
    private val text = StringBuilder()
    private val styles = ArrayList<StyledPiece>()
    private var pendingSpace = false

    /** Where the text of a numbered item begins. It stays in the line of its number. */
    private var afterNumber = -1

    fun line() {
        pendingSpace = false
        if (text.length == afterNumber) return
        while (text.isNotEmpty() && text.last() == ' ') text.setLength(text.length - 1)
        if (text.isNotEmpty() && text.last() != '\n') text.append('\n')
    }

    private inline fun styled(style: MeaningStyle?, write: () -> Unit) {
        // A space that waits belongs in front of the style.
        val start = text.length
        write()
        if (style != null && text.length > start) styles += StyledPiece(start, text.length, style)
    }

    fun plain(words: String, style: MeaningStyle?) = styled(style) { text.append(words.replace("\r\n", "\n").trim()) }

    private fun words(raw: String, keepLines: Boolean) {
        for (sign in raw) when {
            sign == '\n' && keepLines -> line()
            sign.isWhitespace() && sign != '\u00A0' -> pendingSpace = true
            else -> {
                if (pendingSpace && text.isNotEmpty() && text.last() != '\n' && text.last() != ' ') text.append(' ')
                pendingSpace = false
                text.append(sign)
            }
        }
    }

    fun all(parent: Node, keepLines: Boolean) {
        for (node in parent.childNodes()) {
            if (text.length > LONGEST_MEANING) return
            when (node) {
                is TextNode -> words(node.wholeText, keepLines)
                is Element -> element(node, keepLines)
            }
        }
    }

    private fun element(node: Element, keepLines: Boolean) {
        val style = when (node.normalName()) {
            "b", "strong", "k", "h1", "h2", "h3", "h4", "dt" -> MeaningStyle.BOLD
            "i", "em", "ex", "cite" -> MeaningStyle.ITALIC
            "co", "abr", "small", "tr" -> if (node.normalName() == "tr" && node.selectFirst("td, th") != null) null else MeaningStyle.FAINT
            "font", "span" -> if (node.hasClass("grammar")) MeaningStyle.ITALIC else if (node.attr("color") in FAINT_COLORS || node.attr("foreground") in FAINT_COLORS) MeaningStyle.FAINT else null
            else -> null
        }
        when (node.normalName()) {
            "script", "style", "img", "audio", "video", "object", "iframe", "svg", "head", "rref" -> return
            "br" -> return line()
            "ol", "ul" -> return list(node, keepLines)
        }
        val ownLine = node.normalName() in LINES || !keepLines && node.normalName() == "tr" && style == null
        if (ownLine) line()
        styled(style) { all(node, keepLines) }
        if (node.normalName() == "td") pendingSpace = true
        if (ownLine) line()
    }

    private fun list(node: Element, keepLines: Boolean) {
        val items = node.children().filter { it.normalName() == "li" }
        val level = node.parents().count { it.normalName() == "li" }
        line()
        // Several words for one sense, as FreeDict has them, fit into one line. When a word has only this one sense, no list is around them.
        if ((level > 0 || areWordsOfOneSense(node, items)) && items.all { it.selectFirst("ol, ul, br") == null && it.text().length <= SHORT_ITEM }) {
            text.append(items.map { it.text() }.filter { it.isNotEmpty() }.joinToString(", "))
            return line()
        }
        val marked = items.size > 1 && (level > 0 || node.normalName() == "ol")
        items.forEachIndexed { i, item ->
            line()
            if (marked) {
                // A second row of numbers would look like the next senses.
                if (level > 0) text.append("\u2003".repeat(level)).append(BULLET) else text.append(i + 1).append('.')
                text.append(' ')
                afterNumber = text.length
            }
            all(item, keepLines)
        }
        line()
    }

    /** FreeDict puts the words of the other language into a list, and what they mean into the element after it. */
    private fun areWordsOfOneSense(node: Element, items: List<Element>): Boolean =
        node.nextElementSibling()?.normalName() in EXPLANATIONS && items.all { it.childrenSize() == 1 && it.child(0).normalName() == "div" }

    fun finish(): Meaning {
        while (text.isNotEmpty() && text.last().isWhitespace()) text.setLength(text.length - 1)
        return Meaning(text.toString(), styles.filter { it.start < text.length }.map { it.copy(end = minOf(it.end, text.length)) })
    }

    private companion object {
        const val SHORT_ITEM = 40
        val EXPLANATIONS = setOf("div", "ol")
        val FAINT_COLORS = setOf("gray", "grey", "darkgray", "silver")
        val LINES = setOf("p", "div", "li", "dd", "dt", "blockquote", "h1", "h2", "h3", "h4", "table", "def", "ar", "hr")
    }
}
