package io.github.granuch.tomesmith.dictionary

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.granuch.tomesmith.book.FoundWord
import io.github.granuch.tomesmith.settings.SettingsStore
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.util.zip.GZIPOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** With the real database and small dictionaries that are made here. */
@RunWith(AndroidJUnit4::class)
class DictionaryStoreTest {
    private val folder = File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "dictionaries-${System.nanoTime()}")
    private val scope = CoroutineScope(Dispatchers.Default + Job())
    private val settings = SettingsStore.open(File(folder, "test.preferences_pb"))
    private fun open(limit: Long = 10_000_000) = DictionaryStore(scope, File(folder, "all"), settings, limit)
    private val store = open()

    @After
    fun clean() {
        scope.cancel()
        folder.deleteRecursively()
    }

    /** The files of a dictionary. [forms] lead to the number of a word. */
    private fun files(name: String, words: List<Pair<String, String>>, forms: List<Pair<String, Int>> = emptyList(), long: Boolean = false): Map<String, ByteArray> {
        val index = ByteArrayOutputStream()
        val texts = ByteArrayOutputStream()
        for ((word, meaning) in words) {
            val data = meaning.toByteArray()
            index.write(word.toByteArray() + 0)
            index.write(if (long) ByteBuffer.allocate(8).putLong(texts.size().toLong()).array() else ByteBuffer.allocate(4).putInt(texts.size()).array())
            index.write(ByteBuffer.allocate(4).putInt(data.size).array())
            texts.write(data)
        }
        val synonyms = ByteArrayOutputStream()
        for ((form, word) in forms) synonyms.write(form.toByteArray() + 0 + ByteBuffer.allocate(4).putInt(word).array())
        val info = "StarDict's dict ifo file\nversion=${if (long) "3.0.0\nidxoffsetbits=64" else "2.4.2"}\nbookname=$name\nwordcount=${words.size}\nsametypesequence=h\ndescription=By <b>nobody</b><br>Free\n"
        return buildMap {
            put("dic/$name.ifo", info.toByteArray())
            put("dic/$name.idx", index.toByteArray())
            put("dic/$name.dict.dz", ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(texts.toByteArray()) } }.toByteArray())
            if (forms.isNotEmpty()) put("dic/$name.syn", synonyms.toByteArray())
        }
    }

    private fun zip(files: Map<String, ByteArray>) = ByteArrayOutputStream().also { out ->
        ZipOutputStream(out).use { zip -> files.forEach { (name, data) -> zip.putNextEntry(ZipEntry(name)); zip.write(data); zip.closeEntry() } }
    }.toByteArray()

    private fun chosen(data: ByteArray, name: String = "download") = ChosenFile(name) { ByteArrayInputStream(data) }

    /** Adds the files and returns what went wrong, or null. */
    private fun add(vararg files: ChosenFile, to: DictionaryStore = store): DictionaryProblem? = runBlocking {
        to.add(files.toList())
        (withTimeout(20_000) { to.adding.first { it !is Adding.Working } } as? Adding.Failed)?.problem.also { to.close() }
    }

    private fun look(words: String, language: String? = null, store: DictionaryStore = this.store) = runBlocking { store.look(words, language) }

    private fun found(words: String, language: String? = null) = look(words, language)!!.found.map { entry -> entry.word to entry.entries.map { "${it.first}: ${it.second.text}" } }

    private val russian = files(
        "Russian", listOf("бричка" to "carriage", "дом" to "house", "дома" to "at home", "заплакать" to "<i>verb</i><br>to begin to cry"),
        forms = listOf("бричку" to 0, "дома" to 1, "заплакал" to 3, "ребёнка" to 2),
    )
    private val english = files("English", listOf("evening" to "вечер", "even" to "даже", "house" to "дом", "run" to "бег", "run" to "бежать", "saw" to "пила", "see" to "видеть"), long = true)

    @Test
    fun aWordAndItsFormsAreFound() {
        assertNull("Nothing to look into", look("дом"))
        assertNull(add(chosen(zip(russian))))
        assertEquals(listOf("бричка" to listOf("Russian: carriage")), found("«Бричку»,"))
        assertEquals("The word itself comes before the word that it is a form of", listOf("дома" to listOf("Russian: at home"), "дом" to listOf("Russian: house")), found("дома"))
        assertEquals("verb\nto begin to cry", look("заплакал")!!.found.single().entries.single().second.text)
        assertEquals("to begin to cry", look("заплакал")!!.found.single().short)
        val none = look("бричечка")!!
        assertEquals(emptyList<FoundEntry>(), none.found)
        assertEquals("бричка", none.similar.first())
        assertNull("A sentence is nothing for a dictionary", look("он видел дом и бричку там"))
        assertNull(look("..."))
    }

    @Test
    fun englishFormsAreGuessed() {
        assertNull(add(chosen(zip(english))))
        assertEquals(listOf("house" to listOf("English: дом")), found("houses", "en"))
        assertEquals("Both entries of one word", listOf("run" to listOf("English: бег", "English: бежать")), found("ran"))
        assertEquals("An irregular form may be another word as well", listOf("saw", "see"), found("saw").map { it.first })
        assertEquals("A guess does not disturb a word that is known", listOf("evening"), found("evening").map { it.first })
        assertEquals("The book is French", emptyList<Any>(), found("houses", "fr"))
    }

    @Test
    fun thePartOfSpeechThatIsMeantComesFirst() {
        val run = listOf("run" to "<i>noun</i><br>бег", "run" to "<i>verb</i><br>бежать", "run" to "<i>noun</i><br>пробег")
        assertNull(add(chosen(zip(files("One", run)))))
        assertNull(add(chosen(zip(files("Two", run.take(2))))))
        val verbFirst = listOf("One: verb\nбежать", "One: noun\nбег", "One: noun\nпробег", "Two: verb\nбежать", "Two: noun\nбег")
        assertEquals("The order of the dictionaries stays", listOf("run" to verbFirst), found("ran"))
        assertEquals("бежать", look("ran")!!.found.single().short)
        val asItIs = listOf("One: noun\nбег", "One: verb\nбежать", "One: noun\nпробег", "Two: noun\nбег", "Two: verb\nбежать")
        assertEquals(listOf("run" to asItIs), found("run"))
        assertEquals("Both are possible", listOf("run" to asItIs), found("runs"))
        assertEquals("Not English", null, look("ran", "fr")?.found?.firstOrNull())
    }

    @Test
    fun theFormsOfOneDictionaryHelpTheOthers() {
        assertNull(add(chosen(zip(russian))))
        assertNull(add(chosen(zip(files("Explanatory", listOf("бричка" to "лёгкая повозка"))))))
        assertEquals(listOf("бричка" to listOf("Russian: carriage", "Explanatory: лёгкая повозка")), found("бричку"))
        val (first, second) = runBlocking { store.all.first() }
        runBlocking { store.putFirst(second.id) }
        assertEquals(listOf("бричка" to listOf("Explanatory: лёгкая повозка", "Russian: carriage")), found("бричка"))
        runBlocking { store.setOn(first.id, false) }
        assertEquals("Switched off", listOf("бричка" to listOf("Explanatory: лёгкая повозка")), found("бричка"))
        assertEquals("Its forms too", emptyList<Any>(), found("бричку"))
        val again = open()
        assertEquals("After a new start", listOf("Explanatory" to true, "Russian" to false), runBlocking { again.all.first() }.map { it.name to it.on })
        runBlocking { store.remove(second.id) }
        assertEquals(listOf("Russian"), runBlocking { store.all.first() }.map { it.name })
        assertNull("Only one is left, and it is off", look("бричка"))
    }

    @Test
    fun singleFilesAndANewerVersionAreTaken() {
        assertNull(add(*english.map { (name, data) -> chosen(data, name.substringAfter('/')) }.toTypedArray()))
        val about = runBlocking { store.all.first() }.single()
        assertEquals(listOf<Any>("English", 7, 0, "By nobody\nFree"), listOf(about.name, about.words, about.forms, about.description))
        assertNull(add(chosen(zip(files("English", listOf("house" to "здание"))))))
        assertEquals(about.id, runBlocking { store.all.first() }.single().id)
        assertEquals(listOf("house" to listOf("English: здание")), found("house"))
    }

    @Test
    fun whatIsNoDictionaryLeavesNothingBehind() {
        assertNull(add(chosen(zip(russian))))
        val before = File(folder, "all").walk().count()
        assertEquals(DictionaryProblem.UNKNOWN, add(chosen("Rar!....".toByteArray())))
        assertEquals(DictionaryProblem.UNKNOWN, add(chosen(zip(mapOf("a.txt" to ByteArray(9))))))
        assertEquals(DictionaryProblem.INCOMPLETE, add(chosen(zip(english - "dic/English.idx"))))
        assertEquals(DictionaryProblem.INCOMPLETE, add(chosen(english.getValue("dic/English.idx"), "English.idx")))
        val whole = zip(english)
        // Cut between two files a ZIP looks whole, only that something is missing.
        for (size in listOf(whole.size / 4, whole.size / 2)) assertTrue(add(chosen(whole.copyOf(size))) in listOf(DictionaryProblem.DAMAGED, DictionaryProblem.INCOMPLETE))
        assertEquals("The meanings lie outside of the file", DictionaryProblem.DAMAGED, add(chosen(zip(english + ("dic/English.dict.dz" to ByteArrayOutputStream().also { GZIPOutputStream(it).close() }.toByteArray())))))
        assertEquals(DictionaryProblem.UNREADABLE, add(ChosenFile("gone") { throw IOException("gone") }))
        assertEquals(DictionaryProblem.TOO_BIG, add(chosen(whole), to = open(limit = 50)))
        assertEquals("Nothing is left behind", before, File(folder, "all").walk().count())
        assertEquals("The old one still answers", 1, found("бричка").size)
    }

    @Test
    fun namesInAnArchiveLeadNowhere() {
        val evil = files("Evil", listOf("house" to "дом")).mapKeys { it.key.replace("dic/", "../../../../evil/") }
        // Since version 14 Android itself refuses such names. Before that the dictionary is taken, under a name of our own.
        assertTrue(add(chosen(zip(evil))) in listOf(null, DictionaryProblem.DAMAGED))
        assertTrue(folder.parentFile!!.walk().none { it.path.contains("evil", ignoreCase = true) })
        assertNull(add(*evil.map { (name, data) -> chosen(data, name) }.toTypedArray()))
        assertEquals(1, found("house").size)
        assertTrue(folder.parentFile!!.walk().none { it.path.contains("evil", ignoreCase = true) })
        assertNotEquals("Evil", runBlocking { store.all.first() }.single().id)
    }

    private fun inSentence(word: String, sentence: String) = runBlocking { store.look(word, "en", FoundWord(word, sentence, sentence.indexOf(word))) }!!

    @Test
    fun phrasesAroundTheWordComeFirst() {
        val words = listOf("bucket" to "ведро", "kick" to "пинать", "kick the bucket" to "умереть", "make up one's mind" to "решиться", "make up" to "мириться", "mind" to "ум")
        assertNull(add(chosen(zip(files("Phrases", words)))))
        val sentence = "Old Tom kicked the bucket last winter."
        val bucket = inSentence("bucket", sentence)
        assertEquals(listOf("kick the bucket"), bucket.phrases.map { it.word })
        assertEquals("kicked the bucket", bucket.phrases.single().inText)
        assertEquals(sentence.indexOf("kicked") until sentence.indexOf(" last"), bucket.phrases.single().inSentence)
        assertEquals("умереть", bucket.first!!.short)
        assertEquals("The word itself is still there", listOf("bucket"), bucket.found.map { it.word })
        assertEquals("Longest first", listOf("make up one's mind", "make up"), inSentence("made", "He made up his mind at once.").phrases.map { it.word })
        assertEquals("Without its sentence only the word", emptyList<FoundEntry>(), look("bucket", "en")!!.phrases)
        val selected = inSentence("make up", "They make up after every quarrel.")
        assertEquals("A selected phrase is not shown twice", listOf("make up"), selected.phrases.map { it.word } + selected.found.map { it.word })
        assertEquals(emptyList<FoundEntry>(), inSentence("bucket", "The bucket was empty.").phrases)
        val kickedOff = "They kicked off the season."
        assertEquals(emptyList<FoundEntry>(), inSentence("kicked", kickedOff).phrases)
        // A newer version of the dictionary takes the place of the old one, with its phrases.
        assertNull(add(chosen(zip(files("Phrases", words.map { if (it.first == "kick the bucket") it.first to "скончаться" else it } + ("kick off" to "начать"))))))
        assertEquals("скончаться", inSentence("bucket", sentence).first!!.short)
        assertEquals(listOf("kick off"), inSentence("kicked", kickedOff).phrases.map { it.word })
    }
}
