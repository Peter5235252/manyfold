package io.github.peter5235252.manyfold.ui

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.peter5235252.manyfold.ui.chat.ChatScreen
import io.github.peter5235252.manyfold.ui.chat.HistorySheet
import io.github.peter5235252.manyfold.ui.chat.ModelPickerSheet
import io.github.peter5235252.manyfold.ui.settings.SettingsScreen

@Composable
fun ManyfoldApp(viewModel: ChatViewModel) {
    val state by viewModel.ui.collectAsStateWithLifecycle()

    BackHandler(enabled = state.screen == Screen.SETTINGS) {
        viewModel.closeSettings()
    }

    when (state.screen) {
        Screen.CHAT -> ChatScreen(
            state = state,
            streamingText = viewModel.streamingText,
            onComposerChange = viewModel::onComposerChange,
            onSend = viewModel::onSend,
            onStop = viewModel::onStop,
            onShowModelPicker = viewModel::onShowModelPicker,
            onShowHistory = viewModel::onShowHistory,
            onOpenSettings = viewModel::openSettings,
            onNewChat = viewModel::onNewChat,
            onDismissBanner = viewModel::dismissBanner,
        )

        Screen.SETTINGS -> SettingsScreen(
            state = state,
            onBack = viewModel::closeSettings,
            onSaveKey = viewModel::saveKey,
            onClearKey = viewModel::clearKey,
            onSaveLocal = viewModel::saveLocalSettings,
            onClearLocal = viewModel::clearLocalServer,
        )
    }

    if (state.showModelPicker) {
        ModelPickerSheet(
            state = state,
            onDismiss = { viewModel.onShowModelPicker(false) },
            onSelectModel = viewModel::onSelectModel,
        )
    }
    if (state.showHistory) {
        HistorySheet(
            state = state,
            onDismiss = { viewModel.onShowHistory(false) },
            onOpen = viewModel::onOpenConversation,
            onDelete = viewModel::onDeleteConversation,
        )
    }
}
