package io.github.granuch.tomesmith.dictionary

import java.io.EOFException
import java.io.IOException
import java.io.InputStream

/**
 * What the `.ifo` file of a dictionary says. The format is described at
 * https://stardict-4.sourceforge.net/StarDictFileFormat. [types] are the kinds of all meanings when they are the same everywhere.
 */
class StarDictInfo(val name: String, val words: Int, val description: String, val types: String?, val longOffsets: Boolean) {
    companion object {
        private const val MAGIC = "StarDict's dict ifo file"

        /** Null when this is not the description of a dictionary. */
        fun parse(text: String): StarDictInfo? {
            val lines = text.removePrefix("\uFEFF").split("\r\n", "\n", "\r")
            if (lines.first().trim() != MAGIC) return null
            val values = lines.drop(1).filter { '=' in it }.associate { it.substringBefore('=').trim() to it.substringAfter('=').trim() }
            val words = values["wordcount"]?.toIntOrNull() ?: return null
            return StarDictInfo(
                name = values["bookname"]?.ifEmpty { null } ?: return null,
                words = words,
                description = values["description"].orEmpty(),
                types = values["sametypesequence"]?.ifEmpty { null },
                longOffsets = values["version"] == "3.0.0" && values["idxoffsetbits"] == "64",
            )
        }
    }
}

/** The specification allows 255. Some dictionaries do not care, but whoever has more is no dictionary. */
private const val LONGEST_WORD = 2_048

/** Reads words with what follows each of them: an `.idx` or a `.syn` file. */
class WordReader(private val input: InputStream) {
    private val word = ByteArray(LONGEST_WORD)

    /** Null at the end of the file. */
    fun word(): String? {
        var length = 0
        while (true) {
            val byte = input.read()
            if (byte < 0) return if (length == 0) null else throw EOFException("The dictionary ends too early")
            if (byte == 0) return word.decodeToString(0, length)
            if (length == LONGEST_WORD) throw IOException("A word without an end")
            word[length++] = byte.toByte()
        }
    }

    fun int(): Long {
        var value = 0L
        repeat(4) {
            val byte = input.read()
            if (byte < 0) throw EOFException("The dictionary ends too early")
            value = value shl 8 or byte.toLong()
        }
        return value
    }

    fun long(): Long = int() shl 32 or int()
}

/** A piece of a meaning. [type] says how it is written: `m` for plain text, `h` for HTML and so on. */
class MeaningPart(val type: Char, val text: String)

/** Takes the data of one word apart. What is not text, such as sounds and pictures, is left out. */
fun meaningParts(data: ByteArray, types: String?): List<MeaningPart> {
    val parts = ArrayList<MeaningPart>()
    var at = 0
    fun add(type: Char, last: Boolean) {
        val end: Int
        val next: Int
        if (type.isUpperCase()) {
            if (last) {
                end = data.size
            } else {
                if (at + 4 > data.size) throw IOException("A meaning is damaged")
                val size = (0 until 4).fold(0L) { sum, i -> sum shl 8 or (data[at + i].toLong() and 0xFF) }
                at += 4
                if (size > data.size - at) throw IOException("A meaning is damaged")
                end = at + size.toInt()
            }
            next = end
        } else {
            val zero = (at until data.size).firstOrNull { data[it].toInt() == 0 }
            // Only the last piece has no sign for its end, but some programs forget it, and others write one too many.
            end = if (last && types != null) data.size else zero ?: data.size
            next = end + if (zero == end) 1 else 0
        }
        if (type in TEXTS) parts += MeaningPart(type, data.decodeToString(at, end).trim('\u0000'))
        at = next
    }
    if (types != null) {
        types.forEachIndexed { i, type -> if (at <= data.size) add(type, last = i == types.lastIndex) }
    } else {
        while (at < data.size) add(data[at++].toInt().toChar(), last = false)
    }
    return parts.filter { it.text.isNotBlank() }
}

private const val TEXTS = "mltgxykwhn"
