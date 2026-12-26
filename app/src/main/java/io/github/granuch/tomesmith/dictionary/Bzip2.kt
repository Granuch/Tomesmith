package io.github.granuch.tomesmith.dictionary

import java.io.EOFException
import java.io.IOException
import java.io.InputStream

/**
 * Unpacks bzip2, which Android does not know. Many old dictionaries come in it. The checksums are compared, so a
 * damaged file is an [IOException] and never a wrong text.
 */
class Bzip2InputStream(private val source: InputStream) : InputStream() {
    private var bits = 0L
    private var bitCount = 0

    /** How many bytes a block can have. */
    private var limit = 0
    private var next = IntArray(0)
    private var left = 0
    private var place = 0

    // The first of the two layers of repeated bytes that bzip2 has: four equal bytes are followed by a number of more.
    private var last = -1
    private var same = 0
    private var repeat = 0

    private var crc = 0
    private var wantedCrc = 0
    private var allCrc = 0
    private var ended = false

    init {
        begin(first = true)
    }

    /** Several files may follow each other in one. */
    private fun begin(first: Boolean): Boolean {
        val start = if (first) take(8) else source.read()
        if (!first && start < 0) return false
        if (start != 'B'.code || take(8) != 'Z'.code || take(8) != 'h'.code) throw IOException("Not bzip2")
        val size = take(8) - '0'.code
        if (size !in 1..9) throw IOException("Not bzip2")
        limit = size * 100_000
        next = IntArray(limit)
        allCrc = 0
        return true
    }

    private fun take(count: Int): Int {
        while (bitCount < count) {
            val byte = source.read()
            if (byte < 0) throw EOFException("The file ends too early")
            bits = bits shl 8 or byte.toLong()
            bitCount += 8
        }
        bitCount -= count
        return (bits shr bitCount and (1L shl count) - 1).toInt()
    }

    private fun long(): Int = take(16) shl 16 or take(16)

    override fun read(): Int {
        while (true) {
            if (repeat > 0) {
                repeat--
                return count(last)
            }
            if (left == 0) {
                if (ended || !block()) return -1
                continue
            }
            val entry = next[place]
            place = entry ushr 8
            left--
            val byte = entry and 0xFF
            if (same == 4) {
                repeat = byte
                same = 0
                continue
            }
            same = if (byte == last) same + 1 else 1
            last = byte
            return count(byte)
        }
    }

    override fun read(target: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        for (i in 0 until length) {
            val byte = read()
            if (byte < 0) return if (i == 0) -1 else i
            target[offset + i] = byte.toByte()
        }
        return length
    }

    private fun count(byte: Int): Int {
        crc = crc shl 8 xor CRC[crc ushr 24 xor byte]
        return byte
    }

    private var begun = false

    /** Reads the next block. False at the end of the file. */
    private fun block(): Boolean {
        if (begun) {
            if (crc.inv() != wantedCrc) throw IOException("The file is damaged")
            allCrc = (allCrc shl 1 or (allCrc ushr 31)) xor wantedCrc
        }
        val high = take(24)
        val low = take(24)
        if (high == 0x177245 && low == 0x385090) {
            if (long() != allCrc) throw IOException("The file is damaged")
            // The rest of the byte is empty.
            bitCount -= bitCount % 8
            begun = false
            ended = !begin(first = false)
            return !ended && block()
        }
        if (high != 0x314159 || low != 0x265359) throw IOException("The file is damaged")
        wantedCrc = long()
        begun = true
        crc = -1
        last = -1
        same = 0
        if (take(1) == 1) throw IOException("An old kind of bzip2")
        val origin = take(24)

        val groups = take(16)
        val used = ArrayList<Int>()
        for (group in 0 until 16) if (groups shr (15 - group) and 1 == 1) {
            val inside = take(16)
            for (i in 0 until 16) if (inside shr (15 - i) and 1 == 1) used += group * 16 + i
        }
        if (used.isEmpty()) throw IOException("The file is damaged")
        val end = used.size + 1

        val tableCount = take(3)
        val selectorCount = take(15)
        if (tableCount !in 2..6 || selectorCount == 0) throw IOException("The file is damaged")
        val order = (0 until tableCount).toMutableList()
        val selectors = IntArray(selectorCount) {
            var at = 0
            while (take(1) == 1) if (++at >= tableCount) throw IOException("The file is damaged")
            order.removeAt(at).also { order.add(0, it) }
        }
        val tables = List(tableCount) {
            var length = take(5)
            Codes(IntArray(end + 1) {
                while (true) {
                    if (length !in 1..20) throw IOException("The file is damaged")
                    if (take(1) == 0) break
                    if (take(1) == 0) length++ else length--
                }
                length
            })
        }

        val front = IntArray(used.size) { used[it] }
        val counts = IntArray(256)
        var size = 0
        var selector = 0
        var inGroup = 0
        var run = 0
        var runBit = 1
        while (true) {
            if (inGroup == 0) {
                if (selector == selectorCount) throw IOException("The file is damaged")
                inGroup = 50
                selector++
            }
            inGroup--
            val symbol = tables[selectors[selector - 1]].read()
            if (symbol <= 1) {
                // The length of a run in a number system with the digits 1 and 2.
                if (runBit > limit) throw IOException("The file is damaged")
                run += runBit shl symbol
                runBit = runBit shl 1
                continue
            }
            if (run > 0) {
                if (run > limit - size) throw IOException("The file is damaged")
                val byte = front[0]
                counts[byte] += run
                repeat(run) { next[size++] = byte }
                run = 0
                runBit = 1
            }
            if (symbol == end) break
            if (size == limit) throw IOException("The file is damaged")
            val at = symbol - 1
            val byte = front[at]
            System.arraycopy(front, 0, front, 1, at)
            front[0] = byte
            counts[byte]++
            next[size++] = byte
        }
        if (origin >= size) throw IOException("The file is damaged")
        // Where the block of every byte begins in the sorted order.
        var sum = 0
        for (i in 0 until 256) {
            val count = counts[i]
            counts[i] = sum
            sum += count
        }
        for (i in 0 until size) {
            val byte = next[i] and 0xFF
            next[counts[byte]] = next[counts[byte]] and 0xFF or (i shl 8)
            counts[byte]++
        }
        left = size
        place = next[origin] ushr 8
        return true
    }

    /** One table of Huffman codes, made from their lengths. */
    private inner class Codes(lengths: IntArray) {
        private val symbols = IntArray(lengths.size)

        /** For every length the last code, and what has to be taken from a code to get the place of its symbol. */
        private val lastCode = IntArray(21) { -1 }
        private val shift = IntArray(21)

        init {
            var code = 0
            var at = 0
            for (length in 1..20) {
                shift[length] = code - at
                for (symbol in lengths.indices) if (lengths[symbol] == length) {
                    symbols[at++] = symbol
                    lastCode[length] = code++
                }
                code = code shl 1
            }
        }

        fun read(): Int {
            var code = 0
            for (length in 1..20) {
                code = code shl 1 or take(1)
                if (lastCode[length] >= 0 && code <= lastCode[length]) {
                    val at = code - shift[length]
                    if (at in symbols.indices) return symbols[at]
                }
            }
            throw IOException("The file is damaged")
        }
    }

    override fun close() = source.close()

    private companion object {
        val CRC = IntArray(256) { start ->
            var value = start shl 24
            repeat(8) { value = if (value < 0) value shl 1 xor 0x04C11DB7 else value shl 1 }
            value
        }
    }
}
