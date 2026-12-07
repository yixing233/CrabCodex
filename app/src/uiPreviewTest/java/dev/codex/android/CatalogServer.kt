package dev.codex.android

import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit

internal data class CatalogReply(val body: String, val status: Int = 200, val location: String? = null,
    val gate: CountDownLatch? = null)
internal data class CatalogRequest(val path: String, val authorization: String)

/** Local HTTP fixture exercising the actual Android client, with no external account. */
internal class CatalogServer : AutoCloseable {
    private val socket = ServerSocket(0, 10, InetAddress.getByName("127.0.0.1"))
    private val workers = Executors.newCachedThreadPool()
    val baseUrl = "http://127.0.0.1:${socket.localPort}/v1"
    val replies = ConcurrentLinkedQueue<CatalogReply>()
    val requests = ConcurrentLinkedQueue<CatalogRequest>()

    init {
        workers.execute {
            while (!socket.isClosed) {
                val connection = try { socket.accept() } catch (_: IOException) { break }
                val handler = Runnable {
                    try {
                        connection.use {
                            it.soTimeout = 5_000
                            val reader = it.getInputStream().bufferedReader()
                            val path = (reader.readLine() ?: return@use).split(' ')[1]
                            var authorization = ""
                            while (true) {
                                val line = reader.readLine() ?: return@use
                                if (line.isEmpty()) break
                                if (line.startsWith("Authorization:", true)) authorization = line.substringAfter(':').trim()
                            }
                            val reply = replies.poll() ?: CatalogReply("""{"data":[]}""")
                            requests.add(CatalogRequest(path, authorization))
                            reply.gate?.await(10, TimeUnit.SECONDS)
                            val body = reply.body.toByteArray()
                            val redirect = reply.location?.let { target -> "Location: $target\r\n" }.orEmpty()
                            it.getOutputStream().apply {
                                write("HTTP/1.1 ${reply.status} Fixture\r\nContent-Type: application/json\r\nContent-Length: ${body.size}\r\n${redirect}Connection: close\r\n\r\n".toByteArray())
                                write(body)
                                flush()
                            }
                        }
                    } catch (_: IOException) { /* A cancelled request closes its socket. */ }
                    catch (_: InterruptedException) { Thread.currentThread().interrupt() }
                }
                try { workers.execute(handler) }
                catch (e: RejectedExecutionException) {
                    connection.close()
                    if (!workers.isShutdown) throw e
                    break
                }
            }
        }
    }

    override fun close() { socket.close(); workers.shutdownNow() }
}
