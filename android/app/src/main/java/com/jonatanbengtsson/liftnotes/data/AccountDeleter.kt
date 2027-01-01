package com.jonatanbengtsson.liftnotes.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first

/** Deletes the user's account with everything they've logged, on the server and on the device. */
fun interface AccountDeleter {
    /** Deletes the account. The device is then as it was when the app was installed. If it fails, nothing on it is deleted. */
    suspend fun deleteAccount(): ApiResult<Unit>
}

/** Deletes the account in [externalScope], so that the device is erased even if the screen that asked for it is left. */
class DefaultAccountDeleter(
    private val usersApi: UsersApi,
    private val sessionRepository: SessionRepository,
    private val syncState: Flow<AutoSyncState>,
    private val activeWorkoutRepository: ActiveWorkoutRepository,
    private val friendsRepository: FriendsRepository,
    private val clearDatabase: suspend () -> Unit,
    private val externalScope: CoroutineScope
) : AccountDeleter {

    override suspend fun deleteAccount(): ApiResult<Unit> = externalScope.async {
        val result = usersApi.deleteUser()
        if (result is ApiResult.Success) eraseDevice()
        result
    }.await()

    private suspend fun eraseDevice() {
        sessionRepository.clear()
        sessionRepository.session.first { it !is SessionState.LoggedIn }
        // A sync that's still running could store what it has fetched after the database is cleared.
        // Without a session, those that start from now on fetch nothing.
        syncState.first { !it.isSyncing }
        activeWorkoutRepository.update { ActiveWorkout() }
        friendsRepository.clear()
        clearDatabase()
    }
}
