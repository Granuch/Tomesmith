package io.github.granuch.tomesmith.translation

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject

class TranslationException(message: String, cause: Throwable? = null) : IOException(message, cause)

/**
 * Translates sentences without internet, with the engine of Firefox in a page that nobody sees. The page lives while it
 * is used and a few minutes longer, because the engine and its model take a lot of memory.
 */
class Translator(private val context: Context, private val store: TranslationStore) {
    private val main = Handler(Looper.getMainLooper())
    private val waiting = ConcurrentHashMap<Int, CompletableDeferred<String>>()
    private val mutex = Mutex()

    // Only on the main thread.
    private var web: WebView? = null
    private var loaded = CompletableDeferred<Unit>()
    private var next = 0
    private val idle = Runnable { close() }

    /**
     * [sentence] in the language of the user, with the words from [start] up to [end] marked in the translation too.
     * Null when no model translates from [language]. Throws [TranslationException] when the engine fails.
     */
    suspend fun translate(language: String?, sentence: String, start: Int, end: Int): Translated? {
        val pair = store.pairFor(language) ?: return null
        return unmarked(run(pair, markedHtml(sentence, start, end)))
    }

    private suspend fun run(pair: InstalledPair, html: String): String = mutex.withLock {
        val answer = CompletableDeferred<String>()
        var id = 0
        try {
            withTimeout(TIMEOUT_MS) {
                val page = withContext(Dispatchers.Main) {
                    main.removeCallbacks(idle)
                    id = next++
                    waiting[id] = answer
                    if (web == null) open()
                    loaded
                }
                page.await()
                withContext(Dispatchers.Main) {
                    web?.evaluateJavascript("translate($id, ${JSONObject.quote(pair.id)}, ${JSONArray(pair.vocabularies)}, ${JSONObject.quote(html)})", null)
                }
                answer.await()
            }
        } catch (e: TimeoutCancellationException) {
            // The engine does not answer any more: it starts anew the next time.
            withContext(Dispatchers.Main + NonCancellable) { close() }
            throw TranslationException("The engine did not answer", e)
        } finally {
            waiting.remove(id)
            withContext(Dispatchers.Main + NonCancellable) {
                main.removeCallbacks(idle)
                main.postDelayed(idle, IDLE_MS)
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
    private fun open() {
        loaded = CompletableDeferred()
        val view = WebView(context)
        view.settings.javaScriptEnabled = true
        view.settings.blockNetworkLoads = true
        view.settings.allowFileAccess = false
        view.settings.allowContentAccess = false
        view.addJavascriptInterface(Bridge(), "Tomesmith")
        view.webViewClient = Client()
        web = view
        view.loadUrl(ADDRESS)
    }

    /** Frees the memory of the engine; it starts again when it is needed. */
    private fun close() {
        main.removeCallbacks(idle)
        web?.destroy()
        web = null
        val gone = TranslationException("The engine was closed")
        loaded.completeExceptionally(gone)
        waiting.values.forEach { it.completeExceptionally(gone) }
        waiting.clear()
    }

    /** Called by the page, on a thread of its own. */
    private inner class Bridge {
        @JavascriptInterface
        fun answer(id: Int, text: String) {
            waiting[id]?.complete(text)
        }

        @JavascriptInterface
        fun fail(id: Int, message: String) {
            Log.w(TAG, "The engine failed: $message")
            waiting[id]?.completeExceptionally(TranslationException(message))
        }
    }

    private inner class Client : WebViewClient() {
        override fun onPageFinished(view: WebView, url: String?) {
            if (view == web) loaded.complete(Unit)
        }

        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true

        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
            val url = request.url
            val path = url.path.orEmpty().removePrefix("/").ifEmpty { "index.html" }
            if (url.host != HOST || ".." in path) return missing()
            return try {
                when (path) {
                    "index.html" -> WebResourceResponse("text/html", "utf-8", context.assets.open("translator/index.html"))
                    "bergamot-translator.js", "translator.js" -> WebResourceResponse("text/javascript", "utf-8", context.assets.open("translator/$path"))
                    else -> store.file(path)?.let { file -> WebResourceResponse(if (path.endsWith(".wasm")) "application/wasm" else "application/octet-stream", null, file.inputStream()) } ?: missing()
                }
            } catch (e: IOException) {
                Log.w(TAG, "$path cannot be read", e)
                missing()
            }
        }

        private fun missing() = WebResourceResponse("text/plain", "utf-8", 404, "Not found", emptyMap(), ByteArray(0).inputStream())

        /** Android may stop the engine to free memory. Without this it would close the whole app. */
        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            Log.w(TAG, "The page engine was stopped, crash: ${detail.didCrash()}")
            if (view == web) close()
            return true
        }
    }

    private companion object {
        const val TAG = "Translator"
        const val HOST = "translator.invalid"
        const val ADDRESS = "https://$HOST/"

        /** Starting the engine and reading a model takes a few seconds on a slow phone; a sentence much less. */
        const val TIMEOUT_MS = 30_000L
        const val IDLE_MS = 3 * 60_000L
    }
}
