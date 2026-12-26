package io.github.mak45.cadre.remote

import java.io.BufferedInputStream
import java.io.IOException
import java.io.InputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

class Request(
    val method: String,
    val path: String,
    val query: Map<String, String>,
    private val headers: Map<String, String>,
    val body: ByteArray,
) {
    fun header(name: String): String? = headers[name.lowercase()]
}

class Response(val status: Int, val type: String, val body: ByteArray, val headers: Map<String, String> = emptyMap())

/**
 * Serveur HTTP minimal pour la télécommande : quelques téléphones sur le réseau local.
 *
 * Volontairement limité : une requête par connexion, tailles et durées bornées, quatre threads au plus
 * (et aucun au repos).
 */
class HttpServer(private val handler: (Request) -> Response) {
    private var socket: ServerSocket? = null
    private var workers: ThreadPoolExecutor? = null
    private var listener: Thread? = null

    /** Port réellement utilisé, ou 0 si le serveur est arrêté. */
    val port: Int get() = socket?.localPort ?: 0

    /** Démarre sur le premier port libre à partir de [firstPort]. @throws IOException si aucun n'est libre. */
    @Synchronized
    fun start(firstPort: Int, attempts: Int = 10) {
        if (socket != null) return
        val server = bind(firstPort, attempts)
        val pool = ThreadPoolExecutor(MAX_THREADS, MAX_THREADS, 20, TimeUnit.SECONDS, ArrayBlockingQueue(16)) {
            Thread(it, "telecommande")
        }
        pool.allowCoreThreadTimeOut(true)
        socket = server
        workers = pool
        listener = Thread({ accept(server, pool) }, "telecommande-accueil").apply {
            isDaemon = true
            start()
        }
    }

    @Synchronized
    fun stop() {
        socket?.close()
        // Le port n'est vraiment libre qu'une fois ce thread sorti de accept(). Sans cette attente, une télécommande
        // éteinte puis rallumée pourrait changer de port, et le lien gardé sur le téléphone ne marcherait plus.
        listener?.join(1_000)
        workers?.shutdownNow()
        socket = null
        workers = null
        listener = null
    }

    private fun bind(firstPort: Int, attempts: Int): ServerSocket {
        for (candidate in firstPort until firstPort + attempts) {
            val server = ServerSocket()
            server.reuseAddress = true
            try {
                server.bind(InetSocketAddress(candidate))
                return server
            } catch (error: IOException) {
                server.close()
                if (candidate == firstPort + attempts - 1) throw error
            }
        }
        throw IOException("Aucun port libre")
    }

    private fun accept(server: ServerSocket, pool: ThreadPoolExecutor) {
        while (!server.isClosed) {
            val client = try {
                server.accept()
            } catch (_: IOException) {
                continue // fermé par stop(), ou connexion abandonnée
            }
            try {
                pool.execute { serve(client) }
            } catch (_: RejectedExecutionException) {
                client.close()
            }
        }
    }

    private fun serve(client: Socket) {
        try {
            client.use {
                it.soTimeout = TIMEOUT_MS
                val response = try {
                    handler(read(BufferedInputStream(it.getInputStream())))
                } catch (error: BadRequest) {
                    Response(error.status, "text/plain; charset=utf-8", error.message.orEmpty().toByteArray())
                }
                write(it, response)
            }
        } catch (_: IOException) {
            // Le téléphone a coupé la connexion : rien à faire.
        }
    }

    private fun read(input: InputStream): Request {
        var budget = MAX_HEADER_BYTES
        fun line(): String {
            val text = StringBuilder()
            while (true) {
                val c = input.read()
                if (c < 0) throw IOException("Connexion fermée")
                if (--budget < 0) throw BadRequest(431, "En-têtes trop longs")
                if (c == '\n'.code) return text.trimEnd('\r').toString()
                text.append(c.toChar())
            }
        }

        val request = line().split(' ')
        if (request.size != 3 || !request[2].startsWith("HTTP/1.")) throw BadRequest(400, "Requête invalide")
        val headers = HashMap<String, String>()
        while (true) {
            val header = line()
            if (header.isEmpty()) break
            headers[header.substringBefore(':').trim().lowercase()] = header.substringAfter(':', "").trim()
        }
        if ("transfer-encoding" in headers) throw BadRequest(411, "Taille du contenu requise")
        val length = headers["content-length"]?.let { it.toIntOrNull() ?: throw BadRequest(400, "Taille invalide") } ?: 0
        if (length !in 0..MAX_BODY_BYTES) throw BadRequest(413, "Contenu trop grand")
        val body = ByteArray(length)
        var read = 0
        while (read < length) {
            val n = input.read(body, read, length - read)
            if (n < 0) throw IOException("Connexion fermée")
            read += n
        }
        return Request(
            method = request[0],
            path = decode(request[1].substringBefore('?')),
            query = parseQuery(request[1].substringAfter('?', "")),
            headers = headers,
            body = body,
        )
    }

    private fun parseQuery(text: String): Map<String, String> =
        text.split('&').filter { it.isNotEmpty() }
            .associate { decode(it.substringBefore('=')) to decode(it.substringAfter('=', "")) }

    private fun decode(text: String): String = try {
        URLDecoder.decode(text, "UTF-8")
    } catch (_: IllegalArgumentException) {
        throw BadRequest(400, "Adresse invalide")
    }

    private fun write(client: Socket, response: Response) {
        val head = StringBuilder("HTTP/1.1 ${response.status} ${REASONS[response.status] ?: "OK"}\r\n")
        head.append("Content-Type: ${response.type}\r\n")
        head.append("Content-Length: ${response.body.size}\r\n")
        head.append("Connection: close\r\nX-Content-Type-Options: nosniff\r\n")
        response.headers.forEach { (name, value) -> head.append("$name: $value\r\n") }
        head.append("\r\n")
        client.getOutputStream().apply {
            write(head.toString().toByteArray(Charsets.ISO_8859_1))
            write(response.body)
            flush()
        }
    }

    private class BadRequest(val status: Int, message: String) : Exception(message)

    private companion object {
        const val MAX_THREADS = 4
        const val TIMEOUT_MS = 10_000
        const val MAX_HEADER_BYTES = 8 * 1024
        const val MAX_BODY_BYTES = 256 * 1024
        val REASONS = mapOf(
            200 to "OK", 400 to "Bad Request", 401 to "Unauthorized", 404 to "Not Found", 405 to "Method Not Allowed",
            411 to "Length Required", 413 to "Payload Too Large", 429 to "Too Many Requests",
            431 to "Request Header Fields Too Large", 500 to "Internal Server Error", 503 to "Service Unavailable",
        )
    }
}
