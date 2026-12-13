package com.acaspro.pure.server

import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.BufferedReader
import java.io.ByteArrayInputStream
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.Socket
import java.net.URL
import java.nio.charset.StandardCharsets

class AcasAssetServerTest {

    private data class Response(
        val status: Int,
        val headers: Map<String, List<String>>,
        val body: ByteArray
    ) {
        fun header(name: String): String? =
            headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value?.firstOrNull()
    }

    private lateinit var server: AcasAssetServer

    private val files = mapOf(
        "app/index.html" to "<!doctype html><title>A.C.A.S</title>".toByteArray(),
        "app/assets/engines/stockfish-19.wasm" to byteArrayOf(0, 97, 115, 109, 1, 0, 0, 0),
        "app/assets/js/engine.js" to "console.log('engine');".toByteArray(),
        "app/assets/js/engine.mjs" to "export const x = 1;".toByteArray(),
        "app/assets/json/config.json" to "{\"ok\":true}".toByteArray(),
        "app/assets/css/gui.css" to "body{color:red}".toByteArray(),
        "app/assets/nets/model.onnx" to byteArrayOf(8, 1, 2, 3)
    )

    @Before
    fun setUp() {
        server = AcasAssetServer(InMemoryAssetSource(files)).start()
    }

    @After
    fun tearDown() {
        server.close()
    }

    private fun get(path: String, method: String = "GET"): Response {
        val connection = URL("http://127.0.0.1:${server.port}$path").openConnection() as HttpURLConnection
        connection.requestMethod = method
        connection.connectTimeout = 5_000
        connection.readTimeout = 5_000
        val status = connection.responseCode
        val headers: Map<String, List<String>> = connection.headerFields
            .mapNotNull { (key, value) -> key?.let { it to value } }
            .toMap()
        val body = if(method == "HEAD") {
            ByteArray(0)
        } else {
            val stream = if(status < 400) connection.inputStream else connection.errorStream
            stream?.readBytes() ?: ByteArray(0)
        }
        connection.disconnect()
        return Response(status, headers, body)
    }

    private fun raw(request: String): String = Socket("127.0.0.1", server.port).use { socket ->
        socket.soTimeout = 5_000
        socket.getOutputStream().write(request.toByteArray(StandardCharsets.ISO_8859_1))
        socket.getOutputStream().flush()
        BufferedReader(InputStreamReader(socket.getInputStream(), StandardCharsets.ISO_8859_1)).use { it.readLine() }
    }

    private fun assertIsolationHeaders(response: Response) {
        assertEquals(HttpPolicy.COOP_VALUE, response.header(HttpPolicy.COOP))
        assertEquals(HttpPolicy.COEP_VALUE, response.header(HttpPolicy.COEP))
        assertEquals(HttpPolicy.CORP_VALUE, response.header(HttpPolicy.CORP))
        assertEquals("nosniff", response.header("X-Content-Type-Options"))
    }

    @Test
    fun `document responses are cross-origin isolated`() {
        val response = get("/acas/app/index.html")
        assertEquals(200, response.status)
        assertIsolationHeaders(response)
        assertEquals("text/html; charset=utf-8", response.header("Content-Type"))
        assertTrue(String(response.body).contains("A.C.A.S"))
        assertEquals("no-cache", response.header("Cache-Control"))
    }

    @Test
    fun `wasm and javascript have correct MIME types`() {
        assertEquals("application/wasm", get("/acas/app/assets/engines/stockfish-19.wasm").header("Content-Type"))
        assertEquals("application/javascript", get("/acas/app/assets/js/engine.js").header("Content-Type"))
        assertEquals("application/javascript", get("/acas/app/assets/js/engine.mjs").header("Content-Type"))
        assertEquals("application/json; charset=utf-8", get("/acas/app/assets/json/config.json").header("Content-Type"))
        assertEquals("text/css; charset=utf-8", get("/acas/app/assets/css/gui.css").header("Content-Type"))
        assertEquals("application/octet-stream", get("/acas/app/assets/nets/model.onnx").header("Content-Type"))
    }

    @Test
    fun `every response including 404 carries COOP COEP and CORP`() {
        assertIsolationHeaders(get("/acas/app/index.html"))
        val missing = get("/acas/app/missing.js")
        assertEquals(404, missing.status)
        assertIsolationHeaders(missing)
    }

    @Test
    fun `root and directory paths serve the bundled index`() {
        val root = get("/")
        val directory = get("/acas/app/")
        assertEquals(200, root.status)
        assertEquals(200, directory.status)
        assertArrayEquals(files["app/index.html"], root.body)
        assertArrayEquals(files["app/index.html"], directory.body)
    }

    @Test
    fun `encoded path traversal is rejected`() {
        assertEquals(
            "HTTP/1.1 400 Bad Request",
            raw("GET /acas/%2e%2e/%2e%2e/etc/passwd HTTP/1.1\r\nHost: 127.0.0.1:${server.port}\r\nConnection: close\r\n\r\n")
        )
        assertEquals(
            "HTTP/1.1 400 Bad Request",
            raw("GET /acas/..\\\\..\\\\secret HTTP/1.1\r\nHost: 127.0.0.1:${server.port}\r\nConnection: close\r\n\r\n")
        )
    }

    @Test
    fun `unknown Host header is rejected to stop DNS rebinding`() {
        assertEquals(
            "HTTP/1.1 403 Forbidden",
            raw("GET /acas/app/index.html HTTP/1.1\r\nHost: evil.example\r\nConnection: close\r\n\r\n")
        )
    }

    @Test
    fun `unsupported methods are rejected`() {
        assertEquals(
            "HTTP/1.1 405 Method Not Allowed",
            raw("POST /acas/app/index.html HTTP/1.1\r\nHost: 127.0.0.1:${server.port}\r\nContent-Length: 0\r\n\r\n")
        )
    }

    @Test
    fun `HEAD keeps headers but sends no body`() {
        val head = get("/acas/app/index.html", "HEAD")
        assertEquals(200, head.status)
        assertEquals(0, head.body.size)
        assertTrue(head.header("Content-Length")!!.toLong() > 0)
        assertIsolationHeaders(head)
    }

    @Test
    fun `unknown content length uses chunked transfer encoding`() {
        val bytes = "streamed engine payload".toByteArray()
        val streamingSource = object : AssetSource {
            override fun open(path: String): AssetBlob? =
                if(path == "app/stream.bin") AssetBlob(ByteArrayInputStream(bytes), null) else null
        }
        AcasAssetServer(streamingSource).start().use { streamingServer ->
            val connection = URL("http://127.0.0.1:${streamingServer.port}/acas/app/stream.bin")
                .openConnection() as HttpURLConnection
            connection.connectTimeout = 5_000
            connection.readTimeout = 5_000
            assertEquals(200, connection.responseCode)
            assertEquals("chunked", connection.getHeaderField("Transfer-Encoding"))
            assertArrayEquals(bytes, connection.inputStream.readBytes())
            connection.disconnect()
        }
    }

    @Test
    fun `mime mapping is stable for engine extensions`() {
        assertEquals("application/wasm", HttpPolicy.mimeTypeFor("engines/a.wasm"))
        assertEquals("application/javascript", HttpPolicy.mimeTypeFor("engines/a.js?v=3"))
        assertEquals("application/octet-stream", HttpPolicy.mimeTypeFor("nets/a.onnx"))
        assertEquals("application/octet-stream", HttpPolicy.mimeTypeFor("nets/a.pb"))
    }
}
