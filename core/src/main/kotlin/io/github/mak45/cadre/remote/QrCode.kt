package io.github.mak45.cadre.remote

import kotlin.math.abs

/**
 * Générateur de QR code (mode octet, correction moyenne, versions 1 à 6 : jusqu'à 106 octets).
 * Suffisant pour l'adresse de la télécommande, sans ajouter de bibliothèque.
 */
class QrCode private constructor(val size: Int, private val dark: Array<BooleanArray>) {

    fun isDark(x: Int, y: Int): Boolean = dark[y][x]

    companion object {
        /** Par version : octets de données, octets de correction par bloc, nombre de blocs. */
        private val VERSIONS = arrayOf(
            intArrayOf(16, 10, 1), intArrayOf(28, 16, 1), intArrayOf(44, 26, 1),
            intArrayOf(64, 18, 2), intArrayOf(86, 24, 2), intArrayOf(108, 16, 4),
        )
        private const val MEDIUM_CORRECTION = 0

        /** @throws IllegalArgumentException si [text] est trop long. */
        fun encode(text: String): QrCode {
            val data = text.toByteArray()
            val version = VERSIONS.indexOfFirst { data.size + 2 <= it[0] } + 1
            require(version > 0) { "Texte trop long pour le QR code : ${data.size} octets" }
            val bits = interleave(pack(data, VERSIONS[version - 1][0]), version)
            return (0..7).map { mask -> Builder(version).build(bits, mask) }.minBy(::penalty)
        }

        /** Mode, longueur, texte, puis remplissage normalisé. */
        private fun pack(data: ByteArray, capacity: Int): IntArray {
            val result = IntArray(capacity)
            // 4 bits de mode (0100) + 8 bits de longueur : tout le reste est décalé d'un demi-octet.
            result[0] = 0x40 or (data.size shr 4)
            result[1] = (data.size and 0xF) shl 4
            data.forEachIndexed { i, byte ->
                val value = byte.toInt() and 0xFF
                result[i + 1] = result[i + 1] or (value shr 4)
                result[i + 2] = (value and 0xF) shl 4
            }
            for (i in data.size + 2 until capacity) result[i] = if ((i - data.size) % 2 == 0) 0xEC else 0x11
            return result
        }

        private fun interleave(data: IntArray, version: Int): IntArray {
            val (capacity, correctionSize, blockCount) = VERSIONS[version - 1]
            val blockSize = capacity / blockCount
            val blocks = List(blockCount) { data.copyOfRange(it * blockSize, (it + 1) * blockSize) }
            val corrections = blocks.map { ReedSolomon.correction(it, correctionSize) }
            val result = ArrayList<Int>()
            for (i in 0 until blockSize) blocks.forEach { result += it[i] }
            for (i in 0 until correctionSize) corrections.forEach { result += it[i] }
            return result.toIntArray()
        }

        /** Note de lisibilité de la norme : plus elle est basse, plus le code est facile à lire. */
        private fun penalty(qr: QrCode): Int {
            val n = qr.size
            var score = 0
            for (vertical in booleanArrayOf(false, true)) {
                val at = { line: Int, i: Int -> if (vertical) qr.isDark(line, i) else qr.isDark(i, line) }
                for (line in 0 until n) {
                    var run = 1
                    for (i in 1..n) {
                        if (i < n && at(line, i) == at(line, i - 1)) {
                            run++
                        } else {
                            if (run >= 5) score += run - 2
                            run = 1
                        }
                    }
                    for (i in 0..n - 11) {
                        if (FINDER_LIKE.any { pattern -> pattern.indices.all { at(line, i + it) == pattern[it] } }) score += 40
                    }
                }
            }
            var darkCount = 0
            for (y in 0 until n) for (x in 0 until n) {
                val color = qr.isDark(x, y)
                if (color) darkCount++
                if (x + 1 < n && y + 1 < n && color == qr.isDark(x + 1, y) && color == qr.isDark(x, y + 1) &&
                    color == qr.isDark(x + 1, y + 1)
                ) {
                    score += 3
                }
            }
            return score + abs(darkCount * 20 - n * n * 10) / (n * n) * 10
        }

        private val FINDER_LIKE = listOf("10111010000", "00001011101").map { it.map { c -> c == '1' }.toBooleanArray() }
    }

    private class Builder(private val version: Int) {
        private val n = 17 + 4 * version
        private val dark = Array(n) { BooleanArray(n) }
        private val reserved = Array(n) { BooleanArray(n) }

        fun build(codewords: IntArray, mask: Int): QrCode {
            finder(3, 3)
            finder(n - 4, 3)
            finder(3, n - 4)
            if (version > 1) alignment(n - 7, n - 7)
            for (i in 8 until n - 8) {
                set(i, 6, i % 2 == 0)
                set(6, i, i % 2 == 0)
            }
            format(mask)
            fill(codewords, mask)
            return QrCode(n, dark)
        }

        private fun set(x: Int, y: Int, value: Boolean) {
            dark[y][x] = value
            reserved[y][x] = true
        }

        private fun finder(centerX: Int, centerY: Int) {
            for (dy in -4..4) for (dx in -4..4) {
                val x = centerX + dx
                val y = centerY + dy
                val ring = maxOf(abs(dx), abs(dy))
                if (x in 0 until n && y in 0 until n) set(x, y, ring != 2 && ring != 4)
            }
        }

        private fun alignment(centerX: Int, centerY: Int) {
            for (dy in -2..2) for (dx in -2..2) set(centerX + dx, centerY + dy, maxOf(abs(dx), abs(dy)) != 1)
        }

        /** Niveau de correction et masque, protégés par un code BCH et écrits deux fois. */
        private fun format(mask: Int) {
            val data = MEDIUM_CORRECTION shl 3 or mask
            var remainder = data
            repeat(10) { remainder = (remainder shl 1) xor ((remainder shr 9) * 0x537) }
            val bits = (data shl 10 or remainder) xor 0x5412
            val bit = { i: Int -> bits shr i and 1 == 1 }
            for (i in 0..5) set(8, i, bit(i))
            set(8, 7, bit(6))
            set(8, 8, bit(7))
            set(7, 8, bit(8))
            for (i in 9..14) set(14 - i, 8, bit(i))
            for (i in 0..7) set(n - 1 - i, 8, bit(i))
            for (i in 8..14) set(8, n - 15 + i, bit(i))
            set(8, n - 8, true)
        }

        /** Remplit en zigzag, deux colonnes à la fois, de bas en haut puis de haut en bas. */
        private fun fill(codewords: IntArray, mask: Int) {
            var index = 0
            var right = n - 1
            while (right >= 1) {
                if (right == 6) right = 5
                for (step in 0 until n) for (column in 0..1) {
                    val x = right - column
                    val upward = (right + 1) and 2 == 0
                    val y = if (upward) n - 1 - step else step
                    if (reserved[y][x]) continue
                    val bit = index < codewords.size * 8 && codewords[index / 8] shr (7 - index % 8) and 1 == 1
                    dark[y][x] = bit xor masked(mask, x, y)
                    index++
                }
                right -= 2
            }
        }

        private fun masked(mask: Int, x: Int, y: Int): Boolean = when (mask) {
            0 -> (x + y) % 2 == 0
            1 -> y % 2 == 0
            2 -> x % 3 == 0
            3 -> (x + y) % 3 == 0
            4 -> (x / 3 + y / 2) % 2 == 0
            5 -> x * y % 2 + x * y % 3 == 0
            6 -> (x * y % 2 + x * y % 3) % 2 == 0
            else -> ((x + y) % 2 + x * y % 3) % 2 == 0
        }
    }

    /** Code correcteur d'erreurs sur le corps fini à 256 éléments. */
    private object ReedSolomon {
        fun correction(data: IntArray, size: Int): IntArray {
            val divisor = divisor(size)
            val result = IntArray(size)
            for (value in data) {
                val factor = value xor result[0]
                result.copyInto(result, 0, 1)
                result[size - 1] = 0
                for (i in 0 until size) result[i] = result[i] xor multiply(divisor[i], factor)
            }
            return result
        }

        private fun divisor(size: Int): IntArray {
            val result = IntArray(size)
            result[size - 1] = 1
            var root = 1
            repeat(size) {
                for (j in 0 until size) {
                    result[j] = multiply(result[j], root)
                    if (j + 1 < size) result[j] = result[j] xor result[j + 1]
                }
                root = multiply(root, 2)
            }
            return result
        }

        private fun multiply(a: Int, b: Int): Int {
            var product = 0
            for (i in 7 downTo 0) {
                product = (product shl 1) xor ((product shr 7) * 0x11D)
                product = product xor ((b shr i and 1) * a)
            }
            return product
        }
    }
}
