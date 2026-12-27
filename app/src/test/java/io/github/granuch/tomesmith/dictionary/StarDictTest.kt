package io.github.granuch.tomesmith.dictionary

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.Base64
import java.util.zip.GZIPOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.tukaani.xz.LZMA2Options
import org.tukaani.xz.XZOutputStream

class StarDictTest {
    private fun namesIn(archive: ByteArray): Map<String, String> = buildMap { eachFile(ByteArrayInputStream(archive)) { name, data -> put(name, data.readBytes().decodeToString()) } }

    private fun zip(files: Map<String, String>) = ByteArrayOutputStream().also { out ->
        ZipOutputStream(out).use { zip -> files.forEach { (name, text) -> zip.putNextEntry(ZipEntry(name)); zip.write(text.toByteArray()); zip.closeEntry() } }
    }.toByteArray()

    private val files = mapOf("dic/a.ifo" to "one", "dic/${"long".repeat(40)}.idx" to "x".repeat(1_500), "empty" to "")

    @Test
    fun everyKindOfArchiveIsRead() {
        val tar = tar(files)
        assertEquals(files, namesIn(zip(files)))
        assertEquals(files, namesIn(ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(tar) } }.toByteArray()))
        assertEquals(files, namesIn(ByteArrayOutputStream().also { out -> XZOutputStream(out, LZMA2Options()).use { it.write(tar) } }.toByteArray()))
        // Made with Python from a TAR with "dic/a.ifo" = "one" and "dic/b.idx" = "xyz" * 700.
        assertEquals(mapOf("dic/a.ifo" to "one", "dic/b.idx" to "xyz".repeat(700)), namesIn(Base64.getDecoder().decode(TAR_BZ2)))
    }

    @Test
    fun aFileThatNobodyReadsIsPassedOver() {
        val names = ArrayList<String>()
        eachFile(ByteArrayInputStream(zip(files))) { name, _ -> names += name }
        assertEquals(files.keys.toList(), names)
        names.clear()
        eachFile(ByteArrayInputStream(ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(tar(files)) } }.toByteArray())) { name, _ -> names += name }
        assertEquals(files.keys.toList(), names)
    }

    @Test
    fun anythingElseIsNoArchive() {
        for (bytes in listOf("Rar!....".toByteArray(), ByteArray(0), ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(ByteArray(900) { 7 }) } }.toByteArray())) {
            assertThrows(UnknownArchiveException::class.java) { namesIn(bytes) }
        }
    }

    @Test
    fun aDamagedArchiveIsNeverTakenForAWholeOne() {
        val whole = Base64.getDecoder().decode(TAR_BZ2)
        assertThrows(IOException::class.java) { namesIn(whole.copyOf(whole.size - 30)) }
        // Whatever byte is wrong, there is an error or the right text. Without the checksums some would pass.
        val right = namesIn(whole)
        for (place in whole.indices) {
            val read = try {
                namesIn(whole.copyOf().also { it[place] = (it[place].toInt() xor 0x10).toByte() })
            } catch (e: IOException) {
                continue
            }
            assertEquals("Byte $place", right, read)
        }
        val packed = ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(tar(files).copyOf(1_300)) } }.toByteArray()
        assertThrows(IOException::class.java) { namesIn(packed) }
    }

    @Test
    fun bzip2IsUnpackedAsPythonHasPackedIt() {
        fun unpacked(data: String) = Bzip2InputStream(ByteArrayInputStream(Base64.getDecoder().decode(data))).readBytes()
        assertEquals("hello hello hello bzip2 ".repeat(3), unpacked("QlpoOTFBWSZTWSk2GCwAABGZgEAAEAASZMAQIAAxADARUaMnqYht802hpCOIQQjH4u5IpwoSBSbDBYA=").decodeToString())
        // Long runs of one byte, and two files one after another.
        assertArrayEquals(ByteArray(1_000) { 'a'.code.toByte() } + "bbbb".toByteArray() + "end".toByteArray(), unpacked(RUNS_BZ2))
    }

    @Test
    fun theDescriptionIsRead() {
        val info = StarDictInfo.parse("StarDict's dict ifo file\r\nversion=3.0.0\r\nbookname = Mueller = 7 \r\nwordcount=46\r\nidxoffsetbits=64\r\nsametypesequence=tm\r\n")!!
        assertEquals("Mueller = 7", info.name)
        assertEquals(46, info.words)
        assertEquals("tm", info.types)
        assertTrue(info.longOffsets)
        // The older version does not know this line.
        assertFalse(StarDictInfo.parse("StarDict's dict ifo file\nversion=2.4.2\nbookname=A\nwordcount=1\nidxoffsetbits=64")!!.longOffsets)
        assertNull(StarDictInfo.parse("StarDict's treedict ifo file\nversion=2.4.2\nbookname=A\nwordcount=1"))
        assertNull(StarDictInfo.parse("StarDict's dict ifo file\nversion=2.4.2\nbookname=A"))
    }

    private fun parts(data: String, types: String?) = meaningParts(data.toByteArray(), types).map { "${it.type}:${it.text}" }

    @Test
    fun theDataOfAWordIsTakenApart() {
        assertEquals(listOf("m:a lamp"), parts("a lamp", "m"))
        assertEquals(listOf("t:lamp", "m:a light"), parts("lamp\u0000a light", "tm"))
        assertEquals(listOf("m:a light", "h:<b>x</b>"), parts("ma light\u0000h<b>x</b>\u0000", null))
        // The last sign for the end is missing.
        assertEquals(listOf("m:a light"), parts("ma light", null))
        // A sound of three bytes in the middle.
        assertEquals(listOf("m:before", "m:after"), parts("mbefore\u0000W\u0000\u0000\u0000\u0003abcmafter\u0000", null))
        assertEquals(listOf("m:after"), parts("\u0000\u0000\u0000\u0003abcafter", "Wm"))
        assertEquals(emptyList<String>(), parts("abc", "W"))
        assertThrows(IOException::class.java) { parts("W\u0000\u0000\u0009\u0009abc", null) }
    }

    private companion object {
        const val TAR_BZ2 = "QlpoOTFBWSZTWUWICSkAAHrbgcmAQAHtgACAfyGecCAACBggAJUEqZRoBoA9QAARSU00NGhoAejUeUz9bi0EHiFT7eCByymSMAyliYGwQIAgZsy4eDniA4YUcTRCXpkg0LBSSUrUUG5ImfrSpGhmTpbyVKlTbRRUS+oKolgVROgr/F3JFOFCQRYgJKQ="
        const val RUNS_BZ2 = "QlpoOTFBWSZTWbJHUp0AAAJBAcAAMAAAgAAIIAAhFMQZoJmUGugeLuSKcKEhZI6lOkJaaDkxQVkmU1myxTuRAAAAgQAGASAAIZgZhGF3JFOFCQssU7kQ"
    }
}

/** Small files as TAR has them, with a long name in a file of its own. */
internal fun tar(files: Map<String, String>): ByteArray = ByteArrayOutputStream().also { out ->
    fun entry(name: String, type: Char, data: ByteArray) {
        val header = ByteArray(512)
        fun put(at: Int, text: String) = text.toByteArray().copyInto(header, at)
        put(0, name.take(99))
        put(124, data.size.toString(8).padStart(11, '0'))
        put(148, "        ")
        header[156] = type.code.toByte()
        put(257, "ustar")
        put(148, header.sumOf { it.toInt() and 0xFF }.toString(8).padStart(6, '0') + "\u0000 ")
        out.write(header)
        out.write(data)
        out.write(ByteArray((512 - data.size % 512) % 512))
    }
    for ((name, text) in files) {
        if (name.length > 99) entry("././@LongLink", 'L', name.toByteArray() + 0)
        entry(name, '0', text.toByteArray())
    }
    out.write(ByteArray(1_024))
}.toByteArray()
