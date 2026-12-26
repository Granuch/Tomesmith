package io.github.granuch.tomesmith.book

import android.icu.text.BreakIterator
import android.icu.util.ULocale

/** A piece of a book, and where the words in question are in its [text]: from [start] up to, but not including, [end]. */
data class Passage(val text: String, val start: Int, val end: Int)

/** A word as it is in the book, and the [sentence] around it, where it begins at [at]. */
data class FoundWord(val word: String, val sentence: String, val at: Int)

/** More of them are a phrase, which is looked up to be translated and not to be learned. */
private const val MOST_WORDS = 3

/** A longer sentence is cut off on both sides of the word. */
private const val LONGEST = 320
private const val AROUND = 140

/** Null when there is no word in the [passage], or more than a few of them. [language] is the one of the book, if it is known. */
fun foundWord(passage: Passage, language: String?): FoundWord? {
    val (text, start, end) = trimmed(cleaned(passage)) ?: return null
    if (text.substring(start, end).split(' ').size > MOST_WORDS) return null
    val sentence = sentenceIn(text, start, end, language)
    var from = sentence.first
    var to = sentence.last + 1
    val long = to - from > LONGEST
    val cutBefore = long && start - from > AROUND
    val cutAfter = long && to - end > AROUND
    // Not in the middle of a word.
    if (cutBefore) from = text.indexOf(' ', start - AROUND).takeIf { it in 0 until start }?.plus(1) ?: start
    if (cutAfter) to = text.lastIndexOf(' ', end + AROUND).takeIf { it >= end } ?: end
    val before = if (cutBefore) "\u2026" else ""
    return FoundWord(text.substring(start, end), before + text.substring(from, to) + if (cutAfter) "\u2026" else "", start - from + before.length)
}

/** Without invisible hyphens, and with single spaces. */
private fun cleaned(passage: Passage): Passage {
    val out = StringBuilder(passage.text.length)
    var start = 0
    var end = 0
    passage.text.forEachIndexed { i, sign ->
        if (i == passage.start) start = out.length
        if (i == passage.end) end = out.length
        when {
            sign == '\u00AD' -> Unit
            !sign.isWhitespace() -> out.append(sign)
            out.isNotEmpty() && out.last() != ' ' -> out.append(' ')
        }
    }
    if (passage.end >= passage.text.length) end = out.length
    return Passage(out.toString(), start, end)
}

/** A selection may have taken a comma or a quotation mark along. Null when nothing else is left. */
private fun trimmed(passage: Passage): Passage? {
    var start = passage.start
    var end = passage.end
    while (start < end && !passage.text[start].isLetterOrDigit()) start++
    while (end > start && !passage.text[end - 1].isLetterOrDigit()) end--
    return if (start == end || passage.text.substring(start, end).none { it.isLetter() }) null else Passage(passage.text, start, end)
}

private fun sentenceIn(text: String, start: Int, end: Int, language: String?): IntRange {
    val breaks = BreakIterator.getSentenceInstance(ULocale.forLanguageTag(language.orEmpty().replace('_', '-'))).apply { setText(text) }
    var from = if (start == 0) 0 else breaks.preceding(start + 1).coerceAtLeast(0)
    while (from > 0 && goesOn(text, from)) from = breaks.preceding(from).coerceAtLeast(0)
    var to = breaks.following(end - 1).let { if (it == BreakIterator.DONE) text.length else it }
    while (to < text.length && goesOn(text, to)) to = breaks.following(to).let { if (it == BreakIterator.DONE) text.length else it }
    // Android does not know that a dash begins what the next person says.
    val begin = from
    for (speech in SPEECH.findAll(text.substring(from, to))) {
        val dash = begin + speech.groups[1]!!.range.first
        if (dash <= start) from = maxOf(from, dash) else if (dash >= end) to = minOf(to, dash)
    }
    while (from < start && text[from] == ' ') from++
    while (to > end && text[to - 1] == ' ') to--
    return from until to
}

private val SPEECH = Regex("[.!?\u2026][\"\u00BB\u201D)]*\\s([\u2014\u2013-])(?=\\s\\P{L}*\\p{Lu})")

/**
 * An initial, or a short form after which a sentence hardly ever ends. Android has a list of them as well, but it takes
 * the end of a longer word for one: a Russian sentence with "крикнул" at its end would go on because of "ул.".
 */
private val SHORT = Regex("(?:^|[^\\p{L}\\p{N}])(?:\\p{Lu}|Mr|Mrs|Ms|Dr|St|Prof|Capt|Col|Gen|Lt|Sgt|Rev|Messrs|vs|ул|вул|им|ім|св|см|стр|проф|акад|гр|тов)\\.\\s*$")

/** Whether the sentence does not end at [place], although it looks like that: after a short form, and before a small letter, as in "What? he asked". */
private fun goesOn(text: String, place: Int): Boolean =
    text.substring(place).firstOrNull { it.isLetterOrDigit() }?.isLowerCase() == true || SHORT.containsMatchIn(text.substring(0, place).takeLast(12))
