package com.jonatanbengtsson.liftnotes.ui.user

import com.jonatanbengtsson.liftnotes.R
import com.jonatanbengtsson.liftnotes.data.AccountDeleter
import com.jonatanbengtsson.liftnotes.data.ApiResult
import com.jonatanbengtsson.liftnotes.data.ChangePasswordResult
import com.jonatanbengtsson.liftnotes.data.FakeSessionRepository
import com.jonatanbengtsson.liftnotes.data.Profile
import com.jonatanbengtsson.liftnotes.data.SessionState
import com.jonatanbengtsson.liftnotes.data.UsersApi
import com.jonatanbengtsson.liftnotes.ui.login.MainDispatcherRule
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class EditProfileViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    /** Suspends each request until the test completes its result. */
    private class FakeUsersApi : UsersApi {
        var profile = CompletableDeferred<ApiResult<Profile>>()
        var saveResult = CompletableDeferred<ApiResult<Unit>>()
        var passwordResult = CompletableDeferred<ChangePasswordResult>()
        val saved = mutableListOf<Profile>()
        val passwords = mutableListOf<Pair<String, String>>()

        override suspend fun getProfile() = profile.await()

        override suspend fun saveProfile(profile: Profile): ApiResult<Unit> {
            saved += profile
            return saveResult.await()
        }

        override suspend fun changePassword(current: String, new: String): ChangePasswordResult {
            passwords += current to new
            return passwordResult.await()
        }

        override suspend fun deleteUser() = error("Deleted through the AccountDeleter")
    }

    private val usersApi = FakeUsersApi()
    private var deleteResult = CompletableDeferred<ApiResult<Unit>>()
    private var deletions = 0
    private val accountDeleter = AccountDeleter {
        deletions++
        deleteResult.await()
    }
    private val sessionRepository = FakeSessionRepository(SessionState.LoggedIn("session-123", 1, "alice"))
    private val viewModel by lazy { EditProfileViewModel(usersApi, accountDeleter, sessionRepository) }
    private val alice = Profile("Alice", "Anderson")
    private val fetched = EditProfileUiState(username = "alice", savedProfile = alice, firstName = "Alice", lastName = "Anderson")

    private fun fetchAlice() {
        viewModel
        usersApi.profile.complete(ApiResult.Success(alice))
    }

    @Test
    fun `starts from the names the server has`() {
        assertEquals(EditProfileUiState(username = "alice"), viewModel.uiState)
        assertFalse(viewModel.uiState.canSave)

        fetchAlice()

        assertEquals(fetched, viewModel.uiState)
        assertFalse(viewModel.uiState.hasChanges)
    }

    @Test
    fun `fetching can be tried again after it failed`() {
        viewModel
        usersApi.profile.complete(ApiResult.NetworkError)
        assertEquals(EditProfileUiState(username = "alice", fetchErrorMessage = R.string.edit_profile_error_network), viewModel.uiState)

        usersApi.profile = CompletableDeferred()
        viewModel.retryFetch()
        assertEquals(EditProfileUiState(username = "alice"), viewModel.uiState)

        fetchAlice()
        assertEquals(fetched, viewModel.uiState)
    }

    @Test
    fun `changed names are saved without the spaces around them`() {
        fetchAlice()

        viewModel.updateFirstName(" Alicia ")
        viewModel.updateLastName("Andersson ")
        assertTrue(viewModel.uiState.hasChanges)
        viewModel.save()

        assertEquals(listOf(Profile("Alicia", "Andersson")), usersApi.saved)
        assertTrue(viewModel.uiState.isSaving)
        assertFalse(viewModel.uiState.isDone)

        usersApi.saveResult.complete(ApiResult.Success(Unit))

        assertFalse(viewModel.uiState.isSaving)
        assertTrue(viewModel.uiState.isDone)
    }

    @Test
    fun `saving without changes sends nothing`() {
        fetchAlice()

        viewModel.save()

        assertTrue(viewModel.uiState.isDone)
        assertEquals(emptyList<Profile>(), usersApi.saved)
    }

    @Test
    fun `a blank name can't be saved`() {
        fetchAlice()

        viewModel.updateFirstName(" ")
        viewModel.save()

        assertFalse(viewModel.uiState.canSave)
        assertEquals(emptyList<Profile>(), usersApi.saved)
    }

    @Test
    fun `typing a name that is too long is ignored`() {
        fetchAlice()

        viewModel.updateFirstName("a".repeat(101))
        viewModel.updateLastName("a".repeat(101))

        assertEquals(fetched, viewModel.uiState)
    }

    @Test
    fun `a failed save keeps what was typed and can be tried again`() {
        for ((result, message) in listOf(
            ApiResult.NetworkError to R.string.edit_profile_error_network,
            ApiResult.ServerError to R.string.edit_profile_error_server,
            ApiResult.Rejected(400) to R.string.edit_profile_error_server,
            ApiResult.Unauthorized to R.string.edit_profile_error_not_logged_in
        )) {
            fetchAlice()
            viewModel.updateFirstName("Alicia")
            usersApi.saveResult = CompletableDeferred(result)

            viewModel.save()

            assertEquals(fetched.copy(firstName = "Alicia", saveErrorMessage = message), viewModel.uiState)
            assertTrue(viewModel.uiState.canSave)
        }
    }

    @Test
    fun `changing the password closes the dialog and says so`() {
        fetchAlice()
        viewModel.openChangePassword()
        assertEquals(ChangePasswordUiState(), viewModel.uiState.changePassword)

        viewModel.changePassword("secret", "new-secret")
        assertEquals(ChangePasswordUiState(isChanging = true), viewModel.uiState.changePassword)
        usersApi.passwordResult.complete(ChangePasswordResult.Success)

        assertEquals(listOf("secret" to "new-secret"), usersApi.passwords)
        assertEquals(fetched.copy(isPasswordChanged = true), viewModel.uiState)
    }

    @Test
    fun `a password that couldn't be changed keeps the dialog open and says why`() {
        for ((result, message) in listOf(
            ChangePasswordResult.WrongPassword to R.string.change_password_error_wrong_password,
            ChangePasswordResult.NotLoggedIn to R.string.edit_profile_error_not_logged_in,
            ChangePasswordResult.NetworkError to R.string.edit_profile_error_network,
            ChangePasswordResult.ServerError to R.string.edit_profile_error_server
        )) {
            viewModel.openChangePassword()
            usersApi.passwordResult = CompletableDeferred(result)

            viewModel.changePassword("secret", "new-secret")

            assertEquals(ChangePasswordUiState(errorMessage = message), viewModel.uiState.changePassword)
            assertFalse(viewModel.uiState.isPasswordChanged)
        }
    }

    @Test
    fun `while the password is being changed the dialog stays and nothing more is sent`() {
        viewModel.openChangePassword()
        viewModel.changePassword("secret", "new-secret")

        viewModel.changePassword("secret", "another")
        viewModel.closeChangePassword()

        assertEquals(ChangePasswordUiState(isChanging = true), viewModel.uiState.changePassword)
        assertEquals(1, usersApi.passwords.size)
    }

    @Test
    fun `the dialog can be closed without changing the password`() {
        viewModel.openChangePassword()

        viewModel.closeChangePassword()

        assertNull(viewModel.uiState.changePassword)
        assertFalse(viewModel.uiState.isPasswordChanged)
    }

    @Test
    fun `what was typed is kept when the password is changed`() {
        fetchAlice()
        viewModel.updateFirstName("Alicia")
        viewModel.openChangePassword()

        viewModel.changePassword("secret", "new-secret")
        usersApi.passwordResult.complete(ChangePasswordResult.Success)

        assertEquals(fetched.copy(firstName = "Alicia", isPasswordChanged = true), viewModel.uiState)
    }

    @Test
    fun `deleting the account closes the dialog and the screen`() {
        fetchAlice()
        viewModel.openDeleteAccount()
        assertEquals(DeleteAccountUiState(), viewModel.uiState.deleteAccount)

        viewModel.deleteAccount()
        assertEquals(DeleteAccountUiState(isDeleting = true), viewModel.uiState.deleteAccount)
        assertFalse(viewModel.uiState.isAccountDeleted)
        deleteResult.complete(ApiResult.Success(Unit))

        assertEquals(1, deletions)
        assertEquals(fetched.copy(isAccountDeleted = true), viewModel.uiState)
    }

    @Test
    fun `an account that couldn't be deleted keeps the dialog open and says why`() {
        for ((result, message) in listOf(
            ApiResult.Unauthorized to R.string.edit_profile_error_not_logged_in,
            ApiResult.NetworkError to R.string.edit_profile_error_network,
            ApiResult.ServerError to R.string.edit_profile_error_server
        )) {
            viewModel.openDeleteAccount()
            deleteResult = CompletableDeferred(result)

            viewModel.deleteAccount()

            assertEquals(DeleteAccountUiState(errorMessage = message), viewModel.uiState.deleteAccount)
            assertFalse(viewModel.uiState.isAccountDeleted)
        }
    }

    @Test
    fun `while the account is being deleted the dialog stays and nothing more is sent`() {
        viewModel.openDeleteAccount()
        viewModel.deleteAccount()

        viewModel.deleteAccount()
        viewModel.closeDeleteAccount()

        assertEquals(DeleteAccountUiState(isDeleting = true), viewModel.uiState.deleteAccount)
        assertEquals(1, deletions)
    }

    @Test
    fun `the dialog can be closed without deleting the account`() {
        viewModel.openDeleteAccount()

        viewModel.closeDeleteAccount()

        assertNull(viewModel.uiState.deleteAccount)
        assertEquals(0, deletions)
    }
}
