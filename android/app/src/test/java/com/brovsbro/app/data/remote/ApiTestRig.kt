package com.brovsbro.app.data.remote

import java.util.concurrent.TimeUnit
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest

/** A MockWebServer plus the real client stack ([ApiClient]) pointed at it. */
class ApiTestRig(
    var token: String? = "tok-1",
    val onUnauthorized: (String) -> Unit = {},
    /** Overrides [token] when the test wants the token to follow a real session. */
    tokenSource: (() -> String?)? = null,
) : AutoCloseable {
    val server = MockWebServer().apply { start() }
    val client = ApiClient.okHttpClient(tokenProvider = tokenSource ?: { token }, onUnauthorized = { onUnauthorized(it) })
    val baseUrl: String = server.url("/").toString().trimEnd('/')
    val api: BroVsBroApi = ApiClient.create(baseUrl, client)

    fun json(body: String, code: Int = 200, vararg headers: Pair<String, String>) {
        val response = MockResponse.Builder().code(code).body(body).addHeader("Content-Type", "application/json")
        headers.forEach { (k, v) -> response.addHeader(k, v) }
        server.enqueue(response.build())
    }

    fun apiError(code: Int, errorCode: String, message: String = "msg", vararg headers: Pair<String, String>) =
        json("""{"error":{"code":"$errorCode","message":"$message"}}""", code, *headers)

    fun noContent() = server.enqueue(MockResponse.Builder().code(204).build())

    fun request(): RecordedRequest = server.takeRequest(5, TimeUnit.SECONDS) ?: error("no request received")

    override fun close() {
        client.dispatcher.executorService.shutdown()
        server.close()
    }
}

/** Sample bodies in the exact shapes of `backend/api/openapi.yaml`. */
object Fixtures {
    const val USER_ID = "7d6f0a52-5a5c-4a3b-9d36-111111111111"
    const val GROUP_ID = "0b1c2d3e-0000-4000-8000-222222222222"

    val user = """{"id":"$USER_ID","email":"a@b.co","displayName":"aarav","timezone":null,"streakDays":3,"totalPoints":120}"""

    val chatMessage = """{"id":"101","gameId":"wordle","scope":"group","groupId":"$GROUP_ID","userId":"$USER_ID",
        "displayName":"aarav","text":"gg","createdAt":"2026-12-11T10:15:30.123Z"}""".replace("\n", "")

    fun chatMessage(id: Int, text: String = "m$id", scope: String = "global", groupId: String? = null) =
        """{"id":"$id","gameId":"wordle","scope":"$scope","groupId":${groupId?.let { "\"$it\"" } ?: "null"},""" +
            """"userId":"$USER_ID","displayName":"aarav","text":"$text","createdAt":"2026-12-11T10:15:30Z"}"""

    fun chatPage(ids: List<Int>, nextBefore: String?) =
        """{"messages":[${ids.joinToString(",") { chatMessage(it) }}],"nextBefore":${nextBefore?.let { "\"$it\"" } ?: "null"}}"""

    fun submitResponse(accepted: Boolean = true, duplicate: Boolean = false, reason: String? = null, unlocked: Boolean = true) =
        """{"accepted":$accepted,"duplicate":$duplicate,"puzzleId":"1234","score":{"points":60,"summary":"3/6"},""" +
            """"chatUnlocked":$unlocked,"reason":${reason?.let { "\"$it\"" } ?: "null"}}"""

    fun todayResults(vararg gameIds: String) = "[" + gameIds.joinToString(",") {
        """{"gameId":"$it","puzzleId":"1","score":null,"submittedAt":"2026-12-11T08:00:00Z"}"""
    } + "]"
}
