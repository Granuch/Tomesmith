package io.github.granuch.tomesmith.translation

import java.net.URL
import org.json.JSONObject

/** A file that can be downloaded, and what it has to be. */
data class CatalogFile(val address: String, val size: Long, val sha256: String)

/**
 * Models that translate from one language into another, such as "en" to "ru". [files] are the model and its vocabulary,
 * or one vocabulary for each language, by their kind: "model", "vocab", "srcvocab", "trgvocab".
 */
data class LanguagePair(val from: String, val to: String, val version: String, val files: Map<String, CatalogFile>) {
    /** Also the name of its folder. A language may have a hyphen, as "zh-Hans". */
    val id: String get() = "${from}_$to"
    val bytes: Long get() = files.values.sumOf { it.size }
}

/** The vocabularies of a pair in the order in which the engine takes them: the one of the source first. */
internal fun vocabulariesOf(kinds: Collection<String>): List<String> = kinds.filter { it != MODEL }.sorted()

internal const val MODEL = "model"

/** What can be downloaded: the [engine], which runs in a page, and the [pairs] of languages. Written by `.github/scripts/translation-catalog.py`. */
class TranslationCatalog(val engine: CatalogFile, val pairs: List<LanguagePair>) {
    companion object {
        fun parse(json: String): TranslationCatalog {
            val all = JSONObject(json)
            val pairs = all.getJSONArray("pairs")
            return TranslationCatalog(
                engine = file(all.getJSONObject("engine")),
                pairs = (0 until pairs.length()).map { i ->
                    val pair = pairs.getJSONObject(i)
                    val files = pair.getJSONObject("files")
                    LanguagePair(pair.getString("from"), pair.getString("to"), pair.getString("version"), files.keys().asSequence().associateWith { file(files.getJSONObject(it)) })
                },
            )
        }

        private fun file(json: JSONObject) = CatalogFile(json.getString("address"), json.getLong("size"), json.getString("sha256"))
    }
}

/** Only the files of Mozilla's translations, from the place where Firefox takes them, and without being led elsewhere. */
internal fun isMozilla(address: URL, led: Boolean): Boolean =
    !led && address.protocol == "https" && address.userInfo == null && address.port in setOf(-1, 443) && address.host == "firefox-settings-attachments.cdn.mozilla.net" &&
        address.path.startsWith("/main-workspace/translations-") && ".." !in address.path && '%' !in address.path && address.query == null

/** The language in which pairs are looked for: "en" for "en-US" or "EN_gb". Chinese keeps its kind of writing, as "zh-Hans". */
internal fun languageOf(code: String?): String? {
    val parts = code?.trim()?.replace('_', '-')?.split('-')?.filter { it.isNotEmpty() } ?: return null
    val language = parts.firstOrNull()?.lowercase() ?: return null
    val script = parts.drop(1).firstOrNull { it.length == 4 }?.let { it.lowercase().replaceFirstChar(Char::uppercase) }
    return if (language == "zh" && script != null) "zh-$script" else language
}
