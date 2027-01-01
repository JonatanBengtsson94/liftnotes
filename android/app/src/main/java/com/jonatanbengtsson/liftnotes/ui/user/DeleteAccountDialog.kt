package com.jonatanbengtsson.liftnotes.ui.user

import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.tooling.preview.Preview
import com.jonatanbengtsson.liftnotes.R
import com.jonatanbengtsson.liftnotes.ui.ConfirmationDialog
import com.jonatanbengtsson.liftnotes.ui.theme.LiftnotesTheme

/** Has the user type their [username] before their account is deleted, so that it doesn't happen by accident. */
@Composable
fun DeleteAccountDialog(username: String, uiState: DeleteAccountUiState, onDelete: () -> Unit, onDismiss: () -> Unit) {
    var typed by rememberSaveable { mutableStateOf("") }
    val isConfirmed = typed.trim() == username

    ConfirmationDialog(
        title = stringResource(R.string.delete_account_title),
        text = stringResource(R.string.delete_account_text, username),
        confirmText = stringResource(R.string.delete_account_confirm),
        dismissText = stringResource(R.string.delete_account_cancel),
        onConfirm = onDelete,
        onDismiss = onDismiss,
        canConfirm = isConfirmed,
        isWorking = uiState.isDeleting
    ) {
        OutlinedTextField(
            value = typed,
            onValueChange = { typed = it },
            label = { Text(stringResource(R.string.delete_account_username)) },
            singleLine = true,
            enabled = !uiState.isDeleting,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false, imeAction = ImeAction.Done)
        )
        if (uiState.errorMessage != null) {
            Text(
                text = stringResource(uiState.errorMessage),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium
            )
        }
    }
}

@Preview(showBackground = true)
@Composable
fun DeleteAccountDialogPreview() {
    LiftnotesTheme {
        DeleteAccountDialog(username = "alice", uiState = DeleteAccountUiState(), onDelete = {}, onDismiss = {})
    }
}

@Preview(showBackground = true)
@Composable
fun DeleteAccountDialogErrorPreview() {
    LiftnotesTheme {
        DeleteAccountDialog(
            username = "alice",
            uiState = DeleteAccountUiState(errorMessage = R.string.edit_profile_error_network),
            onDelete = {},
            onDismiss = {}
        )
    }
}
