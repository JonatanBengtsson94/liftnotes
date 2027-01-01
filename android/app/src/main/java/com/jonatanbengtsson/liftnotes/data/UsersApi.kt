package com.jonatanbengtsson.liftnotes.data

import org.json.JSONObject
import java.net.HttpURLConnection

/** What the user can change about themselves, and their friends see. */
data class Profile(val firstName: String, val lastName: String)

/** The most characters a first or last name can have, as the backend stores each in a VARCHAR(100). */
const val MAX_PROFILE_NAME_LENGTH = 100

/** Whether [name] is short enough to be a first or last name, counting characters as the backend does. */
fun fitsProfileName(name: String) = name.codePointCount(0, name.length) <= MAX_PROFILE_NAME_LENGTH

/** The most bytes a password can have as UTF-8, as the backend hashes it with bcrypt, which takes no more. */
const val MAX_PASSWORD_BYTES = 72

/** Whether [password] is short enough to be a password. */
fun fitsPassword(password: String) = password.toByteArray().size <= MAX_PASSWORD_BYTES

/** How changing the password went. */
enum class ChangePasswordResult {
    Success,
    /** The current password wasn't the one given. */
    WrongPassword,
    NotLoggedIn,
    NetworkError,
    ServerError
}

interface UsersApi {
    suspend fun getProfile(): ApiResult<Profile>

    suspend fun saveProfile(profile: Profile): ApiResult<Unit>

    /** Replaces the user's password [current] with [new], which ends their sessions on other devices. */
    suspend fun changePassword(current: String, new: String): ChangePasswordResult

    /** Deletes the user and everything they've logged from the server. */
    suspend fun deleteUser(): ApiResult<Unit>
}

class HttpUsersApi(private val client: ApiClient) : UsersApi {

    override suspend fun getProfile(): ApiResult<Profile> = client.getOwn({ userId -> "/users/$userId" }) { json ->
        Profile(firstName = json.getString("first_name"), lastName = json.getString("last_name"))
    }

    override suspend fun saveProfile(profile: Profile): ApiResult<Unit> {
        val body = JSONObject().put("first_name", profile.firstName).put("last_name", profile.lastName)
        return client.putOwn({ userId -> "/users/$userId" }, body) {}
    }

    override suspend fun changePassword(current: String, new: String): ChangePasswordResult {
        val body = JSONObject().put("current_password", current).put("new_password", new)
        return when (val result = client.putOwn({ userId -> "/users/$userId/password" }, body) {}) {
            is ApiResult.Success -> ChangePasswordResult.Success
            is ApiResult.Rejected ->
                if (result.status == HttpURLConnection.HTTP_FORBIDDEN) ChangePasswordResult.WrongPassword else ChangePasswordResult.ServerError
            ApiResult.Unauthorized -> ChangePasswordResult.NotLoggedIn
            ApiResult.NetworkError -> ChangePasswordResult.NetworkError
            ApiResult.ServerError -> ChangePasswordResult.ServerError
        }
    }

    override suspend fun deleteUser(): ApiResult<Unit> = client.deleteOwn { userId -> "/users/$userId" }
}
