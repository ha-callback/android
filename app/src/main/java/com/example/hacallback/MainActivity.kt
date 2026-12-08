package com.example.hacallback

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.example.hacallback.auth.OAuthRequest
import com.example.hacallback.ui.AppTheme
import com.example.hacallback.ui.AppViewModel
import com.example.hacallback.ui.RootScreen

class MainActivity : ComponentActivity() {
    private val model: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleLink(intent)
        setContent { AppTheme { RootScreen(model) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleLink(intent)
    }

    override fun onResume() {
        super.onResume()
        // Keep the push token and device name fresh in Home Assistant.
        model.register()
    }

    /**
     * hacallback://auth-callback?... back from Home Assistant's login page, or a
     * pairing QR code scanned with the camera app: hacallback://pair?...
     */
    private fun handleLink(intent: Intent?) {
        val link = intent?.data?.toString() ?: return
        when {
            link.startsWith(OAuthRequest.CALLBACK) -> model.completeLogin(link)
            link.startsWith("hacallback://pair") -> model.pair(link)
        }
        intent.data = null // Don't handle it again when the activity is recreated.
    }
}
