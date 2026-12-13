package com.acaspro.pure.server

import android.content.res.AssetManager
import java.io.IOException

/** Reads the vendored upstream tree from app/src/main/assets/acas/. */
class AndroidAssetSource(
    private val assets: AssetManager,
    private val root: String = "acas"
) : AssetSource {
    override fun open(path: String): AssetBlob? {
        val assetPath = "$root/$path"
        return try {
            val stream = assets.open(assetPath)
            val length = try {
                val descriptor = assets.openFd(assetPath)
                val size = descriptor.length
                descriptor.close()
                size
            } catch(error: IOException) {
                // Compressed assets have no file descriptor. The server falls
                // back to HTTP chunked transfer encoding in that case.
                null
            }
            AssetBlob(stream, length)
        } catch(error: IOException) {
            null
        }
    }
}
