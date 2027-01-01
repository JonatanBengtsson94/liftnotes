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
import com.jonatanbengtsson.liftnotes.data.ApiResult
import com.jonatanbengtsson.liftnotes.data.ChangePasswordResult
import com.jonatanbengtsson.liftnotes.data.Profile
import com.jonatanbengtsson.liftnotes.data.UsersApi
import com.jonatanbengtsson.liftnotes.data.fitsProfileName
import kotlinx.coroutines.launch

data class EditProfileUiState(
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
    val isPasswordChanged: Boolean = false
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

/** Edits the user's name and password on the server, so both need a connection. */
class EditProfileViewModel(private val usersApi: UsersApi) : ViewModel() {

    var uiState by mutableStateOf(EditProfileUiState())
        private set

    init {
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

    companion object {
        val Factory = viewModelFactory {
            initializer { EditProfileViewModel(appContainer.usersApi) }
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
