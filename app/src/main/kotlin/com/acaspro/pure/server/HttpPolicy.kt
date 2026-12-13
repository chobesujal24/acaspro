package com.acaspro.pure.server

/** Cross-origin isolation + MIME policy for the bundled A.C.A.S web app. */
object HttpPolicy {
    const val COOP = "Cross-Origin-Opener-Policy"
    const val COEP = "Cross-Origin-Embedder-Policy"
    const val CORP = "Cross-Origin-Resource-Policy"

    const val COOP_VALUE = "same-origin"
    const val COEP_VALUE = "require-corp"
    const val CORP_VALUE = "same-origin"

    private val MIME_TYPES = mapOf(
        "wasm" to "application/wasm",
        "js" to "application/javascript",
        "mjs" to "application/javascript",
        "cjs" to "application/javascript",
        "html" to "text/html; charset=utf-8",
        "htm" to "text/html; charset=utf-8",
        "css" to "text/css; charset=utf-8",
        "json" to "application/json; charset=utf-8",
        "map" to "application/json; charset=utf-8",
        "svg" to "image/svg+xml",
        "png" to "image/png",
        "jpg" to "image/jpeg",
        "jpeg" to "image/jpeg",
        "gif" to "image/gif",
        "webp" to "image/webp",
        "ico" to "image/x-icon",
        "woff" to "font/woff",
        "woff2" to "font/woff2",
        "ttf" to "font/ttf",
        "otf" to "font/otf",
        "wav" to "audio/wav",
        "mp3" to "audio/mpeg",
        "ogg" to "audio/ogg",
        "txt" to "text/plain; charset=utf-8",
        "md" to "text/markdown; charset=utf-8",
        "xml" to "application/xml; charset=utf-8",
        "pdf" to "application/pdf"
    )

    private val BINARY_TYPES = setOf(
        "onnx", "pb", "bin", "gguf", "pbin", "nnue", "data", "ort", "tflite", "wasm"
    )

    fun mimeTypeFor(path: String): String {
        val clean = path.substringBefore('?').substringBefore('#')
        val name = clean.substringAfterLast('/')
        val extension = name.substringAfterLast('.', "").lowercase()
        MIME_TYPES[extension]?.let { return it }
        if(extension in BINARY_TYPES || extension.isEmpty()) return "application/octet-stream"
        return "application/octet-stream"
    }

    /** Headers applied to EVERY response, including errors. */
    fun isolationHeaders(): LinkedHashMap<String, String> = linkedMapOf(
        COOP to COOP_VALUE,
        COEP to COEP_VALUE,
        CORP to CORP_VALUE,
        "X-Content-Type-Options" to "nosniff",
        "Referrer-Policy" to "same-origin",
        "X-Frame-Options" to "SAMEORIGIN"
    )

    fun responseHeaders(
        contentType: String,
        contentLength: Long?,
        path: String,
        extra: Map<String, String> = emptyMap()
    ): LinkedHashMap<String, String> {
        val headers = isolationHeaders()
        headers["Content-Type"] = contentType
        headers["Cache-Control"] = if(contentType.startsWith("text/html")) "no-cache" else "public, max-age=3600"
        if(contentLength != null) {
            headers["Content-Length"] = contentLength.toString()
        } else {
            headers["Transfer-Encoding"] = "chunked"
        }
        if(path.endsWith("coi-serviceworker.js")) headers["Service-Worker-Allowed"] = "/"
        headers["Connection"] = "close"
        headers.putAll(extra)
        return headers
    }
}
