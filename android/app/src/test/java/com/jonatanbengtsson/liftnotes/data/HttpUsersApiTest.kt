package com.jonatanbengtsson.liftnotes.data

import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class HttpUsersApiTest {

    private lateinit var server: MockWebServer
    private lateinit var api: HttpUsersApi
    private val sessionRepository = FakeSessionRepository(SessionState.LoggedIn("session-123", 1, "alice"))

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        api = HttpUsersApi(ApiClient(server.url("").toString().removeSuffix("/"), sessionRepository))
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `getProfile gets the logged-in user`() = runTest {
        server.enqueue(MockResponse().setBody(contract("user.response.json")))

        assertEquals(ApiResult.Success(Profile("Alice", "Anderson")), api.getProfile())

        val request = server.takeRequest()
        assertEquals("GET", request.method)
        assertEquals("/users/1", request.path)
    }

    @Test
    fun `saveProfile puts the names of the logged-in user`() = runTest {
        server.enqueue(MockResponse().setBody(contract("user.response.json")))

        assertEquals(ApiResult.Success(Unit), api.saveProfile(Profile("Alice", "Anderson")))

        val request = server.takeRequest()
        assertEquals("PUT", request.method)
        assertEquals("/users/1", request.path)
        assertEquals(JSONObject(contract("put_user.request.json")).toKotlin(), JSONObject(request.body.readUtf8()).toKotlin())
    }

    @Test
    fun `changePassword puts both passwords`() = runTest {
        server.enqueue(MockResponse().setResponseCode(204))

        assertEquals(ChangePasswordResult.Success, api.changePassword("secret", "new-secret"))

        val request = server.takeRequest()
        assertEquals("PUT", request.method)
        assertEquals("/users/1/password", request.path)
        assertEquals(JSONObject(contract("put_user_password.request.json")).toKotlin(), JSONObject(request.body.readUtf8()).toKotlin())
    }

    @Test
    fun `deleteUser deletes the logged-in user`() = runTest {
        server.enqueue(MockResponse().setResponseCode(204))

        assertEquals(ApiResult.Success(Unit), api.deleteUser())

        val request = server.takeRequest()
        assertEquals("DELETE", request.method)
        assertEquals("/users/1", request.path)
        assertEquals(0, request.bodySize)
    }

    @Test
    fun `a wrong password is told apart from other errors and keeps the session`() = runTest {
        for ((status, result) in listOf(
            403 to ChangePasswordResult.WrongPassword,
            400 to ChangePasswordResult.ServerError,
            500 to ChangePasswordResult.ServerError
        )) {
            server.enqueue(MockResponse().setResponseCode(status))

            assertEquals(result, api.changePassword("wrong", "new-secret"))
        }
        assertEquals(SessionState.LoggedIn("session-123", 1, "alice"), sessionRepository.session.value)
    }

    @Test
    fun `changing the password in a session that has ended says so`() = runTest {
        server.enqueue(MockResponse().setResponseCode(401))

        assertEquals(ChangePasswordResult.NotLoggedIn, api.changePassword("secret", "new-secret"))
    }

    @Test
    fun `changing the password without a connection is a network error`() = runTest {
        server.shutdown()

        assertEquals(ChangePasswordResult.NetworkError, api.changePassword("secret", "new-secret"))
    }

    @Test
    fun `a password fits up to 72 bytes and a name up to 100 characters`() {
        assertTrue(fitsPassword("a".repeat(72)))
        assertFalse(fitsPassword("a".repeat(73)))
        assertTrue(fitsPassword("ö".repeat(36)))
        assertFalse(fitsPassword("ö".repeat(37)))

        assertTrue(fitsProfileName("ö".repeat(100)))
        assertFalse(fitsProfileName("ö".repeat(101)))
    }
}
