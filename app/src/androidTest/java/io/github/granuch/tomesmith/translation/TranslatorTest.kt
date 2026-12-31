package io.github.granuch.tomesmith.translation

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.granuch.tomesmith.update.Downloads
import io.github.granuch.tomesmith.update.sha256
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** With the real engine of Firefox and its real model from English to Russian, and with small made-up files for the rest. */
@RunWith(AndroidJUnit4::class)
class TranslatorTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val scope = CoroutineScope(Dispatchers.Default + Job())
    private val catalog = TranslationCatalog.parse(context.assets.open("translator/catalog.json").use { it.readBytes().decodeToString() })
    private val made = File(context.cacheDir, "translation-${System.nanoTime()}")

    @After
    fun clean() {
        scope.cancel()
        made.deleteRecursively()
    }

    /** Waits until nothing is downloaded any more, and returns what went wrong. */
    private fun finished(store: TranslationStore): Fetching = runBlocking { withTimeout(120_000) { store.fetching.first { it !is Fetching.Working } } }

    @Test
    fun aSentenceIsTranslatedWithItsWordMarked() = runBlocking {
        // Kept from one run to the next, so that the 32 MB come only once on every device.
        val store = TranslationStore(scope, File(context.filesDir, "translation-test"), catalog)
        if (store.pairFor("en") == null) {
            store.download(catalog.pairs.single { it.id == "en_ru" })
            assumeTrue("Without internet the model cannot come", (finished(store) as? Fetching.Failed)?.problem != FetchProblem.OFFLINE)
        }
        assertEquals(listOf("en_ru"), store.installed.value.map { it.id })
        val translator = Translator(context, store)
        fun word(sentence: String, word: String) = runBlocking {
            val start = sentence.indexOf(word)
            val began = System.nanoTime()
            val answer = translator.translate("en-GB", sentence, start, start + word.length)!!
            Log.i("TranslatorTest", "${(System.nanoTime() - began) / 1_000_000} ms: ${answer.text}")
            answer.text.substring(answer.marked!!.first, answer.marked.last + 1)
        }
        assertEquals("берегу", word("The boat drifted slowly towards the bank of the river.", "bank"))
        assertEquals("банк", word("He walked into the bank to ask for a loan.", "bank"))
        assertEquals("приговор", word("The judge gave him a light sentence.", "sentence"))
        val signs = translator.translate("en", "Fish & chips <cost> \"less\" than you think.", 0, 4)!!
        // "&" becomes "и", but signs of HTML come through as themselves.
        assertTrue(signs.text, "<cost>" in signs.text && "&lt;" !in signs.text)
        assertNull("No model for French", translator.translate("fr", "Bonjour.", 0, 7))
    }

    // ---- the store, with made-up files and without internet

    private class Connection(url: URL, private val body: ByteArray) : HttpURLConnection(url) {
        override fun connect() = Unit
        override fun disconnect() = Unit
        override fun usingProxy() = false
        override fun getResponseCode() = 200
        override fun getContentLengthLong() = body.size.toLong()
        override fun getInputStream(): InputStream = ByteArrayInputStream(body)
    }

    private val files = mapOf("engine" to "engine bytes", "model" to "model bytes", "vocab" to "vocabulary").mapValues { it.value.toByteArray() }
    private val address = "https://firefox-settings-attachments.cdn.mozilla.net/main-workspace/translations-models/"
    private fun file(name: String) = CatalogFile(address + name, files.getValue(name).size.toLong(), sha256(files.getValue(name)))
    private val small = TranslationCatalog(file("engine"), listOf(LanguagePair("en", "xx", "1.0", mapOf("model" to file("model"), "vocab" to file("vocab")))))

    /** A store whose downloads answer with [answer] for the last part of the address. */
    private fun store(answer: (String) -> ByteArray = { files.getValue(it) }) =
        TranslationStore(scope, made, small, Downloads(::isMozilla) { url -> Connection(url, answer(url.path.substringAfterLast('/'))) })

    @Test
    fun aPairComesWithTheEngineAndGoesWithIt() = runBlocking {
        val store = store()
        assertNull(store.pairFor("en"))
        store.download(small.pairs.single())
        assertEquals(Fetching.None, finished(store))
        assertEquals("en_xx", store.pairFor("en-US")!!.id)
        assertEquals("The only pair, for a book without a language", "en_xx", store.pairFor(null)!!.id)
        assertNull(store.pairFor("de"))
        assertEquals("model bytes", store.file("pair/en_xx/model")!!.readText())
        assertEquals("vocabulary", store.file("pair/en_xx/vocab")!!.readText())
        assertEquals("engine bytes", store.file("engine.wasm")!!.readText())
        assertNull("Only its own files", store.file("pair/en_xx/about.json"))
        assertNull(store.file("pair/../en_xx/model"))
        assertEquals("Another start finds it again", "en_xx", store().pairFor("en")!!.id)
        store.remove("en_xx")
        assertNull(store.pairFor("en"))
        assertFalse("The engine goes with the last pair", store.engineReady.value)
        assertEquals("Nothing is left", emptyList<String>(), made.list()!!.toList())
    }

    @Test
    fun aDamagedFileLeavesNothingBehind() = runBlocking {
        val store = store { name -> if (name == "vocab") "vocabularY".toByteArray() else files.getValue(name) }
        store.download(small.pairs.single())
        assertEquals(Fetching.Failed("en_xx", FetchProblem.DAMAGED), finished(store))
        assertNull(store.pairFor("en"))
        assertFalse(store.engineReady.value)
        assertEquals(emptyList<String>(), made.list()!!.toList())
        // The next attempt works.
        val good = store()
        good.download(small.pairs.single())
        assertEquals(Fetching.None, finished(good))
        assertNotNull(good.pairFor("en"))
    }
}
