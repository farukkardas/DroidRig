package com.droidrig.app.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection

/** Screens are ordered from parent to child. Reverse the motion for back navigation and RTL. */
@Composable
internal fun <T : Enum<T>> ScreenMotion(target: T, content: @Composable (T) -> Unit) {
    val forward = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1 else 1
    AnimatedContent(
        targetState = target,
        transitionSpec = {
            val direction = if (targetState > initialState) forward else -forward
            (fadeIn(tween(180)) + slideInHorizontally(tween(230)) { direction * it / 14 }) togetherWith
                (fadeOut(tween(120)) + slideOutHorizontally(tween(190)) { -direction * it / 20 })
        },
        label = "Screen navigation",
    ) { screen -> content(screen) }
}
