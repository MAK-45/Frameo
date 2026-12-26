package io.github.mak45.cadre.photos

import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.RandomAccessFile

/**
 * Repère une photo JPEG coupée avant la fin, comme après une copie interrompue.
 *
 * Android la décode quand même, laisse du noir à la place de ce qui manque, et ne le signale qu'à partir d'Android 9.
 */
object JpegCheck {
    private const val START = 0xFFD8
    private const val END = 0xFFD9
    private const val SCAN = 0xDA

    /** @throws IOException si le fichier ne peut pas être lu. */
    fun isTruncated(file: File): Boolean {
        RandomAccessFile(file, "r").use { input ->
            if (input.length() < 4 || input.readUnsignedShort() != START) return false // un autre format
            input.seek(input.length() - 2)
            if (input.readUnsignedShort() == END) return false // presque toujours
        }
        // Certains téléphones ajoutent des données après l'image, comme la vidéo d'une photo animée.
        return !hasEnd(file)
    }

    private fun hasEnd(file: File): Boolean = DataInputStream(BufferedInputStream(FileInputStream(file))).use { input ->
        try {
            input.readUnsignedShort()
            !skipHeaders(input) || findEnd(input)
        } catch (_: EOFException) {
            false
        }
    }

    /**
     * Va jusqu'au début de l'image. Les blocs sont sautés en entier : la miniature qu'ils contiennent a sa propre fin.
     * Renvoie faux si la structure est inconnue : c'est alors au décodeur de juger.
     */
    private fun skipHeaders(input: DataInputStream): Boolean {
        var marker = 0
        while (marker != SCAN) {
            if (input.readUnsignedByte() != 0xFF) return false
            do marker = input.readUnsignedByte() while (marker == 0xFF)
            var left = input.readUnsignedShort() - 2
            while (left > 0) {
                val skipped = input.skipBytes(left)
                if (skipped == 0) throw EOFException()
                left -= skipped
            }
        }
        return true
    }

    private fun findEnd(input: DataInputStream): Boolean {
        val chunk = ByteArray(32 * 1024)
        var lastTwo = 0
        while (true) {
            val read = input.read(chunk)
            if (read < 0) return false
            for (i in 0 until read) {
                lastTwo = (lastTwo shl 8 or (chunk[i].toInt() and 0xFF)) and 0xFFFF
                if (lastTwo == END) return true
            }
        }
    }
}
