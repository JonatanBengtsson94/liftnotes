package com.jonatanbengtsson.liftnotes.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.platform.InterceptPlatformTextInput
import kotlinx.coroutines.awaitCancellation

/**
 * Shows [content] without the keyboard opening for its text fields. Otherwise what's above the keyboard can
 * move while a test clicks it, and the click is lost.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun WithoutKeyboard(content: @Composable () -> Unit) =
    InterceptPlatformTextInput({ _, _ -> awaitCancellation() }, content)
