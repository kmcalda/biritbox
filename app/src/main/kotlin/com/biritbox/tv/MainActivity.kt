package com.biritbox.tv

import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.biritbox.tv.ui.BiritBoxTheme
import com.biritbox.tv.ui.HostScreen

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)

        val runtime = (application as BiritBoxApp).runtime
        applyPublicBaseUrlOverride(intent, runtime)
        applyUpdateManifestUrlOverride(intent, runtime)
        setContent {
            BiritBoxTheme {
                HostScreen(runtime)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        applyPublicBaseUrlOverride(intent, (application as BiritBoxApp).runtime)
        applyUpdateManifestUrlOverride(intent, (application as BiritBoxApp).runtime)
    }

    override fun onResume() {
        super.onResume()
        (application as BiritBoxApp).runtime.checkUpdatesOnForeground()
    }

    private fun applyPublicBaseUrlOverride(intent: Intent?, runtime: KaraokeRuntime) {
        val value = intent?.getStringExtra(EXTRA_PUBLIC_BASE_URL) ?: return
        runtime.setPublicBaseUrlOverride(value)
    }

    private fun applyUpdateManifestUrlOverride(intent: Intent?, runtime: KaraokeRuntime) {
        val value = intent?.getStringExtra(EXTRA_UPDATE_MANIFEST_URL) ?: return
        runtime.setUpdateManifestUrlOverride(value)
    }

    private companion object {
        const val EXTRA_PUBLIC_BASE_URL = "publicBaseUrl"
        const val EXTRA_UPDATE_MANIFEST_URL = "updateManifestUrl"
    }
}
