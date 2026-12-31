package io.github.granuch.tomesmith.dictionary

import android.database.SQLException
import android.util.Log
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteStatement
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import io.github.granuch.tomesmith.book.FoundWord
import io.github.granuch.tomesmith.settings.SettingsStore
import java.io.File
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.io.RandomAccessFile
import java.util.zip.GZIPInputStream
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject

/** A dictionary on the phone. [forms] is the number of other forms of its words that it knows. */
data class Dictionary(val id: String, val name: String, val words: Int, val forms: Int, val bytes: Long, val description: String, val on: Boolean = true)

/**
 * A word with everything that the dictionaries say about it. [entries] go with the names of the dictionaries. A phrase
 * that was found around the word in its sentence has [inSentence], where it stands there, and [inText], how it is written there.
 */
data class FoundEntry(val word: String, val entries: List<Pair<String, Meaning>>, val inSentence: IntRange? = null, val inText: String? = null) {
    /** One line for the user's own list of words. */
    val short: String? get() = entries.firstNotNullOfOrNull { it.second.short }
}

/**
 * What the dictionaries know about [asked]: the words themselves first, then those of which it is a form. When there
 * are none, [similar] words are offered, which may be something else entirely. [phrases] are those that the word
 * stands in, in its sentence, such as "kick the bucket"; they come before everything else.
 */
class DictionaryAnswer(val asked: String, val found: List<FoundEntry>, val similar: List<String>, val phrases: List<FoundEntry> = emptyList()) {
    /** What is shown first. */
    val first: FoundEntry? get() = phrases.firstOrNull() ?: found.firstOrNull()
}

enum class DictionaryProblem { UNKNOWN, INCOMPLETE, DAMAGED, TOO_BIG, NO_SPACE, UNREADABLE }

sealed interface Adding {
    data object None : Adding

    /** [words] is how many were taken over until now. */
    data class Working(val words: Int = 0) : Adding

    data class Failed(val problem: DictionaryProblem) : Adding
}

private class DictionaryException(val problem: DictionaryProblem, cause: Throwable? = null) : IOException(problem.name, cause)

/** A file that the user has chosen. [open] throws an [IOException] when it cannot be read. */
class ChosenFile(val name: String, val open: () -> InputStream)

/**
 * The dictionaries of the user, each in a folder of its own inside of [directory]: `text` with the meanings, `index.db`
 * with the words and their forms, and `about.json`, without which the folder does not count.
 */
class DictionaryStore(
    private val scope: CoroutineScope,
    private val directory: File,
    private val settings: SettingsStore,
    private val limit: Long = 1_500L * 1024 * 1024,
) {
    private val stored = MutableStateFlow<List<Dictionary>?>(null)

    /** In the order of the user, and new ones at the end. */
    val all: Flow<List<Dictionary>> = combine(stored.filterNotNull(), settings.dictionaries) { found, order ->
        found.map { it.copy(on = order[it.id] ?: true) }.sortedBy { one -> order.keys.indexOf(one.id).takeIf { it >= 0 } ?: Int.MAX_VALUE }
    }

    private val _adding = MutableStateFlow<Adding>(Adding.None)
    val adding: StateFlow<Adding> = _adding.asStateFlow()

    // One thing at a time: nothing is looked up in a dictionary that is being deleted.
    private val mutex = Mutex()
    private val open = HashMap<String, SQLiteConnection>()

    /** The entries of several words of each dictionary, by every word of their own. Read when they are needed first. */
    private val phrases = HashMap<String, Map<String, List<Phrase>>>()

    private fun forget(id: String) {
        open.remove(id)?.close()
        phrases.remove(id)
    }

    init {
        scope.launch {
            withContext(Dispatchers.IO) { mutex.withLock { read() } }
            readPhrases()
        }
    }

    /** Reads the phrases of the dictionaries ahead, so that the first word that is looked up does not wait for them. */
    private suspend fun readPhrases() = withContext(Dispatchers.IO) {
        for (one in stored.value.orEmpty()) mutex.withLock {
            try {
                if (File(File(directory, one.id), ABOUT).isFile) phrasesOf(one)
            } catch (e: SQLException) {
                // Looking up says it again, when somebody needs the dictionary.
                Log.w(TAG, "The phrases of a dictionary cannot be read", e)
            }
        }
    }

    private fun read() {
        // What was interrupted.
        directory.listFiles { file -> file.name.startsWith(UNFINISHED) }?.forEach { it.deleteRecursively() }
        stored.value = directory.listFiles().orEmpty().filter { File(it, ABOUT).isFile }.sortedBy { it.name }.mapNotNull { folder ->
            try {
                val about = JSONObject(File(folder, ABOUT).readText())
                Dictionary(folder.name, about.getString("name"), about.getInt("words"), about.getInt("forms"), about.getLong("bytes"), about.optString("description"))
            } catch (e: JSONException) {
                Log.w(TAG, "A dictionary cannot be read", e)
                null
            }
        }
    }

    /** Takes over the dictionaries in [files]: archives, or the single files of a dictionary all together. */
    fun add(files: List<ChosenFile>) {
        if (files.isEmpty() || _adding.value is Adding.Working) return
        _adding.value = Adding.Working()
        scope.launch {
            _adding.value = try {
                withContext(Dispatchers.IO) { mutex.withLock { take(files) } }
                readPhrases()
                Adding.None
            } catch (e: DictionaryException) {
                Log.w(TAG, "The dictionary was not added: ${e.problem}", e.cause)
                Adding.Failed(e.problem)
            }
        }
    }

    fun close() {
        if (_adding.value is Adding.Failed) _adding.value = Adding.None
    }

    suspend fun remove(id: String) = withContext(Dispatchers.IO) {
        mutex.withLock {
            forget(id)
            val folder = File(directory, id)
            // Without this file it is gone, whatever happens to the rest.
            File(folder, ABOUT).delete()
            folder.deleteRecursively()
            read()
        }
    }

    suspend fun setOn(id: String, on: Boolean) = settings.setDictionaries(all.first().associate { it.id to (if (it.id == id) on else it.on) })

    suspend fun putFirst(id: String) = settings.setDictionaries(all.first().sortedByDescending { it.id == id }.associate { it.id to it.on })

    // ---- adding

    private suspend fun take(files: List<ChosenFile>) {
        val unfinished = File(directory, "$UNFINISHED${System.nanoTime()}")
        try {
            if (!unfinished.mkdirs()) throw IOException("No folder for dictionaries")
            val pieces = unpack(files, unfinished)
            val names = pieces.keys.filter { it.endsWith(".ifo") }.map { it.removeSuffix(".ifo") }
            if (names.isEmpty()) throw DictionaryException(if (pieces.isEmpty()) DictionaryProblem.UNKNOWN else DictionaryProblem.INCOMPLETE)
            for (name in names) build(name, pieces, File(unfinished, "ready").apply { deleteRecursively(); mkdirs() })
        } catch (e: DictionaryException) {
            throw e
        } catch (e: UnknownArchiveException) {
            throw DictionaryException(DictionaryProblem.UNKNOWN, e)
        } catch (e: IOException) {
            throw DictionaryException(if (directory.usableSpace < LITTLE_SPACE) DictionaryProblem.NO_SPACE else DictionaryProblem.DAMAGED, e)
        } catch (e: SQLException) {
            throw DictionaryException(if (directory.usableSpace < LITTLE_SPACE) DictionaryProblem.NO_SPACE else DictionaryProblem.DAMAGED, e)
        } finally {
            unfinished.deleteRecursively()
            read()
        }
    }

    /** Copies what belongs to dictionaries, unpacked, under names of our own. The keys are the names in the archive. */
    private suspend fun unpack(files: List<ChosenFile>, folder: File): Map<String, File> {
        val pieces = HashMap<String, File>()
        var total = 0L
        val job = currentCoroutineContext()
        fun keep(name: String, data: InputStream) {
            val lower = name.replace('\\', '/').lowercase()
            val ending = ENDINGS.find { lower.endsWith(it) } ?: return
            if (pieces.size == MOST_FILES) throw DictionaryException(DictionaryProblem.TOO_BIG)
            val target = File(folder, pieces.size.toString())
            // Its end must not end the archive around it.
            val packed = ending.endsWith("z")
            val input = if (packed) GZIPInputStream(data.nonClosing()) else data
            target.outputStream().use { out ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    job.ensureActive()
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    if (total > limit) throw DictionaryException(DictionaryProblem.TOO_BIG)
                    out.write(buffer, 0, count)
                }
            }
            pieces[lower.removeSuffix(".gz").removeSuffix(".dz")] = target
        }
        for (file in files) {
            val input = try {
                file.open()
            } catch (e: IOException) {
                throw DictionaryException(DictionaryProblem.UNREADABLE, e)
            }
            input.use { if (ENDINGS.any { ending -> file.name.lowercase().endsWith(ending) }) keep(file.name, it) else eachFile(it, ::keep) }
        }
        return pieces
    }

    private suspend fun build(name: String, pieces: Map<String, File>, folder: File) {
        val info = StarDictInfo.parse(pieces.getValue("$name.ifo").readText()) ?: throw DictionaryException(DictionaryProblem.UNKNOWN)
        val words = pieces["$name.idx"] ?: throw DictionaryException(DictionaryProblem.INCOMPLETE)
        val texts = pieces["$name.dict"] ?: throw DictionaryException(DictionaryProblem.INCOMPLETE)
        val size = texts.length()
        val job = currentCoroutineContext()
        val index = File(folder, INDEX)
        var count = 0
        var forms = 0
        BundledSQLiteDriver().open(index.path).use { base ->
            // Nobody needs an index that is not finished, so nothing is written twice.
            base.execSQL("PRAGMA journal_mode = OFF")
            base.execSQL("PRAGMA synchronous = OFF")
            base.execSQL("PRAGMA cache_size = -32000")
            base.execSQL("CREATE TABLE entry (id INTEGER PRIMARY KEY, word TEXT NOT NULL, place INTEGER NOT NULL, size INTEGER NOT NULL)")
            base.execSQL("CREATE TABLE form (text TEXT NOT NULL, entry INTEGER NOT NULL, itself INTEGER NOT NULL, PRIMARY KEY (text, entry)) WITHOUT ROWID")
            base.execSQL("BEGIN")
            base.prepare("INSERT OR IGNORE INTO form (text, entry, itself) VALUES (?, ?, ?)").use { addForm ->
                fun form(text: String, entry: Int, itself: Boolean) {
                    val key = wordKey(text)
                    if (key.isEmpty()) return
                    addForm.bindText(1, key)
                    addForm.bindLong(2, entry.toLong())
                    addForm.bindLong(3, if (itself) 1 else 0)
                    addForm.step()
                    addForm.reset()
                }
                fun tell() {
                    if ((count + forms) % 2_000 != 0) return
                    job.ensureActive()
                    _adding.value = Adding.Working(count + forms)
                }
                base.prepare("INSERT INTO entry (id, word, place, size) VALUES (?, ?, ?, ?)").use { addEntry ->
                    words.inputStream().buffered(BUFFER).use { input ->
                        val reader = WordReader(input)
                        while (true) {
                            val word = reader.word() ?: break
                            val place = if (info.longOffsets) reader.long() else reader.int()
                            val length = reader.int()
                            if (place < 0 || place + length > size) throw IOException("A meaning lies outside of the file")
                            addEntry.bindLong(1, count.toLong())
                            addEntry.bindText(2, word)
                            addEntry.bindLong(3, place)
                            addEntry.bindLong(4, length)
                            addEntry.step()
                            addEntry.reset()
                            form(word, count, itself = true)
                            count++
                            tell()
                        }
                    }
                }
                pieces["$name.syn"]?.inputStream()?.buffered(BUFFER)?.use { input ->
                    val reader = WordReader(input)
                    while (true) {
                        val word = reader.word() ?: break
                        val entry = reader.int()
                        if (entry >= count) throw IOException("A form of a word that is not there")
                        form(word, entry.toInt(), itself = false)
                        forms++
                        tell()
                    }
                }
            }
            base.execSQL("COMMIT")
        }
        if (count == 0) throw IOException("A dictionary without words")
        if (!texts.renameTo(File(folder, TEXT))) throw IOException("The meanings cannot be moved")
        val about = JSONObject().put("name", info.name).put("words", count).put("forms", forms).put("bytes", size + index.length()).put("types", info.types)
            .put("description", info.description.replace(Regex("<br */?>"), "\n").replace(Regex("<[^>]*>"), ""))
        File(folder, ABOUT).writeText(about.toString())
        // The same dictionary once more is a newer version of it, and takes its place.
        val old = stored.value.orEmpty().find { it.name == info.name }
        val target = File(directory, old?.id ?: System.currentTimeMillis().toString().let { time -> generateSequence(0) { it + 1 }.map { "$time-$it" }.first { !File(directory, it).exists() } })
        if (old != null) {
            forget(old.id)
            File(target, ABOUT).delete()
            target.deleteRecursively()
        }
        if (!folder.renameTo(target)) throw IOException("The dictionary cannot be moved")
        read()
    }

    // ---- looking up

    private fun base(id: String): SQLiteConnection = open.getOrPut(id) { BundledSQLiteDriver().open(File(File(directory, id), INDEX).path) }

    private class Hit(val dictionary: Dictionary, val word: String, val place: Long, val size: Int)

    private fun hits(dictionary: Dictionary, key: String, itself: Boolean): List<Hit> =
        base(dictionary.id).prepare("SELECT e.word, e.place, e.size FROM form f JOIN entry e ON e.id = f.entry WHERE f.text = ? AND f.itself = ? ORDER BY e.id LIMIT 20").use {
            it.bindText(1, key)
            it.bindLong(2, if (itself) 1 else 0)
            it.all { Hit(dictionary, getText(0), getLong(1), getLong(2).toInt()) }
        }

    private inline fun <T> SQLiteStatement.all(read: SQLiteStatement.() -> T): List<T> = buildList { while (step()) add(read()) }

    /**
     * Null when there is no dictionary to look into, or when [words] are none. [language] is the one of the book, if it
     * is known. With [context], the words as they stand in their sentence, phrases around them are looked for as well.
     */
    suspend fun look(words: String, language: String?, context: FoundWord? = null): DictionaryAnswer? {
        val key = wordKey(words)
        // A sentence is something for a translator.
        if (key.isEmpty() || key.count { it == ' ' } >= MOST_WORDS) return null
        val used = all.first().filter { it.on }
        if (used.isEmpty()) return null
        return withContext(Dispatchers.IO) {
            mutex.withLock {
                // Meanwhile one may have been deleted.
                val dictionaries = used.filter { File(File(directory, it.id), ABOUT).isFile }
                try {
                    answer(words, key, dictionaries, language, context)
                } catch (e: IOException) {
                    failed(words, e)
                } catch (e: SQLException) {
                    failed(words, e)
                }
            }
        }
    }

    private fun failed(words: String, reason: Exception): DictionaryAnswer {
        Log.w(TAG, "A dictionary cannot be read", reason)
        return DictionaryAnswer(words, emptyList(), emptyList())
    }

    private fun answer(words: String, key: String, dictionaries: List<Dictionary>, language: String?, context: FoundWord?): DictionaryAnswer {
        val exact = dictionaries.flatMap { hits(it, key, itself = true) }
        // A dictionary that knows the forms of words helps all the others.
        val bases = LinkedHashSet<String>()
        dictionaries.forEach { one -> hits(one, key, itself = false).mapTo(bases) { wordKey(it.word) } }
        val english = mayBeEnglish(key, language)
        if (english) {
            val guesses = englishBases(key)
            // "evening" has nothing to do with "even", so guesses count only when the word itself is unknown, except for "saw" and "better".
            bases += if (exact.isEmpty()) guesses else guesses.filter { isIrregular(key, it) }
        }
        bases -= key
        val based = bases.flatMap { base -> dictionaries.flatMap { hits(it, base, itself = true) } }
        val found = (exact + based).groupBy { it.word }.map { (word, hits) ->
            val part = if (english && wordKey(word) != key) partOfSpeech(key, wordKey(word)) else null
            // The order of the dictionaries stays, and in each of them the part of speech that is meant comes first.
            val entries = hits.map { it.dictionary to meaning(it) }.filter { it.second.text.isNotEmpty() }
                .sortedWith(compareBy({ dictionaries.indexOf(it.first) }, { part != null && it.second.grammar != part }))
            FoundEntry(word, entries.map { it.first.name to it.second })
        }.filter { it.entries.isNotEmpty() }.take(MOST_FOUND)
        val phrases = if (context == null) emptyList() else phrases(key, context, dictionaries, language)
        return DictionaryAnswer(words, found, if (found.isEmpty() && phrases.isEmpty()) similar(key, dictionaries) else emptyList(), phrases)
    }

    /** The phrases of several words in which the words of [context] stand, apart from [key] itself, which was looked up already. */
    private fun phrases(key: String, context: FoundWord, dictionaries: List<Dictionary>, language: String?): List<FoundEntry> {
        val known = HashMap<String, Set<String>>()
        fun bases(word: String): Set<String> = known.getOrPut(word) {
            buildSet {
                add(word)
                dictionaries.forEach { one -> hits(one, word, itself = false).mapTo(this) { wordKey(it.word) } }
                // Only guesses, but the other words of the phrase have to be there as well.
                if (mayBeEnglish(word, language)) addAll(englishFormBases(word))
            }
        }
        val candidates = LinkedHashSet<Phrase>()
        for (word in textWords(context.word)) for (base in bases(word.key)) dictionaries.forEach { one -> phrasesOf(one)[base]?.let(candidates::addAll) }
        if (candidates.isEmpty()) return emptyList()
        val tapped = context.at until context.at + context.word.length
        return phrasesIn(context.sentence, tapped, candidates, ::bases).asSequence()
            .filter { wordKey(it.phrase.headword) != key }
            .mapNotNull { match ->
                val entries = dictionaries.flatMap { one -> hits(one, wordKey(match.phrase.headword), itself = true).filter { it.word == match.phrase.headword } }
                    .map { it.dictionary.name to meaning(it) }.filter { it.second.text.isNotEmpty() }
                val range = match.start until match.end
                entries.takeIf { it.isNotEmpty() }?.let { FoundEntry(match.phrase.headword, it, range, context.sentence.substring(match.start, match.end)) }
            }
            .take(MOST_PHRASES).toList()
    }

    private fun phrasesOf(dictionary: Dictionary): Map<String, List<Phrase>> = phrases.getOrPut(dictionary.id) {
        val all = base(dictionary.id).prepare("SELECT DISTINCT word FROM entry WHERE word LIKE '% %'").use { it.all { getText(0) } }
        val byWord = HashMap<String, MutableList<Phrase>>()
        for (headword in all) {
            val phrase = Phrase(headword, textWords(headword).map { it.key })
            phrase.real.toSet().forEach { byWord.getOrPut(it) { ArrayList() } += phrase }
        }
        byWord
    }

    private fun meaning(hit: Hit): Meaning {
        val folder = File(directory, hit.dictionary.id)
        val types = JSONObject(File(folder, ABOUT).readText()).optString("types").ifEmpty { null }
        if (hit.size > MOST_BYTES) throw IOException("A meaning is too long")
        val data = RandomAccessFile(File(folder, TEXT), "r").use { file ->
            file.seek(hit.place)
            ByteArray(hit.size).also(file::readFully)
        }
        return meaningOf(meaningParts(data, types))
    }

    /** Words that begin in the same way and differ least. */
    private fun similar(key: String, dictionaries: List<Dictionary>): List<String> {
        for (length in (key.length - 1).coerceAtMost(12) downTo 2) {
            val begin = key.take(length)
            val near = dictionaries.flatMap { one ->
                base(one.id).prepare("SELECT f.text, e.word FROM form f JOIN entry e ON e.id = f.entry WHERE f.text >= ? AND f.text < ? AND f.itself = 1 LIMIT 500").use {
                    it.bindText(1, begin)
                    it.bindText(2, begin + '\uFFFF')
                    it.all { getText(0) to getText(1) }
                }
            }.map { (text, word) -> word to distance(key, text, FAR) }.filter { it.second < FAR }
            if (near.size >= MOST_SIMILAR || near.isNotEmpty() && length <= key.length - 3) return near.sortedBy { it.second }.map { it.first }.distinct().take(MOST_SIMILAR)
        }
        return emptyList()
    }

    private companion object {
        const val TAG = "DictionaryStore"
        const val UNFINISHED = "unfinished-"
        const val ABOUT = "about.json"
        const val INDEX = "index.db"
        const val TEXT = "text"
        const val BUFFER = 256 * 1024
        const val MOST_FILES = 200
        const val MOST_BYTES = 8 * 1024 * 1024
        const val MOST_WORDS = 5
        const val MOST_FOUND = 8
        const val MOST_PHRASES = 3
        const val MOST_SIMILAR = 5
        const val FAR = 4
        const val LITTLE_SPACE = 30L * 1024 * 1024
        val ENDINGS = listOf(".ifo", ".idx", ".idx.gz", ".idx.dz", ".dict", ".dict.dz", ".dict.gz", ".syn", ".syn.gz", ".syn.dz")
    }
}

private fun InputStream.nonClosing(): InputStream = object : FilterInputStream(this) {
    override fun read(target: ByteArray, offset: Int, length: Int): Int = `in`.read(target, offset, length)

    override fun close() = Unit
}
