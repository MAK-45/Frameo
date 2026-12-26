package io.github.mak45.cadre.stream

/**
 * Passe les images du thread réseau au thread d'affichage, en ne gardant que la plus récente.
 *
 * Si le cadre est plus lent que le flux, les images en trop sont sautées au lieu de s'accumuler en retard.
 * Trois tampons tournent : un en cours de lecture, un en attente, un en cours d'affichage.
 */
class LatestFrame {
    @Suppress("PLATFORM_CLASS_MAPPED_TO_KOTLIN") // seul Object donne accès à wait et notify
    private val lock = Object()
    private var waiting = JpegFrame()
    private var shown = JpegFrame()
    private var fresh = false
    private var again = false
    private var closed = false

    /** Tampon à remplir. À n'utiliser que depuis le thread réseau. */
    var writable = JpegFrame()
        private set

    /** Rend disponible l'image qui vient d'être écrite dans [writable]. */
    fun publish() = synchronized(lock) {
        val previous = waiting
        waiting = writable
        writable = previous
        fresh = true
        lock.notifyAll()
    }

    /** Attend une nouvelle image. Elle reste valable jusqu'au prochain appel. Renvoie null après [close]. */
    fun take(): JpegFrame? = synchronized(lock) {
        while (!fresh && !again && !closed) lock.wait()
        if (closed) return null
        if (fresh) {
            val previous = shown
            shown = waiting
            waiting = previous
        }
        fresh = false
        again = false
        shown
    }

    /** Fait ressortir la dernière image de [take], s'il y en a déjà eu une. */
    fun repeat() = synchronized(lock) {
        again = shown.length > 0
        lock.notifyAll()
    }

    fun close() = synchronized(lock) {
        closed = true
        lock.notifyAll()
    }
}
