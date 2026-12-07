package dev.codex.android

import org.json.JSONObject
import java.io.BufferedInputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.Executors

internal class BrowserFixture : AutoCloseable {
    private val server = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
    private val workers = Executors.newCachedThreadPool()
    val url = "http://127.0.0.1:${server.localPort}"
    var respondModel: ((JSONObject) -> String)? = null
    init {
        workers.execute {
            while (!server.isClosed) {
                val socket = try { server.accept() } catch (_: Exception) { break }
                workers.execute {
                    socket.use {
                        try {
                            it.soTimeout = 15000
                            val input = BufferedInputStream(it.getInputStream())
                            fun line(): String {
                                val bytes = ArrayList<Byte>()
                                while (true) {
                                    val value = input.read(); if (value < 0) return ""
                                    if (value == 10) return bytes.toByteArray().toString(Charsets.UTF_8).trimEnd('\r')
                                    bytes.add(value.toByte())
                                }
                            }
                            val path = line().split(' ').getOrNull(1).orEmpty()
                            val headers = mutableMapOf<String, String>()
                            while (true) { val header = line(); if (header.isEmpty()) break; headers[header.substringBefore(':').lowercase()] = header.substringAfter(':').trim() }
                            val request = ByteArray(headers["content-length"]?.toIntOrNull() ?: 0)
                            var offset = 0
                            while (offset < request.size) { val count = input.read(request, offset, request.size - offset); if (count < 0) break; offset += count }
                            val body: String
                            val type: String
                            if (path == "/v1/responses") {
                                body = checkNotNull(respondModel)(JSONObject(request.toString(Charsets.UTF_8))); type = "text/event-stream"
                            } else {
                                type = "text/html; charset=utf-8"
                                body = when (path.substringBefore('?')) {
                                    "/second" -> "<html><head><title>Second page</title></head><body><h1>Second page</h1><p>${if (headers["cookie"].orEmpty().contains("browser-fixture=signed")) "Cookie retained" else "No cookie"}</p><a href='/'>Back to fixture</a></body></html>"
                                    "/frame" -> "<html><body><button onclick=\"this.textContent='Frame clicked'\">Frame action</button></body></html>"
                                    else -> """<!doctype html><html><head><meta name="viewport" content="width=device-width,initial-scale=1"><title>Browser fixture</title>
                                        <style>body{margin:0;font:16px sans-serif;background:#f8fafb;color:#202426}header{background:#315c65;color:white;padding:20px}main{padding:16px}input,button,select{font:inherit;margin:8px 0;padding:8px}iframe{width:100%;height:80px}</style></head><body>
                                        <header>Browser fixture · 网页操作</header><main><label>Name <input id="name" placeholder="Name"></label>
                                        <button id="hello" onclick="document.getElementById('result').textContent=(event.isTrusted?'Hello ':'Untrusted ')+document.getElementById('name').value">Greet</button><p id="result">Ready</p>
                                        <label>Password <input type="password" value="password-fixture-secret"></label>
                                        <label><input type="checkbox" id="agree">Agree</label><select aria-label="Language"><option value="en">English</option><option value="zh">中文</option></select>
                                        <button id="replace" onclick="document.getElementById('dynamic').outerHTML='<button id=dynamic>New action</button>'">Replace action</button><button id="dynamic">Old action</button>
                                        <form onsubmit="event.preventDefault();document.getElementById('result').textContent='Form submitted'"><input aria-label="Submit value"><button type="submit">Submit</button></form>
                                        <a href="/second">Next page</a><iframe src="/frame" title="Same origin"></iframe><iframe src="http://localhost:${server.localPort}/frame" title="Other origin"></iframe>
                                        <div id="shadow-host"></div><script>
                                        const outer=document.getElementById('shadow-host').attachShadow({mode:'open'});
                                        outer.innerHTML='<div id="nested"></div>';
                                        const inner=outer.getElementById('nested').attachShadow({mode:'open'});
                                        inner.innerHTML='<input aria-label="Shadow name"><button>Shadow greet</button><p>Shadow ready</p>';
                                        inner.querySelector('button').onclick=event=>inner.querySelector('p').textContent=(event.isTrusted?'Shadow hello ':'Untrusted ')+inner.querySelector('input').value;
                                        </script>
                                        <div style="height:1200px"></div><p>Bottom of fixture</p></main></body></html>""".trimIndent()
                                }
                            }
                            val bytes = body.toByteArray(Charsets.UTF_8)
                            it.getOutputStream().apply {
                                write("HTTP/1.1 200 Fixture\r\nContent-Type: $type\r\nContent-Length: ${bytes.size}\r\nSet-Cookie: browser-fixture=signed; Path=/; Max-Age=3600\r\nConnection: close\r\n\r\n".toByteArray())
                                write(bytes); flush()
                            }
                        } catch (_: Exception) { }
                    }
                }
            }
        }
    }
    override fun close() { server.close(); workers.shutdownNow() }
}
