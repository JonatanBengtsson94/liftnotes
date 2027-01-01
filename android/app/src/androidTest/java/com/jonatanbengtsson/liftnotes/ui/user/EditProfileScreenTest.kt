package com.jonatanbengtsson.liftnotes.ui.user

import androidx.activity.ComponentActivity
import androidx.annotation.StringRes
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jonatanbengtsson.liftnotes.R
import com.jonatanbengtsson.liftnotes.data.ApiResult
import com.jonatanbengtsson.liftnotes.data.ChangePasswordResult
import com.jonatanbengtsson.liftnotes.data.Profile
import com.jonatanbengtsson.liftnotes.data.SessionRepository
import com.jonatanbengtsson.liftnotes.data.SessionState
import com.jonatanbengtsson.liftnotes.data.UsersApi
import com.jonatanbengtsson.liftnotes.ui.WithoutKeyboard
import com.jonatanbengtsson.liftnotes.ui.theme.LiftnotesTheme
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Exercises EditProfileScreen wired to a real EditProfileViewModel, with only the network faked. */
@RunWith(AndroidJUnit4::class)
class EditProfileScreenTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private class FakeUsersApi : UsersApi {
        var profile: ApiResult<Profile> = ApiResult.Success(Profile("Alice", "Anderson"))
        var password = "secret"
        val saved = mutableListOf<Profile>()

        override suspend fun getProfile() = profile

        override suspend fun saveProfile(profile: Profile): ApiResult<Unit> {
            saved += profile
            return ApiResult.Success(Unit)
        }

        override suspend fun changePassword(current: String, new: String): ChangePasswordResult {
            if (current != password) return ChangePasswordResult.WrongPassword
            password = new
            return ChangePasswordResult.Success
        }

        override suspend fun deleteUser() = error("Deleted through the AccountDeleter")
    }

    private val usersApi = FakeUsersApi()
    private var closes = 0
    private var deletions = 0
    private var deleteResult: ApiResult<Unit> = ApiResult.Success(Unit)
    private val sessionRepository = object : SessionRepository {
        override val session = MutableStateFlow(SessionState.LoggedIn("session-123", 1, "alice"))
        override suspend fun logIn(username: String, userId: Int, sessionId: String) = error("Not used when editing the profile")
        override suspend fun endSession(sessionId: String) = error("Not used when editing the profile")
        override suspend fun clear() = error("Not used when editing the profile")
    }

    private fun setContent() {
        // On the main thread, like viewModel() would, since it updates its state as it starts.
        val viewModel = composeRule.runOnUiThread { EditProfileViewModel(usersApi, { deleteResult }, sessionRepository) }
        composeRule.setContent {
            LiftnotesTheme {
                WithoutKeyboard { EditProfileScreen(onClose = { closes++ }, onAccountDeleted = { deletions++ }, viewModel = viewModel) }
            }
        }
    }

    private fun str(@StringRes id: Int) = composeRule.activity.getString(id)

    private fun node(@StringRes text: Int) = composeRule.onNodeWithText(str(text))

    private fun openChangePassword() = node(R.string.edit_profile_change_password).performClick()

    @Test
    fun theNamesCanBeChanged() {
        setContent()
        node(R.string.edit_profile_first_name).assertTextContains("Alice").performTextReplacement("Alicia")
        node(R.string.edit_profile_last_name).assertTextContains("Anderson").performTextReplacement("Andersson")

        node(R.string.edit_profile_save).performClick()

        composeRule.runOnIdle {
            assertEquals(listOf(Profile("Alicia", "Andersson")), usersApi.saved)
            assertEquals(1, closes)
        }
    }

    @Test
    fun savingNeedsBothNames() {
        setContent()
        node(R.string.edit_profile_save).assertIsEnabled()

        node(R.string.edit_profile_last_name).performTextReplacement(" ")

        node(R.string.edit_profile_save).assertIsNotEnabled()
    }

    @Test
    fun aFailedFetchCanBeTriedAgain() {
        usersApi.profile = ApiResult.NetworkError
        setContent()
        node(R.string.edit_profile_error_network).assertIsDisplayed()
        node(R.string.edit_profile_first_name).assertDoesNotExist()

        usersApi.profile = ApiResult.Success(Profile("Alice", "Anderson"))
        node(R.string.fetch_retry).performClick()

        node(R.string.edit_profile_first_name).assertTextContains("Alice")
    }

    @Test
    fun leavingWithoutChangesCloses() {
        setContent()

        composeRule.onNodeWithContentDescription(str(R.string.edit_profile_back)).performClick()

        assertEquals(1, closes)
    }

    @Test
    fun leavingWithChangesAsksFirst() {
        setContent()
        node(R.string.edit_profile_first_name).performTextReplacement("Alicia")

        composeRule.runOnIdle { composeRule.activity.onBackPressedDispatcher.onBackPressed() }
        node(R.string.discard_changes_cancel).performClick()
        assertEquals(0, closes)

        composeRule.onNodeWithContentDescription(str(R.string.edit_profile_back)).performClick()
        node(R.string.discard_changes_confirm).performClick()
        assertEquals(1, closes)
    }

    @Test
    fun thePasswordCanBeChangedOnceTheCurrentOneIsRight() {
        setContent()
        openChangePassword()
        node(R.string.change_password_confirm).assertIsNotEnabled()

        node(R.string.change_password_current).performTextInput("wrong")
        node(R.string.change_password_confirm).assertIsNotEnabled()
        node(R.string.change_password_new).performTextInput("new-secret")
        node(R.string.change_password_confirm).assertIsNotEnabled()
        node(R.string.change_password_repeat).performTextInput("new-secret")
        node(R.string.change_password_confirm).performClick()

        node(R.string.change_password_error_wrong_password).assertIsDisplayed()
        assertEquals("secret", usersApi.password)

        node(R.string.change_password_current).performTextReplacement("secret")
        node(R.string.change_password_repeat).performImeAction()

        node(R.string.change_password_current).assertDoesNotExist()
        node(R.string.edit_profile_password_changed).assertIsDisplayed()
        assertEquals("new-secret", usersApi.password)
        assertEquals(0, closes)
    }

    private fun dialogError(@StringRes text: Int) =
        composeRule.onNode(hasText(str(text)) and hasAnyAncestor(isDialog()), useUnmergedTree = true)

    @Test
    fun aTypoInTheNewPasswordIsCaught() {
        setContent()
        openChangePassword()
        node(R.string.change_password_current).performTextInput("secret")
        node(R.string.change_password_new).performTextInput("new-secret")
        node(R.string.change_password_repeat).performTextInput("new-sceret")
        dialogError(R.string.change_password_error_mismatch).assertDoesNotExist()

        node(R.string.change_password_confirm).performClick()

        dialogError(R.string.change_password_error_mismatch).assertIsDisplayed()
        assertEquals("secret", usersApi.password)

        node(R.string.change_password_repeat).performTextReplacement("new-secret")
        dialogError(R.string.change_password_error_mismatch).assertDoesNotExist()
        node(R.string.change_password_confirm).performClick()

        node(R.string.edit_profile_password_changed).assertIsDisplayed()
        assertEquals("new-secret", usersApi.password)
    }

    @Test
    fun aPasswordThatIsTooLongCantBeChosen() {
        setContent()
        openChangePassword()
        node(R.string.change_password_current).performTextInput("secret")
        node(R.string.change_password_repeat).performTextInput("a".repeat(73))

        node(R.string.change_password_new).performTextInput("a".repeat(73))

        dialogError(R.string.change_password_error_too_long).assertIsDisplayed()
        node(R.string.change_password_confirm).assertIsNotEnabled()
    }

    @Test
    fun changingThePasswordCanBeCancelled() {
        setContent()
        openChangePassword()

        node(R.string.change_password_cancel).performClick()

        node(R.string.change_password_current).assertDoesNotExist()
        node(R.string.edit_profile_password_changed).assertDoesNotExist()
    }

    @Test
    fun theAccountIsDeletedOnceTheUsernameIsTyped() {
        deleteResult = ApiResult.NetworkError
        setContent()
        node(R.string.edit_profile_delete_account).performClick()
        composeRule.onNodeWithText(composeRule.activity.getString(R.string.delete_account_text, "alice")).assertIsDisplayed()
        node(R.string.delete_account_confirm).assertIsNotEnabled()
        node(R.string.delete_account_username).performTextInput("alic")
        node(R.string.delete_account_confirm).assertIsNotEnabled()

        node(R.string.delete_account_username).performTextReplacement("alice")
        node(R.string.delete_account_confirm).performClick()

        node(R.string.edit_profile_error_network).assertIsDisplayed()
        assertEquals(0, deletions)

        deleteResult = ApiResult.Success(Unit)
        node(R.string.delete_account_confirm).performClick()

        node(R.string.delete_account_title).assertDoesNotExist()
        assertEquals(1, deletions)
        assertEquals(0, closes)
    }

    @Test
    fun deletingTheAccountCanBeCancelled() {
        setContent()
        node(R.string.edit_profile_delete_account).performClick()
        node(R.string.delete_account_username).performTextInput("alice")

        node(R.string.delete_account_cancel).performClick()

        node(R.string.delete_account_title).assertDoesNotExist()
        assertEquals(0, deletions)
    }
}
