package com.acaspro.pure.injection

import android.content.res.AssetManager

class AndroidAssetReader(private val assets: AssetManager) : AcasAssetReader {
    override fun readText(path: String): String =
        assets.open(path).bufferedReader(Charsets.UTF_8).use { it.readText() }
}
