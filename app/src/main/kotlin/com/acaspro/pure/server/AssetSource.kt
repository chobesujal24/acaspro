package com.acaspro.pure.server

import java.io.ByteArrayInputStream
import java.io.Closeable
import java.io.InputStream

/** A single asset. [length] is null when the source cannot determine it. */
class AssetBlob(val stream: InputStream, val length: Long?) : Closeable {
    override fun close() {
        stream.close()
    }
}

/** Abstraction over Android's AssetManager so the server is JVM-testable. */
interface AssetSource {
    /** [path] is relative to the bundled A.C.A.S web root, e.g. "app/index.html". */
    fun open(path: String): AssetBlob?
}

class InMemoryAssetSource(private val files: Map<String, ByteArray>) : AssetSource {
    override fun open(path: String): AssetBlob? {
        val bytes = files[path] ?: return null
        return AssetBlob(ByteArrayInputStream(bytes), bytes.size.toLong())
    }
}
