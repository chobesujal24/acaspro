package com.acaspro.pure.server

import java.io.BufferedOutputStream
import java.io.BufferedReader
import java.io.Closeable
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Minimal loopback-only HTTP/1.1 server for the vendored A.C.A.S web app.
 *
 * It sets COOP/COEP/CORP on every response so the upstream multi-threaded WASM
 * engines get SharedArrayBuffer natively in Android WebView, and serves .wasm
 * with application/wasm for WebAssembly.instantiateStreaming().
 */
class AcasAssetServer(
    private val assetSource: AssetSource,
    private val indexFile: String = "app/index.html"
) : Closeable {
    private val serverSocket = ServerSocket(0, 64, InetAddress.getByName("127.0.0.1"))
    private val executor = Executors.newCachedThreadPool { runnable ->
        Thread(runnable, "acas-asset-server").apply { isDaemon = true }
    }
    private val running = AtomicBoolean(false)
    private val acceptThread = Thread({ acceptLoop() }, "acas-asset-server-accept")

    val port: Int get() = serverSocket.localPort
    val origin: String get() = "http://127.0.0.1:$port"

    fun start(): AcasAssetServer {
        if(running.compareAndSet(false, true)) {
            acceptThread.isDaemon = true
            acceptThread.start()
        }
        return this
    }

    fun urlFor(path: String): String = "$origin/acas/${path.trimStart('/')}"

    private fun acceptLoop() {
        while(running.get()) {
            try {
                val socket = serverSocket.accept()
                socket.soTimeout = 30_000
                executor.execute { handle(socket) }
            } catch(error: Exception) {
                if(running.get()) continue
                break
            }
        }
    }

    private fun handle(socket: Socket) {
        socket.use { connection ->
            try {
                if(!connection.inetAddress.isLoopbackAddress) {
                    writeResponse(connection, "403 Forbidden", textResponse("Forbidden"), null, false)
                    return
                }
                val reader = BufferedReader(
                    InputStreamReader(connection.getInputStream(), StandardCharsets.ISO_8859_1)
                )
                val requestLine = reader.readLine() ?: return
                val requestParts = requestLine.split(' ')
                if(requestParts.size < 3) {
                    writeResponse(connection, "400 Bad Request", textResponse("Bad Request"), null, false)
                    return
                }
                val method = requestParts[0].uppercase()
                val rawPath = requestParts[1]

                val headers = HashMap<String, String>()
                while(true) {
                    val line = reader.readLine() ?: break
                    if(line.isEmpty()) break
                    val separator = line.indexOf(':')
                    if(separator > 0) {
                        headers[line.substring(0, separator).trim().lowercase()] =
                            line.substring(separator + 1).trim()
                    }
                }

                if(method != "GET" && method != "HEAD") {
                    writeResponse(
                        connection, "405 Method Not Allowed",
                        textResponse("Method Not Allowed", mapOf("Allow" to "GET, HEAD")), null, false
                    )
                    return
                }
                if(!isAllowedHost(headers["host"])) {
                    writeResponse(connection, "403 Forbidden", textResponse("Invalid Host"), null, false)
                    return
                }
                val assetPath = resolveAssetPath(rawPath)
                if(assetPath == null) {
                    writeResponse(connection, "400 Bad Request", textResponse("Invalid path"), null, false)
                    return
                }

                var blob = assetSource.open(assetPath)
                if(blob == null && !assetPath.endsWith("index.html")) {
                    blob = assetSource.open(assetPath.trimEnd('/') + "/index.html")
                }
                if(blob == null) {
                    writeResponse(connection, "404 Not Found", textResponse("Not Found: $assetPath"), null, false)
                    return
                }

                blob.use { asset ->
                    val contentType = HttpPolicy.mimeTypeFor(assetPath)
                    val responseHeaders = HttpPolicy.responseHeaders(contentType, asset.length, assetPath)
                    writeResponse(connection, "200 OK", responseHeaders, asset, method == "HEAD")
                }
            } catch(error: Exception) {
                try {
                    writeResponse(connection, "500 Internal Server Error", textResponse("Server error"), null, false)
                } catch(ignored: Exception) {
                    // The peer disconnected while we were reporting the failure.
                }
            }
            Unit
        }
    }

    private fun isAllowedHost(hostHeader: String?): Boolean {
        if(hostHeader == null) return false
        val host = hostHeader.trim().lowercase()
        val name = if(host.startsWith("[")) host.substringBefore(']') + "]" else host.substringBefore(':')
        val portPart = if(host.startsWith("[")) host.substringAfter(']').trimStart(':') else host.substringAfter(':', "")
        val allowedName = name == "127.0.0.1" || name == "localhost"
        val allowedPort = portPart.isEmpty() || portPart == port.toString()
        return allowedName && allowedPort
    }

    private fun resolveAssetPath(rawPath: String): String? {
        val pathOnly = rawPath.substringBefore('?').substringBefore('#')
        if(!pathOnly.startsWith("/") || pathOnly.startsWith("//")) return null
        val decoded = try {
            URLDecoder.decode(pathOnly.replace("+", "%2B"), "UTF-8")
        } catch(error: Exception) {
            return null
        }
        if(decoded.contains('\\') || decoded.contains('\u0000') || decoded.contains('\r') || decoded.contains('\n')) return null
        if(decoded.split('/').any { it == ".." }) return null

        var relative = decoded.trimStart('/')
        if(relative.startsWith("acas/")) relative = relative.removePrefix("acas/")
        if(relative.isEmpty()) relative = indexFile
        if(relative.endsWith("/")) relative += "index.html"
        if(relative.contains("..")) return null
        return relative
    }

    private fun textResponse(
        body: String,
        extra: Map<String, String> = emptyMap()
    ): Map<String, String> {
        val bytes = body.toByteArray(StandardCharsets.UTF_8)
        val headers = HttpPolicy.responseHeaders("text/plain; charset=utf-8", bytes.size.toLong(), "error", extra)
        return headers + ("__body" to body)
    }

    private fun writeResponse(
        connection: Socket,
        status: String,
        headers: Map<String, String>,
        asset: AssetBlob?,
        headOnly: Boolean
    ) {
        val output = BufferedOutputStream(connection.getOutputStream())
        output.write("HTTP/1.1 $status\r\n".toByteArray(StandardCharsets.ISO_8859_1))
        for((name, value) in headers) {
            if(name.startsWith("__")) continue
            output.write("$name: $value\r\n".toByteArray(StandardCharsets.ISO_8859_1))
        }
        output.write("\r\n".toByteArray(StandardCharsets.ISO_8859_1))

        if(!headOnly) {
            val inlineBody = headers["__body"]
            when {
                asset != null && headers.containsKey("Transfer-Encoding") -> writeChunked(output, asset.stream)
                asset != null -> copy(output, asset.stream)
                inlineBody != null -> output.write(inlineBody.toByteArray(StandardCharsets.UTF_8))
            }
        }
        output.flush()
    }

    private fun copy(output: OutputStream, input: java.io.InputStream) {
        val buffer = ByteArray(64 * 1024)
        while(true) {
            val read = input.read(buffer)
            if(read < 0) break
            output.write(buffer, 0, read)
        }
    }

    private fun writeChunked(output: OutputStream, input: java.io.InputStream) {
        val buffer = ByteArray(64 * 1024)
        while(true) {
            val read = input.read(buffer)
            if(read < 0) break
            output.write((read.toString(16) + "\r\n").toByteArray(StandardCharsets.ISO_8859_1))
            output.write(buffer, 0, read)
            output.write("\r\n".toByteArray(StandardCharsets.ISO_8859_1))
        }
        output.write("0\r\n\r\n".toByteArray(StandardCharsets.ISO_8859_1))
    }

    override fun close() {
        try {
            serverSocket.close()
        } catch(ignored: Exception) {
            // Already closed.
        }
        if(!running.compareAndSet(true, false)) return
        executor.shutdownNow()
        try {
            acceptThread.join(1_000)
        } catch(ignored: InterruptedException) {
            Thread.currentThread().interrupt()
        }
    }
}
