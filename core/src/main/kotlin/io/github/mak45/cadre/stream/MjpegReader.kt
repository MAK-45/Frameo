package io.github.mak45.cadre.stream

import java.io.BufferedInputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream

/** Une image JPEG encore compressée : les [length] premiers octets de [bytes]. Fait pour être réutilisé. */
class JpegFrame {
    var bytes = ByteArray(128 * 1024)
        private set
    var length = 0
        internal set

    internal fun ensure(size: Int, limit: Int) {
        if (bytes.size < size) bytes = bytes.copyOf(maxOf(size, bytes.size * 2).coerceAtMost(limit))
    }
}

/**
 * Lit un flux MJPEG (`multipart/x-mixed-replace`) image par image, sans allouer de mémoire à chaque image.
 *
 * C'est le format du serveur de rendu du dossier `renderer/`, mais aussi celui de la plupart des caméras IP.
 */
class MjpegReader(input: InputStream) {
    private val input = BufferedInputStream(input, 32 * 1024)

    /** Remplit [frame] avec l'image suivante. @throws IOException si le flux s'arrête ou n'est pas du MJPEG. */
    fun next(frame: JpegFrame) {
        val announced = readHeaders()
        if (announced > MAX_FRAME) throw IOException("Image trop grande : $announced octets")
        if (announced > 0) readExactly(frame, announced) else readUntilEndOfImage(frame)
    }

    /** Lit les en-têtes d'une image. Renvoie sa taille annoncée, ou 0 si elle est absente. */
    private fun readHeaders(): Int {
        var size = 0
        var sawHeader = false
        for (count in 0 until MAX_HEADER_LINES) {
            val line = readLine()
            if (line.isEmpty()) {
                if (sawHeader) return size
                continue // ligne vide entre deux images
            }
            if (line.startsWith("--")) continue // séparateur
            sawHeader = true
            if (line.startsWith("content-length:", ignoreCase = true)) {
                size = line.substringAfter(':').trim().toIntOrNull() ?: 0
            }
        }
        throw IOException("Ce n'est pas un flux MJPEG")
    }

    private fun readLine(): String {
        val line = StringBuilder()
        while (true) {
            val c = input.read()
            if (c < 0) throw EOFException("Flux terminé")
            if (c == '\n'.code) return line.trimEnd('\r').toString()
            if (line.length >= MAX_LINE) throw IOException("Ce n'est pas un flux MJPEG")
            line.append(c.toChar())
        }
    }

    private fun readExactly(frame: JpegFrame, size: Int) {
        frame.ensure(size, MAX_FRAME)
        var read = 0
        while (read < size) {
            val n = input.read(frame.bytes, read, size - read)
            if (n < 0) throw EOFException("Flux terminé")
            read += n
        }
        frame.length = size
    }

    /** Certaines caméras n'annoncent pas la taille : on lit jusqu'au marqueur de fin JPEG (FF D9) suivi du séparateur. */
    private fun readUntilEndOfImage(frame: JpegFrame) {
        var size = 0
        while (true) {
            val c = input.read()
            if (c < 0) throw EOFException("Flux terminé")
            if (size >= MAX_FRAME) throw IOException("Image trop grande")
            frame.ensure(size + 1, MAX_FRAME)
            frame.bytes[size++] = c.toByte()
            if (size >= 2 && c == 0xD9 && frame.bytes[size - 2] == 0xFF.toByte() && separatorFollows()) break
        }
        frame.length = size
    }

    private fun separatorFollows(): Boolean {
        input.mark(4)
        val next = ByteArray(4)
        var read = 0
        while (read < next.size) {
            val n = input.read(next, read, next.size - read)
            if (n < 0) break
            read += n
        }
        input.reset()
        return read < next.size || String(next, 0, read, Charsets.ISO_8859_1).trimStart('\r', '\n').startsWith("--")
    }

    private companion object {
        const val MAX_FRAME = 8 * 1024 * 1024
        const val MAX_LINE = 1024
        const val MAX_HEADER_LINES = 40
    }
}
