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
    model.setup == SetupKind.LOCAL_SERVER ->
        "Set your local server URL in Settings to use ${model.displayName}."
    else -> "Add your ${ModelCatalog.provider(model.provider).keyLabel} in Settings to use ${model.displayName}."
}
