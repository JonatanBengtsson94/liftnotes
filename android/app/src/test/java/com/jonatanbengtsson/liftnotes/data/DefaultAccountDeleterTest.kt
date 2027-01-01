package com.jonatanbengtsson.liftnotes.data

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DefaultAccountDeleterTest {

    private val loggedIn = SessionState.LoggedIn("session-123", 1, "alice")
    private val workout = ActiveWorkout(name = "Push Day")
    private val friends = Friends(friends = listOf(Friend(2, "bob", "Bob", "Brown")))

    /** Suspends the deletion until the test completes [result]. */
    private class FakeUsersApi : UsersApi {
        val result = CompletableDeferred<ApiResult<Unit>>()

        override suspend fun deleteUser() = result.await()

        override suspend fun getProfile() = error("Not used when deleting the account")
        override suspend fun saveProfile(profile: Profile) = error("Not used when deleting the account")
        override suspend fun changePassword(current: String, new: String) = error("Not used when deleting the account")
    }

    private val usersApi = FakeUsersApi()
    private val sessionRepository = FakeSessionRepository(loggedIn)
    private val syncState = MutableStateFlow(AutoSyncState())
    private val activeWorkoutRepository = FakeActiveWorkoutRepository(workout)
    private val friendsRepository = FakeFriendsRepository().apply { friends.value = this@DefaultAccountDeleterTest.friends }
    private var databaseClears = 0

    private fun TestScope.accountDeleter() = DefaultAccountDeleter(
        usersApi,
        sessionRepository,
        syncState,
        activeWorkoutRepository,
        friendsRepository,
        clearDatabase = { databaseClears++ },
        backgroundScope
    )

    private fun assertErased() {
        assertEquals(SessionState.LoggedOut(null), sessionRepository.session.value)
        assertEquals(ActiveWorkout(), activeWorkoutRepository.workout.value)
        assertEquals(null, friendsRepository.friends.value)
        assertEquals(1, databaseClears)
    }

    private fun assertKept() {
        assertEquals(loggedIn, sessionRepository.session.value)
        assertEquals(workout, activeWorkoutRepository.workout.value)
        assertEquals(friends, friendsRepository.friends.value)
        assertEquals(0, databaseClears)
    }

    @Test
    fun `the device is erased once the server has deleted the user`() = runTest(UnconfinedTestDispatcher()) {
        val deletion = launch { assertEquals(ApiResult.Success(Unit), accountDeleter().deleteAccount()) }
        assertKept()

        usersApi.result.complete(ApiResult.Success(Unit))

        assertTrue(deletion.isCompleted)
        assertErased()
    }

    @Test
    fun `nothing on the device is erased if the server didn't delete the user`() = runTest(UnconfinedTestDispatcher()) {
        for (failure in listOf(ApiResult.Unauthorized, ApiResult.NetworkError, ApiResult.ServerError, ApiResult.Rejected(403))) {
            val usersApi = FakeUsersApi().apply { result.complete(failure) }
            val accountDeleter = DefaultAccountDeleter(
                usersApi, sessionRepository, syncState, activeWorkoutRepository, friendsRepository, { databaseClears++ }, backgroundScope
            )

            assertEquals(failure, accountDeleter.deleteAccount())

            assertKept()
        }
    }

    @Test
    fun `the database isn't cleared until a running sync has stopped`() = runTest(UnconfinedTestDispatcher()) {
        syncState.value = AutoSyncState(isSyncing = true)
        usersApi.result.complete(ApiResult.Success(Unit))
        launch { accountDeleter().deleteAccount() }

        assertEquals(SessionState.LoggedOut(null), sessionRepository.session.value)
        assertEquals(0, databaseClears)

        syncState.value = AutoSyncState(isSyncing = false, lastResult = SyncResult.NotLoggedIn)

        assertErased()
    }

    @Test
    fun `the device is erased even if the screen is left before the server has answered`() = runTest(UnconfinedTestDispatcher()) {
        val screen = launch { accountDeleter().deleteAccount() }
        screen.cancel()

        usersApi.result.complete(ApiResult.Success(Unit))

        assertErased()
    }
}
