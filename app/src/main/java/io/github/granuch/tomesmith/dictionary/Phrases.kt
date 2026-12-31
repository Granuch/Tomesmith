package io.github.granuch.tomesmith.dictionary

/** A dictionary entry of several words, as [words] in the form in which they are compared, and its [headword]. */
internal class Phrase(val headword: String, val words: List<String>) {
    /** The words that have to be in the text itself, not those that stand for any other word. */
    val real: List<String> = words.filterIndexed { i, word -> kindOf(word, i) == Kind.REAL }
}

/** A word of the text, from [start] up to, but not including, [end]. [cut] tells that a sign such as a comma stands before it. */
internal class TextWord(val key: String, val start: Int, val end: Int, val cut: Boolean)

/** Where a [phrase] stands in the text: from [start] up to, but not including, [end]. */
internal class PhraseMatch(val phrase: Phrase, val start: Int, val end: Int)

/** The words of [text], with the signs between them that a phrase does not go over. */
internal fun textWords(text: String): List<TextWord> {
    val words = ArrayList<TextWord>()
    var i = 0
    var cut = false
    while (i < text.length) {
        val c = text[i]
        if (!c.isLetterOrDigit()) {
            if (c in CUTTING) cut = true
            i++
            continue
        }
        val start = i
        // An apostrophe or a hyphen between letters belongs to the word: "don't", "one's", "well-known".
        while (i < text.length && (text[i].isLetterOrDigit() || text[i] in JOINING && i + 1 < text.length && text[i + 1].isLetterOrDigit() && i > start)) i++
        words += TextWord(wordKey(text.substring(start, i)), start, i, cut)
        cut = false
    }
    return words
}

/**
 * The [phrases] that the words from [tapped] stand in, in [text], longest first. [bases] tells which basic words a word
 * of the text may be a form of, the word itself included.
 */
internal fun phrasesIn(text: String, tapped: IntRange, phrases: Collection<Phrase>, bases: (String) -> Set<String>): List<PhraseMatch> {
    val words = textWords(text)
    val first = words.indexOfFirst { it.end > tapped.first }
    val last = words.indexOfLast { it.start <= tapped.last }
    if (first < 0 || last < first) return emptyList()
    val known = HashMap<String, Set<String>>()
    fun fits(phraseWord: String, word: TextWord) = phraseWord == word.key || phraseWord in known.getOrPut(word.key) { bases(word.key) }
    val found = ArrayList<PhraseMatch>()
    for (phrase in phrases) {
        if (phrase.real.size < 2) continue
        // The phrase may begin some words before the tapped one.
        val from = (first - phrase.words.size - MOST_GAPS - MOST_STANDING_FOR * 2).coerceAtLeast(0)
        val match = (from..first).firstNotNullOfOrNull { begin -> matchAt(phrase, words, begin, first..last, ::fits) }
        if (match != null) found += PhraseMatch(phrase, words[match.first].start, words[match.last].end)
    }
    return found.distinctBy { it.phrase.headword }.sortedWith(compareBy({ -it.phrase.real.size }, { it.end - it.start }))
}

/** The words of the text that [phrase] takes when it begins at [begin], or null. All of [tapped] have to be words of the phrase itself. */
private fun matchAt(phrase: Phrase, words: List<TextWord>, begin: Int, tapped: IntRange, fits: (String, TextWord) -> Boolean): IntRange? {
    val taken = BooleanArray(words.size)

    /** Whether the phrase from its word [p] on fits the text from its word [w] on, with [gaps] other words still allowed between. */
    fun from(p: Int, w: Int, gaps: Int, first: Boolean): Int? {
        if (p == phrase.words.size) return if (tapped.all { taken[it] }) w - 1 else null
        if (w >= words.size) return null
        val wanted = phrase.words[p]
        val word = words[w]
        // A comma or a dash ends a phrase, but not before its first word.
        if (!first && word.cut) return null
        when (kindOf(wanted, p)) {
            Kind.REAL -> {
                if (fits(wanted, word)) {
                    taken[w] = true
                    from(p + 1, w + 1, gaps, false)?.let { return it }
                    taken[w] = false
                }
            }
            Kind.OWNER -> if (word.key in OWNERS || word.key.endsWith("'s")) from(p + 1, w + 1, gaps, false)?.let { return it }
            Kind.SELF -> if (word.key in SELVES) from(p + 1, w + 1, gaps, false)?.let { return it }
            Kind.ANYONE -> for (count in 1..MOST_STANDING_FOR) {
                if (w + count > words.size || (1 until count).any { words[w + it].cut } || (w until w + count).any { it in tapped }) break
                from(p + 1, w + count, gaps, false)?.let { return it }
            }
        }
        // Another word between: "make it out", "turned his offer down". Not before the first word, and not a tapped one.
        if (first || gaps == 0 || w in tapped) return null
        return from(p, w + 1, gaps - 1, false)
    }
    return from(0, begin, MOST_GAPS, true)?.let { begin..it }
}

private enum class Kind { REAL, OWNER, SELF, ANYONE }

/** Whether the word [word] of a phrase, at [place] in it, is meant as itself or stands for others, as "one's" in "make up one's mind". */
private fun kindOf(word: String, place: Int): Kind = when {
    word in STANDING_FOR_OWNER -> Kind.OWNER
    word in STANDING_FOR_SELF -> Kind.SELF
    // "something else" begins with the word itself.
    word in STANDING_FOR_ANYONE && place > 0 -> Kind.ANYONE
    else -> Kind.REAL
}

/** Other words between those of a phrase, all together. */
private const val MOST_GAPS = 2

/** How many words "someone" may stand for: "him", "the old man". */
private const val MOST_STANDING_FOR = 3

private const val JOINING = "'\u2019-\u2010\u2011"
private const val CUTTING = ",;:.!?()[]{}\u2014\u2013\u2026"

private val STANDING_FOR_OWNER = setOf("one's", "someone's", "somebody's", "smb's")
private val STANDING_FOR_SELF = setOf("oneself")
private val STANDING_FOR_ANYONE = setOf("someone", "somebody", "something", "smb", "sth", "smth")
private val OWNERS = setOf("my", "your", "his", "her", "its", "our", "their", "thy")
private val SELVES = setOf("myself", "yourself", "himself", "herself", "itself", "ourselves", "yourselves", "themselves", "oneself", "thyself")
