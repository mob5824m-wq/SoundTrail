package mob5824.soundtrail.app.data

import java.nio.charset.StandardCharsets

/**
 * Immutable square QR code matrix (`size x size`, where `true` = dark module).
 */
internal class QrMatrix(
    val version: Int,
    val size: Int,
    private val modules: BooleanArray
) {
    operator fun get(x: Int, y: Int): Boolean = modules[y * size + x]
}

/**
 * Pure-Kotlin ISO/IEC 18004 QR Code encoder (Byte mode, Error Correction Level L, Versions 1..26).
 *
 * Kept dependency-free so SoundTrail renders scannable local QR codes for Passports without adding
 * any third-party barcode library.
 */
internal object QrEncoder {

    private const val MAX_VERSION = 26

    /**
     * Encodes [text] (UTF-8) into a standard QR Code matrix at ECC Level L.
     * Returns `null` if [text] is empty or exceeds Version 26 byte capacity (1,367 bytes).
     */
    fun encode(text: String): QrMatrix? {
        if (text.isEmpty()) return null
        val data = text.toByteArray(StandardCharsets.UTF_8)
        val version = chooseVersion(data.size) ?: return null
        val spec = SPECS[version]
        val size = 17 + 4 * version

        val dataCodewords = buildDataCodewords(data, version, spec.totalDataCodewords)
        val finalCodewords = addErrorCorrectionAndInterleave(dataCodewords, spec)

        val isFunction = BooleanArray(size * size)
        val base = BooleanArray(size * size)
        drawFunctionPatterns(base, isFunction, version, size)
        placeDataBits(base, isFunction, finalCodewords, size)

        var bestMask = 0
        var bestPenalty = Int.MAX_VALUE
        var bestModules = base
        for (mask in 0 until 8) {
            val candidate = base.copyOf()
            applyMask(candidate, isFunction, size, mask)
            drawFormatBits(candidate, size, mask)
            val penalty = computePenalty(candidate, size)
            if (penalty < bestPenalty) {
                bestPenalty = penalty
                bestMask = mask
                bestModules = candidate
            }
        }
        // Keep bestMask referenced cleanly.
        if (bestMask < 0) return null
        return QrMatrix(version = version, size = size, modules = bestModules)
    }

    private fun chooseVersion(byteCount: Int): Int? {
        for (v in 1..MAX_VERSION) {
            val charCountBits = if (v <= 9) 8 else 16
            val headerBits = 4 + charCountBits
            val maxBytes = (SPECS[v].totalDataCodewords * 8 - headerBits) / 8
            if (byteCount <= maxBytes) return v
        }
        return null
    }

    private fun buildDataCodewords(data: ByteArray, version: Int, totalDataCodewords: Int): ByteArray {
        val bits = BitBuffer()
        // Byte mode indicator: 0100
        bits.append(0b0100, 4)
        bits.append(data.size, if (version <= 9) 8 else 16)
        for (b in data) {
            bits.append(b.toInt() and 0xFF, 8)
        }
        val capacityBits = totalDataCodewords * 8
        val terminator = minOf(4, capacityBits - bits.length)
        bits.append(0, terminator)
        val padBits = (8 - (bits.length % 8)) % 8
        bits.append(0, padBits)

        val out = ByteArray(totalDataCodewords)
        var idx = 0
        while (idx * 8 < bits.length && idx < totalDataCodewords) {
            out[idx] = bits.byteAt(idx)
            idx++
        }
        var toggle = true
        while (idx < totalDataCodewords) {
            out[idx] = if (toggle) 0xEC.toByte() else 0x11.toByte()
            toggle = !toggle
            idx++
        }
        return out
    }

    private fun addErrorCorrectionAndInterleave(data: ByteArray, spec: VersionSpec): ByteArray {
        val numBlocks = spec.g1Blocks + spec.g2Blocks
        val dataBlocks = ArrayList<ByteArray>(numBlocks)
        val eccBlocks = ArrayList<ByteArray>(numBlocks)
        val gen = rsGeneratorPoly(spec.ecPerBlock)

        var offset = 0
        for (i in 0 until spec.g1Blocks) {
            val block = data.copyOfRange(offset, offset + spec.g1Data)
            offset += spec.g1Data
            dataBlocks += block
            eccBlocks += rsRemainder(block, gen)
        }
        for (i in 0 until spec.g2Blocks) {
            val block = data.copyOfRange(offset, offset + spec.g2Data)
            offset += spec.g2Data
            dataBlocks += block
            eccBlocks += rsRemainder(block, gen)
        }

        val totalBytes = spec.totalDataCodewords + numBlocks * spec.ecPerBlock
        val result = ByteArray(totalBytes)
        var outIdx = 0
        val maxDataLen = maxOf(spec.g1Data, spec.g2Data)
        for (i in 0 until maxDataLen) {
            for (block in dataBlocks) {
                if (i < block.size) result[outIdx++] = block[i]
            }
        }
        for (i in 0 until spec.ecPerBlock) {
            for (ecc in eccBlocks) {
                result[outIdx++] = ecc[i]
            }
        }
        return result
    }

    private fun drawFunctionPatterns(
        modules: BooleanArray,
        isFunction: BooleanArray,
        version: Int,
        size: Int
    ) {
        fun setFunc(x: Int, y: Int, dark: Boolean) {
            if (x in 0 until size && y in 0 until size) {
                val idx = y * size + x
                modules[idx] = dark
                isFunction[idx] = true
            }
        }

        // Timing patterns
        for (i in 0 until size) {
            setFunc(6, i, i % 2 == 0)
            setFunc(i, 6, i % 2 == 0)
        }

        // Three 7x7 finder patterns + 1-module white separators
        fun drawFinder(cx: Int, cy: Int) {
            for (dy in -4..4) {
                for (dx in -4..4) {
                    val dist = maxOf(kotlin.math.abs(dx), kotlin.math.abs(dy))
                    val dark = dist != 2 && dist != 4
                    setFunc(cx + dx, cy + dy, dark)
                }
            }
        }
        drawFinder(3, 3)
        drawFinder(size - 4, 3)
        drawFinder(3, size - 4)

        // Alignment patterns
        val alignCoords = alignmentCoordinates(version)
        for (ay in alignCoords) {
            for (ax in alignCoords) {
                val overlapsFinder =
                    (ax <= 8 && ay <= 8) ||
                        (ax >= size - 9 && ay <= 8) ||
                        (ax <= 8 && ay >= size - 9)
                if (overlapsFinder) continue
                for (dy in -2..2) {
                    for (dx in -2..2) {
                        val dist = maxOf(kotlin.math.abs(dx), kotlin.math.abs(dy))
                        setFunc(ax + dx, ay + dy, dist != 1)
                    }
                }
            }
        }

        // Reserve format info areas (filled after masking)
        for (i in 0..8) {
            if (i != 6) {
                setFunc(8, i, false)
                setFunc(i, 8, false)
            }
        }
        for (i in 0..7) {
            setFunc(size - 1 - i, 8, false)
            setFunc(8, size - 1 - i, false)
        }
        // Dark module
        setFunc(8, size - 8, true)

        // Version information bits (versions 7+)
        if (version >= 7) {
            var rem = version
            for (i in 0 until 12) {
                rem = (rem shl 1) xor ((rem ushr 11) * 0x1F25)
            }
            val bits = (version shl 12) or rem
            for (i in 0 until 18) {
                val dark = ((bits ushr i) and 1) != 0
                val a = size - 11 + (i % 3)
                val b = i / 3
                setFunc(a, b, dark)
                setFunc(b, a, dark)
            }
        }
    }

    private fun placeDataBits(
        modules: BooleanArray,
        isFunction: BooleanArray,
        codewords: ByteArray,
        size: Int
    ) {
        var bitIdx = 0
        val totalBits = codewords.size * 8
        var upward = true
        var right = size - 1
        while (right >= 1) {
            if (right == 6) right--
            for (vert in 0 until size) {
                val y = if (upward) size - 1 - vert else vert
                for (j in 0..1) {
                    val x = right - j
                    val idx = y * size + x
                    if (!isFunction[idx] && bitIdx < totalBits) {
                        val byteVal = codewords[bitIdx ushr 3].toInt() and 0xFF
                        val bit = (byteVal ushr (7 - (bitIdx and 7))) and 1
                        modules[idx] = bit != 0
                        bitIdx++
                    }
                }
            }
            upward = !upward
            right -= 2
        }
    }

    private fun applyMask(
        modules: BooleanArray,
        isFunction: BooleanArray,
        size: Int,
        mask: Int
    ) {
        for (y in 0 until size) {
            for (x in 0 until size) {
                val idx = y * size + x
                if (isFunction[idx]) continue
                val invert = when (mask) {
                    0 -> (x + y) % 2 == 0
                    1 -> y % 2 == 0
                    2 -> x % 3 == 0
                    3 -> (x + y) % 3 == 0
                    4 -> ((y / 2) + (x / 3)) % 2 == 0
                    5 -> (x * y) % 2 + (x * y) % 3 == 0
                    6 -> ((x * y) % 2 + (x * y) % 3) % 2 == 0
                    7 -> ((x + y) % 2 + (x * y) % 3) % 2 == 0
                    else -> false
                }
                if (invert) modules[idx] = !modules[idx]
            }
        }
    }

    private fun drawFormatBits(modules: BooleanArray, size: Int, mask: Int) {
        // ECC Level L format bits = 01
        val data = (0b01 shl 3) or mask
        var rem = data
        for (i in 0 until 10) {
            rem = (rem shl 1) xor ((rem ushr 9) * 0x537)
        }
        val bits = ((data shl 10) or rem) xor 0x5412

        fun set(x: Int, y: Int, dark: Boolean) {
            modules[y * size + x] = dark
        }

        // First copy (around top-left finder)
        for (i in 0..5) set(8, i, ((bits ushr i) and 1) != 0)
        set(8, 7, ((bits ushr 6) and 1) != 0)
        set(8, 8, ((bits ushr 7) and 1) != 0)
        set(7, 8, ((bits ushr 8) and 1) != 0)
        for (i in 9..14) set(14 - i, 8, ((bits ushr i) and 1) != 0)

        // Second copy (top-right and bottom-left)
        for (i in 0..7) set(size - 1 - i, 8, ((bits ushr i) and 1) != 0)
        for (i in 8..14) set(8, size - 15 + i, ((bits ushr i) and 1) != 0)
    }

    private fun computePenalty(modules: BooleanArray, size: Int): Int {
        var penalty = 0
        // Rule 1: adjacent modules in row/col with same color
        for (y in 0 until size) {
            var runColor = modules[y * size]
            var runLen = 1
            for (x in 1 until size) {
                val c = modules[y * size + x]
                if (c == runColor) {
                    runLen++
                } else {
                    if (runLen >= 5) penalty += 3 + (runLen - 5)
                    runColor = c
                    runLen = 1
                }
            }
            if (runLen >= 5) penalty += 3 + (runLen - 5)
        }
        for (x in 0 until size) {
            var runColor = modules[x]
            var runLen = 1
            for (y in 1 until size) {
                val c = modules[y * size + x]
                if (c == runColor) {
                    runLen++
                } else {
                    if (runLen >= 5) penalty += 3 + (runLen - 5)
                    runColor = c
                    runLen = 1
                }
            }
            if (runLen >= 5) penalty += 3 + (runLen - 5)
        }
        // Rule 2: 2x2 blocks of same color
        for (y in 0 until size - 1) {
            for (x in 0 until size - 1) {
                val c = modules[y * size + x]
                if (c == modules[y * size + x + 1] &&
                    c == modules[(y + 1) * size + x] &&
                    c == modules[(y + 1) * size + x + 1]
                ) {
                    penalty += 3
                }
            }
        }
        // Rule 4: balance of dark modules
        var dark = 0
        for (m in modules) if (m) dark++
        val total = size * size
        val k = kotlin.math.abs(dark * 20 - total * 10) / total
        penalty += k * 10
        return penalty
    }

    private fun rsGeneratorPoly(degree: Int): ByteArray {
        var poly = ByteArray(degree)
        poly[degree - 1] = 1
        var root = 1
        for (i in 0 until degree) {
            for (j in poly.indices) {
                poly[j] = gfMul(poly[j].toInt() and 0xFF, root).toByte()
                if (j + 1 < poly.size) {
                    poly[j] = ((poly[j].toInt() and 0xFF) xor (poly[j + 1].toInt() and 0xFF)).toByte()
                }
            }
            root = gfMul(root, 0x02)
        }
        return poly
    }

    private fun rsRemainder(data: ByteArray, generator: ByteArray): ByteArray {
        val result = ByteArray(generator.size)
        for (b in data) {
            val factor = (b.toInt() and 0xFF) xor (result[0].toInt() and 0xFF)
            System.arraycopy(result, 1, result, 0, result.size - 1)
            result[result.size - 1] = 0
            for (i in generator.indices) {
                result[i] = ((result[i].toInt() and 0xFF) xor gfMul(generator[i].toInt() and 0xFF, factor)).toByte()
            }
        }
        return result
    }

    private fun gfMul(x: Int, y: Int): Int {
        var z = 0
        for (i in 7 downTo 0) {
            z = (z shl 1) xor ((z ushr 7) * 0x11D)
            z = z xor (((y ushr i) and 1) * x)
        }
        return z
    }

    private fun alignmentCoordinates(version: Int): IntArray {
        if (version == 1) return IntArray(0)
        val count = version / 7 + 2
        val step = if (version == 32) 26 else ((version * 4 + count * 2 + 1) / (count * 2 - 2)) * 2
        val result = IntArray(count)
        result[0] = 6
        var pos = 17 + 4 * version - 7
        for (i in count - 1 downTo 1) {
            result[i] = pos
            pos -= step
        }
        return result
    }

    private class BitBuffer {
        private var bytes = ByteArray(64)
        var length: Int = 0
            private set

        fun append(value: Int, bitCount: Int) {
            for (i in bitCount - 1 downTo 0) {
                val byteIndex = length ushr 3
                if (byteIndex >= bytes.size) {
                    bytes = bytes.copyOf(bytes.size * 2)
                }
                if (((value ushr i) and 1) != 0) {
                    bytes[byteIndex] = (bytes[byteIndex].toInt() or (1 shl (7 - (length and 7)))).toByte()
                }
                length++
            }
        }

        fun byteAt(index: Int): Byte = bytes[index]
    }

    /** ISO/IEC 18004 Table 9 ECC Level L block parameters for Versions 1..26. */
    private data class VersionSpec(
        val ecPerBlock: Int,
        val g1Blocks: Int,
        val g1Data: Int,
        val g2Blocks: Int,
        val g2Data: Int
    ) {
        val totalDataCodewords: Int get() = g1Blocks * g1Data + g2Blocks * g2Data
    }

    private val SPECS: Array<VersionSpec> = arrayOf(
        VersionSpec(0, 0, 0, 0, 0), // unused index 0
        VersionSpec(7, 1, 19, 0, 0),     // v1
        VersionSpec(10, 1, 34, 0, 0),    // v2
        VersionSpec(15, 1, 55, 0, 0),    // v3
        VersionSpec(20, 1, 80, 0, 0),    // v4
        VersionSpec(26, 1, 108, 0, 0),   // v5
        VersionSpec(18, 2, 68, 0, 0),    // v6
        VersionSpec(20, 2, 78, 0, 0),    // v7
        VersionSpec(24, 2, 97, 0, 0),    // v8
        VersionSpec(30, 2, 116, 0, 0),   // v9
        VersionSpec(18, 2, 68, 2, 69),   // v10
        VersionSpec(20, 4, 81, 0, 0),    // v11
        VersionSpec(24, 2, 92, 2, 93),   // v12
        VersionSpec(26, 4, 107, 0, 0),   // v13
        VersionSpec(30, 3, 115, 1, 116), // v14
        VersionSpec(22, 5, 87, 1, 88),   // v15
        VersionSpec(24, 5, 98, 1, 99),   // v16
        VersionSpec(28, 1, 107, 5, 108), // v17
        VersionSpec(30, 5, 120, 1, 121), // v18
        VersionSpec(28, 3, 113, 4, 114), // v19
        VersionSpec(28, 3, 107, 5, 108), // v20
        VersionSpec(28, 4, 116, 4, 117), // v21
        VersionSpec(28, 2, 111, 7, 112), // v22
        VersionSpec(30, 4, 121, 5, 122), // v23
        VersionSpec(30, 6, 117, 4, 118), // v24
        VersionSpec(26, 8, 106, 4, 107), // v25
        VersionSpec(28, 10, 114, 2, 115) // v26
    )
}
