package io.github.peter5235252.manyfold

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.peter5235252.manyfold.ui.ChatViewModel
import io.github.peter5235252.manyfold.ui.ManyfoldApp
import io.github.peter5235252.manyfold.ui.theme.ManyfoldTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            ManyfoldTheme {
                val viewModel: ChatViewModel = viewModel()
                ManyfoldApp(viewModel)
            }
        }
    }
}
