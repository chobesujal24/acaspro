package com.acaspro.pure

import android.os.Bundle
import android.webkit.CookieManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.acaspro.pure.ui.AcasApp
import com.acaspro.pure.ui.AcasPureTheme

class MainActivity : ComponentActivity() {
    private lateinit var runtime: AcasRuntime

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        runtime = AcasRuntime(this)
        runtime.start()
        setContent {
            AcasPureTheme {
                AcasApp(runtime)
            }
        }
    }

    override fun onPause() {
        CookieManager.getInstance().flush()
        super.onPause()
    }

    override fun onDestroy() {
        if(::runtime.isInitialized) runtime.destroy()
        super.onDestroy()
    }
}
