package io.github.granuch.tomesmith.translation

import android.util.Log
import io.github.granuch.tomesmith.update.Downloads
import io.github.granuch.tomesmith.update.NoSpaceException
import io.github.granuch.tomesmith.update.sha256
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** A pair of languages on the phone. [vocabularies] are the names of its files beside the model. */
data class InstalledPair(val from: String, val to: String, val version: String, val vocabularies: List<String>, val bytes: Long) {
    val id: String get() = "${from}_$to"
}

enum class FetchProblem { OFFLINE, DAMAGED, NO_SPACE }

sealed interface Fetching {
    data object None : Fetching

    /** [loaded] of [total] bytes of the [pair] and, the first time, of the engine. */
    data class Working(val pair: String, val loaded: Long, val total: Long) : Fetching

    data class Failed(val pair: String, val problem: FetchProblem) : Fetching
}

/**
 * The translation models that the user has downloaded, each in a folder of its own inside of [directory], with
 * `about.json`, without which the folder does not count, and the engine that runs them. Nothing is downloaded
 * without a tap, and only what [catalog] names, checked against its size and SHA-256.
 */
class TranslationStore(
    private val scope: CoroutineScope,
    private val directory: File,
    val catalog: TranslationCatalog,
    private val downloads: Downloads = Downloads(::isMozilla),
) {
    private val _installed = MutableStateFlow<List<InstalledPair>>(emptyList())
    val installed: StateFlow<List<InstalledPair>> = _installed.asStateFlow()

    private val _fetching = MutableStateFlow<Fetching>(Fetching.None)
    val fetching: StateFlow<Fetching> = _fetching.asStateFlow()

    private val _engineReady = MutableStateFlow(false)

    /** Whether the engine of [catalog] is there. A later version of the app may need another one. */
    val engineReady: StateFlow<Boolean> = _engineReady.asStateFlow()

    private val mutex = Mutex()
    private var job: Job? = null
    private val known = CompletableDeferred<Unit>()

    init {
        scope.launch {
            withContext(Dispatchers.IO) { mutex.withLock { read() } }
            known.complete(Unit)
        }
    }

    private val engine get() = File(directory, "engine-${catalog.engine.sha256.take(16)}.wasm")

    private fun read() {
        directory.listFiles { file -> file.name.startsWith(UNFINISHED) }?.forEach { it.deleteRecursively() }
        // An engine of an older version of the app.
        directory.listFiles { file -> file.name.startsWith("engine-") && file.name != engine.name }?.forEach { it.delete() }
        _engineReady.value = engine.isFile
        _installed.value = directory.listFiles().orEmpty().filter { File(it, ABOUT).isFile }.mapNotNull { folder ->
            try {
                val about = JSONObject(File(folder, ABOUT).readText())
                val vocabularies = about.getJSONArray("vocabularies").let { list -> (0 until list.length()).map { list.getString(it) } }
                InstalledPair(about.getString("from"), about.getString("to"), about.getString("version"), vocabularies, about.getLong("bytes"))
                    .takeIf { it.id == folder.name }
            } catch (e: JSONException) {
                Log.w(TAG, "A translation model cannot be read", e)
                null
            }
        }.sortedBy { it.id }
    }

    /**
     * The pair that translates from [language], the language of a book, when the engine is there as well. Without a
     * language the only pair there is, if there is one.
     */
    suspend fun pairFor(language: String?): InstalledPair? {
        known.await()
        if (!engineReady.value) return null
        val all = installed.value
        val wanted = languageOf(language) ?: return all.singleOrNull()
        return all.firstOrNull { it.from == wanted }
    }

    /** A file for the engine: "engine.wasm", or "pair/<id>/<name>". Null when there is none such. */
    fun file(path: String): File? {
        if (path == "engine.wasm") return engine.takeIf { it.isFile }
        val parts = path.split('/')
        if (parts.size != 3 || parts[0] != "pair") return null
        val pair = installed.value.find { it.id == parts[1] } ?: return null
        if (parts[2] != MODEL && parts[2] !in pair.vocabularies) return null
        return File(File(directory, pair.id), parts[2]).takeIf { it.isFile }
    }

    /** Downloads [pair], and the engine if it is not there yet. One at a time. */
    fun download(pair: LanguagePair) {
        if (_fetching.value is Fetching.Working) return
        val needed = listOfNotNull(catalog.engine.takeIf { !engine.isFile }?.let { "engine" to it }) + pair.files.toList()
        val total = needed.sumOf { it.second.size }
        _fetching.value = Fetching.Working(pair.id, 0, total)
        job = scope.launch {
            _fetching.value = try {
                withContext(Dispatchers.IO) { mutex.withLock { fetch(pair, needed, total) } }
                Fetching.None
            } catch (e: NoSpaceException) {
                Log.w(TAG, "No space for ${pair.id}", e)
                Fetching.Failed(pair.id, FetchProblem.NO_SPACE)
            } catch (e: DamagedException) {
                Log.w(TAG, "A file of ${pair.id} is not what it should be", e)
                Fetching.Failed(pair.id, FetchProblem.DAMAGED)
            } catch (e: IOException) {
                Log.w(TAG, "${pair.id} was not downloaded", e)
                Fetching.Failed(pair.id, FetchProblem.OFFLINE)
            }
        }
    }

    /** Stops a download; nothing of it stays. */
    fun cancel() {
        job?.cancel()
        _fetching.value = Fetching.None
    }

    /** Forgets a failure that has been shown. */
    fun close() {
        if (_fetching.value is Fetching.Failed) _fetching.value = Fetching.None
    }

    suspend fun remove(id: String) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val folder = File(directory, id)
            // Without this file it is gone, whatever happens to the rest.
            File(folder, ABOUT).delete()
            folder.deleteRecursively()
            // The engine is of no use without a model.
            if (directory.listFiles().orEmpty().none { File(it, ABOUT).isFile }) engine.delete()
            read()
        }
    }

    private suspend fun fetch(pair: LanguagePair, needed: List<Pair<String, CatalogFile>>, total: Long) {
        val unfinished = File(directory, "$UNFINISHED${System.nanoTime()}")
        try {
            if (!unfinished.mkdirs()) throw IOException("No folder for translations")
            var before = 0L
            for ((kind, file) in needed) {
                val target = File(unfinished, kind)
                downloads.file(file.address, target, file.size) { loaded, _ -> _fetching.value = Fetching.Working(pair.id, before + loaded, total) }
                before += file.size
                if (target.length() != file.size || sha256(target) != file.sha256) throw DamagedException(kind)
            }
            File(unfinished, "engine").takeIf { it.isFile }?.let { if (!it.renameTo(engine)) throw IOException("The engine cannot be moved") }
            val about = JSONObject().put("from", pair.from).put("to", pair.to).put("version", pair.version).put("bytes", pair.bytes)
                .put("vocabularies", JSONArray(vocabulariesOf(pair.files.keys)))
            File(unfinished, ABOUT).writeText(about.toString())
            val target = File(directory, pair.id)
            // A newer version of the same pair takes the place of the old one.
            File(target, ABOUT).delete()
            target.deleteRecursively()
            if (!unfinished.renameTo(target)) throw IOException("The model cannot be moved")
        } finally {
            unfinished.deleteRecursively()
            read()
        }
    }

    private class DamagedException(kind: String) : IOException("$kind is not the file of the catalog")

    private companion object {
        const val TAG = "TranslationStore"
        const val UNFINISHED = "unfinished-"
        const val ABOUT = "about.json"
    }
}
