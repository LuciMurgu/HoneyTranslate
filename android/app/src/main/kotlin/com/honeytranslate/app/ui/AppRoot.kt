package com.honeytranslate.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.honeytranslate.app.Screen
import com.honeytranslate.app.SummaryViewModel

@Composable
fun AppRoot(viewModel: SummaryViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    BackHandler(enabled = state.stack.size > 1) { viewModel.back() }

    DeepBackground {
        AnimatedContent(
            targetState = state.screen,
            transitionSpec = { fadeIn() togetherWith fadeOut() },
            label = "screen",
        ) { screen ->
            when (screen) {
                Screen.Welcome -> WelcomeScreen(onAccept = viewModel::giveConsent)
                Screen.Home -> HomeScreen(state, viewModel)
                Screen.Paste -> PasteScreen(state, viewModel)
                Screen.Settings -> SettingsScreen(state, viewModel)
                Screen.Taste -> TasteScreen(state.taste, onDone = viewModel::finishTaste, onSkip = viewModel::skipTaste)
                is Screen.Result -> ResultScreen(state, screen.entryId, viewModel)
            }
        }
    }
}
