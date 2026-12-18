package io.github.peter5235252.manyfold.ui

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Snapshot-state holder for the reply currently being streamed.
 *
 * Keeping deltas out of [ChatUiState] is the main low-end performance trick:
 * a token update invalidates only the small streaming text composable. The top
 * bar, composer, LazyColumn contents and conversation list are not recomposed
 * or copied until the reply finishes.
 */
@Stable
class StreamingTextState {
    var content by mutableStateOf("")
    var reasoning by mutableStateOf("")

    fun reset() {
        content = ""
        reasoning = ""
    }
}
