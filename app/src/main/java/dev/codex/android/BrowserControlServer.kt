package dev.codex.android

import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

internal class BrowserControlServer(private val browser: BrowserSession, private val token: String,
    requestedPort: Int = 43128) : AutoCloseable {
    private val server = ServerSocket(requestedPort, 16, InetAddress.getByName("127.0.0.1"))
    private val workers = ThreadPoolExecutor(2, 4, 30, TimeUnit.SECONDS, ArrayBlockingQueue(16))
    val port get() = server.localPort
    init { require(token.matches(Regex("[a-f0-9]{64}"))) }

    fun start() {
        while (!server.isClosed) {
            val socket = try { server.accept() } catch (_: IOException) { break }
            try { workers.execute { handle(socket) } } catch (_: Exception) { socket.close() }
        }
    }
    private fun handle(socket: Socket) {
        socket.use {
            try {
                socket.soTimeout = 20000
                val input = BufferedInputStream(socket.getInputStream())
                fun line(): String {
                    val bytes = ArrayList<Byte>()
                    while (true) {
                        val value = input.read()
                        require(value >= 0 && bytes.size < 8192) { "Invalid HTTP request" }
                        if (value == 10) return bytes.toByteArray().toString(Charsets.US_ASCII).trimEnd('\r')
                        bytes.add(value.toByte())
                    }
                }
                val request = line().split(' ')
                require(request.size == 3) { "Invalid HTTP request" }
                val headers = mutableMapOf<String, String>()
                var headerCount = 0
                while (true) {
                    val header = line()
                    if (header.isEmpty()) break
                    require(++headerCount <= 64) { "Too many HTTP headers" }
                    val key = header.substringBefore(':').lowercase()
                    require(header.contains(':') && key !in headers) { "Invalid HTTP headers" }
                    headers[key] = header.substringAfter(':').trim()
                }
                val supplied = headers["authorization"].orEmpty().toByteArray()
                val expected = "Bearer $token".toByteArray()
                if ("origin" in headers || headers["host"] != "127.0.0.1:$port" || !MessageDigest.isEqual(supplied, expected)) {
                    send(socket, 401, json("error" to "Browser authentication required")); return
                }
                if (request[0] == "GET" && request[1] == "/health") { send(socket, 200, json("ready" to true)); return }
                if (request[0] != "POST" || request[1] != "/command") { send(socket, 404, json("error" to "Unknown browser endpoint")); return }
                val length = headers["content-length"]?.toIntOrNull() ?: 0
                require(length in 1..524288 && "transfer-encoding" !in headers) { "Invalid browser request size" }
                val bytes = ByteArray(length)
                var offset = 0
                while (offset < bytes.size) {
                    val count = input.read(bytes, offset, bytes.size - offset)
                    require(count > 0) { "Incomplete browser request" }; offset += count
                }
                val args = JSONObject(bytes.toString(Charsets.UTF_8))
                val result = runBlocking { withTimeout(18000) { browser.execute(args) } }
                send(socket, 200, result)
            } catch (error: Exception) {
                try { send(socket, 400, json("error" to (error.message ?: "Browser operation failed").take(500))) } catch (_: IOException) { }
            }
        }
    }
    private fun send(socket: Socket, status: Int, body: JSONObject) {
        val bytes = body.toString().toByteArray(Charsets.UTF_8)
        socket.getOutputStream().apply {
            write("HTTP/1.1 $status Browser\r\nContent-Type: application/json; charset=utf-8\r\nContent-Length: ${bytes.size}\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n".toByteArray())
            write(bytes); flush()
        }
    }
    override fun close() { server.close(); workers.shutdownNow() }
}
