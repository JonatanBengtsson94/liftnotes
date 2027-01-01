package com.jonatanbengtsson.liftnotes.ui.user

import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.jonatanbengtsson.liftnotes.R
import com.jonatanbengtsson.liftnotes.appContainer
import com.jonatanbengtsson.liftnotes.data.AccountDeleter
import com.jonatanbengtsson.liftnotes.data.ApiResult
import com.jonatanbengtsson.liftnotes.data.ChangePasswordResult
import com.jonatanbengtsson.liftnotes.data.Profile
import com.jonatanbengtsson.liftnotes.data.SessionRepository
import com.jonatanbengtsson.liftnotes.data.SessionState
import com.jonatanbengtsson.liftnotes.data.UsersApi
import com.jonatanbengtsson.liftnotes.data.fitsProfileName
import com.jonatanbengtsson.liftnotes.data.owner
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

data class EditProfileUiState(
    /** Who the user is logged in as, or null until that has been read from disk. */
    val username: String? = null,
    /** The profile as the server has it, or null until it has been fetched. */
    val savedProfile: Profile? = null,
    /** Why the profile couldn't be fetched, or null while it's being fetched. */
    @StringRes val fetchErrorMessage: Int? = null,
    val firstName: String = "",
    val lastName: String = "",
    val isSaving: Boolean = false,
    /** Why the profile couldn't be saved last time. */
    @StringRes val saveErrorMessage: Int? = null,
    /** True once the profile has been saved. */
    val isDone: Boolean = false,
    /** The dialog for changing the password, or null while it's closed. */
    val changePassword: ChangePasswordUiState? = null,
    /** True once the password has been changed. */
    val isPasswordChanged: Boolean = false,
    /** The dialog for deleting the account, or null while it's closed. */
    val deleteAccount: DeleteAccountUiState? = null,
    /** True once the account has been deleted. */
    val isAccountDeleted: Boolean = false
) {
    val hasChanges: Boolean get() = savedProfile != null && Profile(firstName, lastName) != savedProfile

    val canSave: Boolean
        get() = savedProfile != null && !isSaving && !isDone && firstName.isNotBlank() && lastName.isNotBlank()
}

data class ChangePasswordUiState(
    val isChanging: Boolean = false,
    /** Why the password couldn't be changed last time. */
    @StringRes val errorMessage: Int? = null
)

data class DeleteAccountUiState(
    val isDeleting: Boolean = false,
    /** Why the account couldn't be deleted last time. */
    @StringRes val errorMessage: Int? = null
)

/** Edits the user's name and password or deletes their account. That's done on the server, so all of it needs a connection. */
class EditProfileViewModel(
    private val usersApi: UsersApi,
    private val accountDeleter: AccountDeleter,
    sessionRepository: SessionRepository
) : ViewModel() {

    var uiState by mutableStateOf(EditProfileUiState())
        private set

    init {
        viewModelScope.launch {
            val session = sessionRepository.session.first { it != SessionState.Loading }
            uiState = uiState.copy(username = session.owner)
        }
        fetch()
    }

    /** Tries to fetch the profile again after it failed. */
    fun retryFetch() {
        if (uiState.fetchErrorMessage == null) return
        uiState = uiState.copy(fetchErrorMessage = null)
        fetch()
    }

    private fun fetch() {
        viewModelScope.launch {
            uiState = when (val result = usersApi.getProfile()) {
                is ApiResult.Success -> uiState.copy(
                    savedProfile = result.value,
                    firstName = result.value.firstName,
                    lastName = result.value.lastName
                )
                is ApiResult.Failure -> uiState.copy(fetchErrorMessage = result.message)
            }
        }
    }

    /** Ignores a name that is too long. */
    fun updateFirstName(name: String) {
        if (uiState.isSaving || !fitsProfileName(name)) return
        uiState = uiState.copy(firstName = name)
    }

    /** Ignores a name that is too long. */
    fun updateLastName(name: String) {
        if (uiState.isSaving || !fitsProfileName(name)) return
        uiState = uiState.copy(lastName = name)
    }

    fun save() {
        if (!uiState.canSave) return
        if (!uiState.hasChanges) {
            uiState = uiState.copy(isDone = true)
            return
        }
        uiState = uiState.copy(isSaving = true, saveErrorMessage = null)
        viewModelScope.launch {
            val result = usersApi.saveProfile(Profile(uiState.firstName.trim(), uiState.lastName.trim()))
            uiState = uiState.copy(
                isSaving = false,
                isDone = result is ApiResult.Success,
                saveErrorMessage = (result as? ApiResult.Failure)?.message
            )
        }
    }

    fun openChangePassword() {
        uiState = uiState.copy(changePassword = ChangePasswordUiState(), isPasswordChanged = false)
    }

    /** Ignored while the password is being changed, so how that went is always shown. */
    fun closeChangePassword() {
        if (uiState.changePassword?.isChanging == true) return
        uiState = uiState.copy(changePassword = null)
    }

    /** Replaces the password [current] with [new], and closes the dialog once that's done. */
    fun changePassword(current: String, new: String) {
        if (uiState.changePassword?.isChanging != false) return
        uiState = uiState.copy(changePassword = ChangePasswordUiState(isChanging = true))

        viewModelScope.launch {
            val errorMessage = when (usersApi.changePassword(current, new)) {
                ChangePasswordResult.Success -> null
                ChangePasswordResult.WrongPassword -> R.string.change_password_error_wrong_password
                ChangePasswordResult.NotLoggedIn -> R.string.edit_profile_error_not_logged_in
                ChangePasswordResult.NetworkError -> R.string.edit_profile_error_network
                ChangePasswordResult.ServerError -> R.string.edit_profile_error_server
            }
            uiState = uiState.copy(
                changePassword = errorMessage?.let { ChangePasswordUiState(errorMessage = it) },
                isPasswordChanged = errorMessage == null
            )
        }
    }

    fun openDeleteAccount() {
        uiState = uiState.copy(deleteAccount = DeleteAccountUiState())
    }

    /** Ignored while the account is being deleted, so how that went is always shown. */
    fun closeDeleteAccount() {
        if (uiState.deleteAccount?.isDeleting == true) return
        uiState = uiState.copy(deleteAccount = null)
    }

    /** Deletes the account, and closes the dialog once that's done. */
    fun deleteAccount() {
        if (uiState.deleteAccount?.isDeleting != false) return
        uiState = uiState.copy(deleteAccount = DeleteAccountUiState(isDeleting = true))

        viewModelScope.launch {
            val errorMessage = (accountDeleter.deleteAccount() as? ApiResult.Failure)?.message
            uiState = uiState.copy(
                deleteAccount = errorMessage?.let { DeleteAccountUiState(errorMessage = it) },
                isAccountDeleted = errorMessage == null
            )
        }
    }

    companion object {
        val Factory = viewModelFactory {
            initializer { EditProfileViewModel(appContainer.usersApi, appContainer.accountDeleter, appContainer.sessionRepository) }
        }
    }
}

@get:StringRes
private val ApiResult.Failure.message: Int
    get() = when (this) {
        ApiResult.Unauthorized -> R.string.edit_profile_error_not_logged_in
        ApiResult.NetworkError -> R.string.edit_profile_error_network
        ApiResult.ServerError, is ApiResult.Rejected -> R.string.edit_profile_error_server
    }
