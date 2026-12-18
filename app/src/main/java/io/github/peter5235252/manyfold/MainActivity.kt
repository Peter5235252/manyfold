package io.github.peter5235252.manyfold

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import io.github.peter5235252.manyfold.ui.ChatViewModel
import io.github.peter5235252.manyfold.ui.ManyfoldApp
import io.github.peter5235252.manyfold.ui.theme.ManyfoldTheme

class MainActivity : ComponentActivity() {

    private val viewModel: ChatViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            ManyfoldTheme {
                ManyfoldApp(viewModel)
            }
        }
        handlePairIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handlePairIntent(intent)
    }

    /**
     * Accepts the same URI encoded in the desktop QR code, so a phone camera
     * app that opens links can also start pairing without the in-app scanner.
     */
    private fun handlePairIntent(intent: Intent?) {
        val data = intent?.dataString ?: return
        if (data.startsWith("manyfold://pair", ignoreCase = true)) {
            intent.data = null
            viewModel.pairDesktopFromQr(data)
        }
    }
}
