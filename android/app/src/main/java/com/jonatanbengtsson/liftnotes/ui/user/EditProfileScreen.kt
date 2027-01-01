package com.jonatanbengtsson.liftnotes.ui.user

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.jonatanbengtsson.liftnotes.R
import com.jonatanbengtsson.liftnotes.data.Profile
import com.jonatanbengtsson.liftnotes.ui.DiscardChangesDialog
import com.jonatanbengtsson.liftnotes.ui.FetchStatus
import com.jonatanbengtsson.liftnotes.ui.SecondaryText
import com.jonatanbengtsson.liftnotes.ui.theme.LiftnotesTheme

/**
 * Edits the user's name and password, and deletes their account. [onClose] is called once the name is saved, or
 * when it's left without saving, and [onAccountDeleted] once there is no user to edit anymore.
 */
@Composable
fun EditProfileScreen(
    onClose: () -> Unit,
    onAccountDeleted: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: EditProfileViewModel = viewModel(factory = EditProfileViewModel.Factory)
) {
    val uiState = viewModel.uiState

    LaunchedEffect(uiState.isDone) {
        if (uiState.isDone) onClose()
    }
    LaunchedEffect(uiState.isAccountDeleted) {
        if (uiState.isAccountDeleted) onAccountDeleted()
    }

    EditProfileContent(
        uiState = uiState,
        onRetryFetch = viewModel::retryFetch,
        onFirstNameChange = viewModel::updateFirstName,
        onLastNameChange = viewModel::updateLastName,
        onSave = viewModel::save,
        onChangePassword = viewModel::openChangePassword,
        onDeleteAccount = viewModel::openDeleteAccount,
        onClose = onClose,
        modifier = modifier
    )
    if (uiState.changePassword != null) {
        ChangePasswordDialog(
            uiState = uiState.changePassword,
            onChange = viewModel::changePassword,
            onDismiss = viewModel::closeChangePassword
        )
    }
    if (uiState.deleteAccount != null && uiState.username != null) {
        DeleteAccountDialog(
            username = uiState.username,
            uiState = uiState.deleteAccount,
            onDelete = viewModel::deleteAccount,
            onDismiss = viewModel::closeDeleteAccount
        )
    }
}

@Composable
fun EditProfileContent(
    uiState: EditProfileUiState,
    onRetryFetch: () -> Unit,
    onFirstNameChange: (String) -> Unit,
    onLastNameChange: (String) -> Unit,
    onSave: () -> Unit,
    onChangePassword: () -> Unit,
    onDeleteAccount: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    var confirmDiscard by rememberSaveable { mutableStateOf(false) }

    BackHandler(enabled = uiState.hasChanges) { confirmDiscard = true }

    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = { if (uiState.hasChanges) confirmDiscard = true else onClose() }) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.edit_profile_back)
                )
            }
            Text(text = stringResource(R.string.edit_profile_title), style = MaterialTheme.typography.titleLarge)
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(start = 24.dp, top = 16.dp, end = 24.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (uiState.savedProfile == null) {
                FetchStatus(uiState.fetchErrorMessage, onRetryFetch)
            } else {
                NameForm(uiState, onFirstNameChange, onLastNameChange, onSave)
            }
            HorizontalDivider()
            OutlinedButton(onClick = onChangePassword, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.edit_profile_change_password))
            }
            if (uiState.isPasswordChanged) SecondaryText(stringResource(R.string.edit_profile_password_changed))
            TextButton(
                onClick = onDeleteAccount,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
            ) {
                Text(stringResource(R.string.edit_profile_delete_account))
            }
        }
    }

    if (confirmDiscard) {
        DiscardChangesDialog(
            onConfirm = {
                confirmDiscard = false
                onClose()
            },
            onDismiss = { confirmDiscard = false }
        )
    }
}

@Composable
private fun NameForm(
    uiState: EditProfileUiState,
    onFirstNameChange: (String) -> Unit,
    onLastNameChange: (String) -> Unit,
    onSave: () -> Unit
) {
    OutlinedTextField(
        value = uiState.firstName,
        onValueChange = onFirstNameChange,
        label = { Text(stringResource(R.string.edit_profile_first_name)) },
        singleLine = true,
        enabled = !uiState.isSaving,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, autoCorrectEnabled = false, imeAction = ImeAction.Next),
        modifier = Modifier.fillMaxWidth()
    )
    OutlinedTextField(
        value = uiState.lastName,
        onValueChange = onLastNameChange,
        label = { Text(stringResource(R.string.edit_profile_last_name)) },
        singleLine = true,
        enabled = !uiState.isSaving,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, autoCorrectEnabled = false, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { if (uiState.canSave) onSave() }),
        modifier = Modifier.fillMaxWidth()
    )
    if (uiState.saveErrorMessage != null) {
        Text(
            text = stringResource(uiState.saveErrorMessage),
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodyMedium
        )
    }
    Button(onClick = onSave, enabled = uiState.canSave, modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.edit_profile_save))
    }
}

@Preview(showBackground = true)
@Composable
fun EditProfileContentPreview() {
    LiftnotesTheme {
        EditProfileContent(
            uiState = EditProfileUiState(
                savedProfile = Profile("Alice", "Anderson"),
                firstName = "Alice",
                lastName = "Anderson",
                isPasswordChanged = true
            ),
            onRetryFetch = {},
            onFirstNameChange = {},
            onLastNameChange = {},
            onSave = {},
            onChangePassword = {},
            onDeleteAccount = {},
            onClose = {}
        )
    }
}

@Preview(showBackground = true)
@Composable
fun EditProfileContentErrorPreview() {
    LiftnotesTheme {
        EditProfileContent(
            uiState = EditProfileUiState(fetchErrorMessage = R.string.edit_profile_error_network),
            onRetryFetch = {},
            onFirstNameChange = {},
            onLastNameChange = {},
            onSave = {},
            onChangePassword = {},
            onDeleteAccount = {},
            onClose = {}
        )
    }
}
