package io.github.granuch.tomesmith.dictionary

import java.io.BufferedInputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.GZIPInputStream
import java.util.zip.ZipInputStream
import org.tukaani.xz.XZInputStream

/** The file is not one of the archives in which dictionaries come. */
class UnknownArchiveException : IOException("Not a known archive")

private const val XZ_MEMORY_KIB = 100 * 1024

/**
 * Shows every file of an archive to [visit], with its name: ZIP, or TAR packed with gzip, xz or bzip2. What it is
 * decides the beginning of the file and not its name. A name may say anything, so nobody may use it as a path.
 */
fun eachFile(source: InputStream, visit: (name: String, data: InputStream) -> Unit) {
    val input = source.buffered()
    val begin = input.peek(6)
    fun startsWith(vararg bytes: Int) = bytes.withIndex().all { (i, byte) -> begin.getOrNull(i)?.toInt()?.and(0xFF) == byte }
    when {
        startsWith(0x50, 0x4B, 3, 4) -> ZipInputStream(input).let { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (!entry.isDirectory) visit(entry.name, zip)
            }
        }
        startsWith(0x1F, 0x8B) -> eachFileOfTar(GZIPInputStream(input).buffered(), visit)
        startsWith(0xFD, 0x37, 0x7A, 0x58, 0x5A) -> eachFileOfTar(XZInputStream(input, XZ_MEMORY_KIB).buffered(), visit)
        startsWith(0x42, 0x5A, 0x68) -> eachFileOfTar(Bzip2InputStream(input).buffered(), visit)
        else -> throw UnknownArchiveException()
    }
}

private fun BufferedInputStream.peek(count: Int): ByteArray {
    mark(count)
    return readNBytes(count).also { reset() }
}

private const val BLOCK = 512

private fun eachFileOfTar(input: InputStream, visit: (String, InputStream) -> Unit) {
    var longName: String? = null
    var first = true
    while (true) {
        val header = input.readNBytes(BLOCK)
        if (header.isEmpty()) return
        if (header.size == BLOCK && header.all { it.toInt() == 0 }) {
            // The checksum of the packed data comes at its very end, and only whoever gets there has it compared.
            input.copyTo(OutputStream.nullOutputStream())
            return
        }
        if (header.size < BLOCK) throw EOFException("The archive ends too early")
        // The sum of all bytes of the header, with spaces in place of the sum itself.
        val sum = header.withIndex().sumOf { (i, byte) -> if (i in 148..155) 32 else byte.toInt() and 0xFF }
        if (number(header, 148, 8) != sum.toLong()) throw if (first) UnknownArchiveException() else IOException("The archive is damaged")
        first = false
        val size = number(header, 124, 12)
        if (size < 0) throw IOException("The archive is damaged")
        val data = Part(input, size)
        when (header[156].toInt().toChar()) {
            // A long name comes as a file of its own before the file that it belongs to.
            'L' -> longName = text(data.readNBytes(MOST_NAME), 0, MOST_NAME)
            'x' -> longName = PAX_PATH.find(data.readNBytes(MOST_NAME).decodeToString())?.groupValues?.get(1) ?: longName
            '0', '\u0000' -> {
                val folder = if (text(header, 257, 5) == "ustar") text(header, 345, 155) else ""
                visit(longName ?: listOf(folder, text(header, 0, 100)).filter { it.isNotEmpty() }.joinToString("/"), data)
                longName = null
            }
            else -> longName = null
        }
        data.skipRest()
        Part(input, (BLOCK - size % BLOCK) % BLOCK).skipRest()
    }
}

private const val MOST_NAME = 4096
private val PAX_PATH = Regex("(?:^|\\n)\\d+ path=([^\\n]*)")

private fun text(bytes: ByteArray, from: Int, length: Int): String {
    val end = (from until minOf(from + length, bytes.size)).firstOrNull { bytes[it].toInt() == 0 } ?: minOf(from + length, bytes.size)
    return bytes.decodeToString(from, end)
}

/** An octal number, as TAR has them. A size beyond 8 GB has another form, and no dictionary is so big. */
private fun number(header: ByteArray, from: Int, length: Int): Long = text(header, from, length).trim().toLongOrNull(8) ?: -1

/** The next [left] bytes of [source]. */
private class Part(private val source: InputStream, private var left: Long) : InputStream() {
    override fun read(): Int {
        if (left == 0L) return -1
        val byte = source.read()
        if (byte < 0) throw EOFException("The archive ends too early")
        left--
        return byte
    }

    override fun read(target: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (left == 0L) return -1
        val count = source.read(target, offset, minOf(length.toLong(), left).toInt())
        if (count < 0) throw EOFException("The archive ends too early")
        left -= count
        return count
    }

    fun skipRest() {
        val nowhere = ByteArray(8 * 1024)
        while (read(nowhere, 0, nowhere.size) >= 0) Unit
    }
}
