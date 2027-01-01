package com.jonatanbengtsson.liftnotes.ui.user

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.jonatanbengtsson.liftnotes.R
import com.jonatanbengtsson.liftnotes.data.fitsPassword
import com.jonatanbengtsson.liftnotes.ui.PasswordField
import com.jonatanbengtsson.liftnotes.ui.theme.LiftnotesTheme

/** Asks for the user's password and the one to replace it with, which has to be typed twice to catch typos. */
@Composable
fun ChangePasswordDialog(uiState: ChangePasswordUiState, onChange: (current: String, new: String) -> Unit, onDismiss: () -> Unit) {
    var current by rememberSaveable { mutableStateOf("") }
    var new by rememberSaveable { mutableStateOf("") }
    var repeated by rememberSaveable { mutableStateOf("") }
    var showMismatch by rememberSaveable { mutableStateOf(false) }
    val focusRequester = remember { FocusRequester() }
    val canSubmit = current.isNotEmpty() && new.isNotEmpty() && repeated.isNotEmpty() && fitsPassword(new) && !uiState.isChanging
    val submit = {
        if (canSubmit) {
            showMismatch = new != repeated
            if (!showMismatch) onChange(current, new)
        }
    }

    LaunchedEffect(Unit) { focusRequester.requestFocus() }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.change_password_title)) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PasswordField(
                    value = current,
                    onValueChange = { current = it },
                    label = stringResource(R.string.change_password_current),
                    modifier = Modifier.focusRequester(focusRequester),
                    enabled = !uiState.isChanging
                )
                PasswordField(
                    value = new,
                    onValueChange = {
                        new = it
                        showMismatch = false
                    },
                    label = stringResource(R.string.change_password_new),
                    enabled = !uiState.isChanging,
                    errorMessage = if (fitsPassword(new)) null else stringResource(R.string.change_password_error_too_long)
                )
                PasswordField(
                    value = repeated,
                    onValueChange = {
                        repeated = it
                        showMismatch = false
                    },
                    label = stringResource(R.string.change_password_repeat),
                    enabled = !uiState.isChanging,
                    errorMessage = if (showMismatch) stringResource(R.string.change_password_error_mismatch) else null,
                    onDone = submit
                )
                if (uiState.errorMessage != null) {
                    Text(
                        text = stringResource(uiState.errorMessage),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = submit, enabled = canSubmit) {
                Text(stringResource(R.string.change_password_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !uiState.isChanging) {
                Text(stringResource(R.string.change_password_cancel))
            }
        }
    )
}

@Preview(showBackground = true)
@Composable
fun ChangePasswordDialogPreview() {
    LiftnotesTheme {
        ChangePasswordDialog(uiState = ChangePasswordUiState(), onChange = { _, _ -> }, onDismiss = {})
    }
}

@Preview(showBackground = true)
@Composable
fun ChangePasswordDialogErrorPreview() {
    LiftnotesTheme {
        ChangePasswordDialog(
            uiState = ChangePasswordUiState(errorMessage = R.string.change_password_error_wrong_password),
            onChange = { _, _ -> },
            onDismiss = {}
        )
    }
}
