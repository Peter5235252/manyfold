package io.github.peter5235252.manyfold.ui

import io.github.peter5235252.manyfold.data.ModelCatalog
import io.github.peter5235252.manyfold.data.ModelSpec
import io.github.peter5235252.manyfold.data.SetupKind

fun ChatUiState.isModelReady(model: ModelSpec = selectedModel): Boolean = when (model.setup) {
    SetupKind.NONE -> true
    SetupKind.LOCAL_SERVER -> localBaseUrl.isNotBlank()
    SetupKind.CLOUD_KEY -> model.provider in configuredProviders
}

fun ChatUiState.setupHint(model: ModelSpec = selectedModel): String? = when {
    isModelReady(model) -> null
    model.setup == SetupKind.LOCAL_SERVER -> "Set a local server in Settings."
    else -> {
        val name = ModelCatalog.provider(model.provider).name
        val first = name.firstOrNull()?.lowercaseChar()
        val article = if (first != null && first in "aeiou") "an" else "a"
        "Add $article $name key in Settings."
    }
}
