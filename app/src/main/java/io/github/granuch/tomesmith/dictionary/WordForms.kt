package io.github.granuch.tomesmith.dictionary

import io.github.granuch.tomesmith.book.collapse
import io.github.granuch.tomesmith.book.folded

/** The form in which words are compared: no capitals, no stress marks, one kind of apostrophe, no signs around it. */
internal fun wordKey(word: String): String = folded(collapse(word)).replace('\u2010', '-').replace('\u2011', '-').trim { !it.isLetterOrDigit() }

/** Whether the rules of [englishBases] make sense for a book in this [language]. Without a language nobody can say no. */
internal fun mayBeEnglish(key: String, language: String?): Boolean =
    key.any { it in 'a'..'z' } && key.none { it.isLetter() && it !in 'a'..'z' } && (language.isNullOrBlank() || language.take(2).lowercase() == "en")

/**
 * From which words the English word [key] may be made. Dictionaries often know only "house" and "run", and not "houses"
 * and "ran". These are guesses: only those that a dictionary knows are worth anything.
 */
internal fun englishBases(key: String): List<String> {
    val bases = LinkedHashSet<String>()
    val word = key.removeSuffix("'s").removeSuffix("s'").let { if (it.length == key.length - 2 && key.endsWith("s'")) it + "s" else it }
    if (word != key) bases += word
    bases += IRREGULAR[word].orEmpty()
    fun endings(ending: String, vararg replacements: String, shortest: Int = 2) {
        if (!word.endsWith(ending)) return
        val stem = word.dropLast(ending.length)
        if (stem.length < shortest || (replacements.none { "y" in it } && stem.none { it in "aeiouy" })) return
        replacements.mapTo(bases) { stem + it }
        // "stopped" comes from "stop", but "called" from "call".
        if ("" in replacements && stem.length > 2 && stem.last() == stem[stem.length - 2] && stem.last() !in "aeiou") bases += stem.dropLast(1)
    }
    if (!word.endsWith("ss") && !word.endsWith("us") && !word.endsWith("is")) {
        endings("ies", "y", "ie")
        endings("ves", "f", "fe")
        if (ES.any(word::endsWith)) endings("es", "")
        endings("s", "")
    }
    endings("ied", "y", "ie")
    endings("ed", "", "e")
    endings("ying", "ie", "y", shortest = 1)
    endings("ing", "", "e")
    endings("in'", "ing")
    endings("iest", "y")
    endings("est", "", "e")
    endings("ier", "y")
    endings("er", "", "e")
    endings("ily", "y")
    endings("ably", "able")
    endings("ibly", "ible")
    endings("ly", "", "le")
    return bases.filter { it != key && it.isNotEmpty() }
}

/**
 * The guesses of [englishBases] that change only the form of a word, as "kicked" from "kick", and not those that make
 * another word of it, as "offer" from "off". For the other words of a phrase, where such a guess would find too much.
 */
internal fun englishFormBases(key: String): List<String> = englishBases(key).filter { partOfSpeech(key, it) != "adjective" }

/** Whether [form] is made from [base] in a way that no rule explains. */
internal fun isIrregular(form: String, base: String): Boolean = base in IRREGULAR[form].orEmpty()

/** Which part of speech [base] is when it stands as the English [form] in a book: "ran" is a verb, although "run" may be a noun as well. Null when both are possible. */
internal fun partOfSpeech(form: String, base: String): String? = when {
    isIrregular(form, base) -> IRREGULAR_PARTS[form to base]
    form.endsWith("ves") && (base.endsWith("f") || base.endsWith("fe")) -> "noun"
    listOf("ed", "ing", "in'").any(form::endsWith) -> "verb"
    listOf("er", "est", "ly").any(form::endsWith) -> "adjective"
    else -> null
}

private val ES = listOf("ses", "xes", "zes", "ches", "shes", "oes")

/** Forms that follow no rule, by their part of speech. The basic word comes first. */
private val IRREGULAR_FORMS: List<Pair<String?, String>> = listOf(
    "verb" to """
        be am is are was were been|have has had|do does did done|go goes went gone|say said|make made|know knew known|take took taken|see saw seen|come came|think thought
        get got gotten|give gave given|find found|tell told|become became|leave left|feel felt|put|bring brought|begin began begun|keep kept|hold held|write wrote written
        stand stood|hear heard|let|mean meant|set|meet met|run ran|pay paid|sit sat|speak spoke spoken|lie lay lain|lead led|read|grow grew grown|lose lost|fall fell fallen
        send sent|build built|understand understood|draw drew drawn|break broke broken|spend spent|cut|rise rose risen|drive drove driven|buy bought|wear wore worn|choose chose chosen
        seek sought|throw threw thrown|catch caught|deal dealt|win won|fight fought|teach taught|eat ate eaten|sing sang sung|strike struck stricken|hang hung|shake shook shaken
        ride rode ridden|feed fed|shoot shot|drink drank drunk|hit|arise arose arisen|fly flew flown|spread|sleep slept|cost|beat beaten|light lit|bind bound|cling clung|dream dreamt
        steal stole stolen|ring rang rung|swing swung|sweep swept|bend bent|bear bore borne born|bite bit bitten|blow blew blown|burn burnt|creep crept|dig dug|flee fled|fling flung
        forbid forbade forbidden|forget forgot forgotten|forgive forgave forgiven|freeze froze frozen|grind ground|hide hid hidden|kneel knelt|lay laid|lean leant|leap leapt|learn learnt
        lend lent|overcome overcame|sell sold|sew sewn|shine shone|show shown|shrink shrank shrunk|shut|sink sank sunk|slay slew slain|slide slid|sling slung|slink slunk|smell smelt|sow sown
        speed sped|spell spelt|spill spilt|spin spun|spit spat|split|spoil spoilt|spring sprang sprung|stick stuck|sting stung|stink stank stunk|stride strode stridden|string strung
        strive strove striven|swear swore sworn|swell swollen|swim swam swum|tear tore torn|tread trod trodden|wake woke woken|awake awoke awoken|weave wove woven|weep wept|wind wound
        withdraw withdrew withdrawn|withstand withstood|wring wrung|mistake mistook mistaken|undergo underwent undergone|undertake undertook undertaken|foresee foresaw foreseen
        behold beheld|beset|bid bade bidden|bleed bled|breed bred|cast|cleave clove cloven|dwell dwelt|gird girt|hew hewn|mow mown|rend rent|rid|saw sawn|shear shorn|shed|shoe shod
        smite smote smitten|strew strewn|thrive throve thriven|thrust|befall befell befallen|beget begot begotten|bereave bereft|beseech besought|bespeak bespoke|betake betook
        forsake forsook forsaken|mislead misled|outdo outdid outdone|overhear overheard|oversee oversaw overseen|overtake overtook overtaken|overthrow overthrew overthrown|rebuild rebuilt
        repay repaid|retell retold|rewrite rewrote rewritten|undo undid undone|unwind unwound|uphold upheld|partake partook partaken|abide abode|will would|can could|shall should|may might
    """,
    "noun" to """
        man men|woman women|child children|foot feet|tooth teeth|goose geese|mouse mice|louse lice|ox oxen|person people|die dice|penny pence|brother brethren|gentleman gentlemen
        crisis crises|basis bases|analysis analyses|thesis theses|hypothesis hypotheses|oasis oases|axis axes|phenomenon phenomena|criterion criteria|datum data|medium media|stratum strata
        fungus fungi|stimulus stimuli|nucleus nuclei|radius radii|cactus cacti|alumnus alumni|formula formulae|index indices|matrix matrices|appendix appendices|vertex vertices
    """,
    "adjective" to "good better best|bad worse worst|ill worse worst|little less least|many more most|much more most|far farther farthest further furthest|old elder eldest",
    null to """
        well better best
        i me my mine|he him his|she her hers|we us our ours|they them their theirs|you your yours|who whom whose|it its|this these|that those|not n't
    """,
)

/** Every form with the basic words that it may belong to, and their part of speech. */
private val IRREGULAR_PARTS: Map<Pair<String, String>, String?> = LinkedHashMap<Pair<String, String>, String?>().apply {
    for ((part, lines) in IRREGULAR_FORMS) for (line in lines.trim().replace('\n', '|').split('|')) {
        val forms = line.trim().split(' ')
        for (form in forms.drop(1)) this[form to forms.first()] = part
    }
}

private val IRREGULAR: Map<String, List<String>> = IRREGULAR_PARTS.keys.groupBy({ it.first }, { it.second })

/** How many letters have to be changed to make one word of the other. Stops at [limit]. */
internal fun distance(a: String, b: String, limit: Int): Int {
    if (kotlin.math.abs(a.length - b.length) >= limit) return limit
    var before = IntArray(b.length + 1) { it }
    for (i in a.indices) {
        val now = IntArray(b.length + 1)
        now[0] = i + 1
        for (j in b.indices) now[j + 1] = minOf(before[j + 1] + 1, now[j] + 1, before[j] + if (a[i] == b[j]) 0 else 1)
        before = now
    }
    return minOf(before[b.length], limit)
}
