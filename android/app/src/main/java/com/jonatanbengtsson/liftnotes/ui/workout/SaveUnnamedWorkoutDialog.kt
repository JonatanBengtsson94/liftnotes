package com.jonatanbengtsson.liftnotes.ui.workout

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.tooling.preview.Preview
import com.jonatanbengtsson.liftnotes.R
import com.jonatanbengtsson.liftnotes.data.fitsTemplateName
import com.jonatanbengtsson.liftnotes.ui.NameDialog
import com.jonatanbengtsson.liftnotes.ui.theme.LiftnotesTheme

/** Asks whether to name the workout being saved, which makes it a template, or save it without one. */
@Composable
fun SaveUnnamedWorkoutDialog(onSaveAsTemplate: (name: String) -> Unit, onSaveWithoutTemplate: () -> Unit, onDismiss: () -> Unit) {
    NameDialog(
        title = stringResource(R.string.save_unnamed_title),
        text = stringResource(R.string.save_unnamed_text),
        confirmText = stringResource(R.string.save_unnamed_confirm),
        skipText = stringResource(R.string.save_unnamed_without_template),
        initialName = "",
        replacesInitialName = false,
        capitalization = KeyboardCapitalization.Sentences,
        fits = ::fitsTemplateName,
        onConfirm = onSaveAsTemplate,
        onSkip = onSaveWithoutTemplate,
        onDismiss = onDismiss
    )
}

@Preview(showBackground = true)
@Composable
fun SaveUnnamedWorkoutDialogPreview() {
    LiftnotesTheme {
        SaveUnnamedWorkoutDialog(onSaveAsTemplate = {}, onSaveWithoutTemplate = {}, onDismiss = {})
    }
}
