package io.github.peter5235252.manyfold

import android.content.Intent
import android.net.Uri
import android.os.Build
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
        handleSendIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handlePairIntent(intent)
        handleSendIntent(intent)
    }

    /** Receives files shared into Manyfold from other apps without storage permissions. */
    private fun handleSendIntent(intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_SEND && action != Intent.ACTION_SEND_MULTIPLE) return
        val uris = ArrayList<Uri>()
        if (action == Intent.ACTION_SEND_MULTIPLE) {
            val list = if (Build.VERSION.SDK_INT >= 33) {
                intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)
            }
            list?.let(uris::addAll)
        } else {
            val single = if (Build.VERSION.SDK_INT >= 33) {
                intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
            }
            single?.let(uris::add)
        }
        intent.clipData?.let { clip ->
            for (i in 0 until clip.itemCount) {
                clip.getItemAt(i).uri?.let { uri ->
                    if (uris.none { it == uri }) uris.add(uri)
                }
            }
        }
        if (uris.isNotEmpty()) {
            intent.action = null
            viewModel.addAttachments(uris)
        }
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
