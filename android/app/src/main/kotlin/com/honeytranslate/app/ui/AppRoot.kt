package com.honeytranslate.app.ui

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.SeekableTransitionState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.IntOffset
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.honeytranslate.app.Screen
import com.honeytranslate.app.SummaryViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * Hosts the screens. Back works with Android's predictive back gesture: while the
 * person swipes, the current screen slides away and the previous one shows through;
 * letting go goes back, swiping back in cancels.
 */
@Composable
fun AppRoot(viewModel: SummaryViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val current = state.screen
    val previous = state.stack.getOrNull(state.stack.size - 2)

    val transitionState = remember { SeekableTransitionState(current) }
    val scope = rememberCoroutineScope()
    var swiping by remember { mutableStateOf(false) }

    // Ordinary navigation (taps, notifications, share sheet) animates to the new screen.
    LaunchedEffect(current) {
        if (!swiping && transitionState.targetState != current) transitionState.animateTo(current)
    }

    PredictiveBackHandler(enabled = previous != null) { events ->
        val target = previous ?: return@PredictiveBackHandler
        swiping = true
        try {
            events.collect { e -> transitionState.seekTo(e.progress, targetState = target) }
            transitionState.animateTo(target)
            viewModel.back()
        } catch (e: CancellationException) {
            // Swipe cancelled: settle back on the screen we were on.
            scope.launch { transitionState.animateTo(current) }
        } finally {
            swiping = false
        }
    }

    val transition = rememberTransition(transitionState, label = "screen")
    DeepBackground {
        transition.AnimatedContent(
            transitionSpec = { screenTransition(depth(initialState), depth(targetState)) },
        ) { screen ->
            when (screen) {
                Screen.Onboarding -> OnboardingScreen(state, viewModel)
                Screen.Home -> HomeScreen(state, viewModel)
                Screen.Paste -> PasteScreen(state, viewModel)
                Screen.Settings -> SettingsScreen(state, viewModel)
                Screen.Taste -> TasteScreen(state.taste, onDone = viewModel::finishTaste, onSkip = viewModel::skipTaste, onBack = { viewModel.back() })
                Screen.Improve -> ImproveScreen(state, viewModel)
                Screen.Past -> PastScreen(state, viewModel)
                is Screen.Result -> ResultScreen(state, screen.entryId, viewModel, screen.focus)
            }
        }
    }
    if (state.askConsent) ConsentDialog(onAccept = viewModel::acceptConsent, onDecline = viewModel::declineConsent)
}

private fun depth(s: Screen): Int = when (s) {
    Screen.Onboarding, Screen.Home -> 0
    Screen.Paste, Screen.Settings, Screen.Improve, Screen.Past, is Screen.Result -> 1
    Screen.Taste -> 2
}

/** Forward: the new screen glides in from the side. Back: it slides away and the one below settles in. */
private fun screenTransition(from: Int, to: Int): ContentTransform {
    val slide = spring<IntOffset>(stiffness = Spring.StiffnessMediumLow)
    val settle = spring<Float>(stiffness = Spring.StiffnessMediumLow)
    return if (to < from) {
        (fadeIn(tween(220)) + scaleIn(settle, initialScale = 0.94f)) togetherWith
            (slideOutHorizontally(slide) { it / 4 } + fadeOut(tween(220)))
    } else {
        (slideInHorizontally(slide) { it / 5 } + fadeIn(tween(240))) togetherWith
            (fadeOut(tween(180)) + scaleOut(settle, targetScale = 0.96f))
    }
}
