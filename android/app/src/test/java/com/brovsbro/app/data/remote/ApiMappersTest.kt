package com.brovsbro.app.data.remote

import com.brovsbro.app.data.model.CaptureSource
import com.brovsbro.app.data.model.CapturedResult
import com.brovsbro.app.data.model.ChatScope
import com.brovsbro.app.data.model.CompletionSignal
import com.brovsbro.app.data.model.Period
import java.time.Instant
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Wire JSON (shapes copied from the OpenAPI spec) to DTOs to domain models. */
class ApiMappersTest {
    private inline fun <reified T> decode(json: String): T = ApiJson.decodeFromString(json)

    private val me = Fixtures.USER_ID
    private val g = Fixtures.GROUP_ID

    @Test
    fun `timestamps become epoch millis`() {
        val expected = Instant.parse("2026-12-11T10:15:30.123Z").toEpochMilli()
        assertEquals(expected, parseIsoMillis("2026-12-11T10:15:30.123Z"))
        assertEquals(expected, parseIsoMillis("2026-12-11T15:45:30.123+05:30"))
        assertEquals(Instant.parse("2026-12-11T10:15:30Z").toEpochMilli(), parseIsoMillis("2026-12-11T10:15:30Z"))
    }

    @Test
    fun `auth session and user`() {
        val s = decode<AuthSessionDto>("""{"token":"bvb_abc","user":${Fixtures.user}}""").toDomain()
        assertEquals("bvb_abc", s.token)
        assertEquals(me, s.user.id)
        assertEquals("aarav", s.user.displayName)
        assertEquals(3, s.user.streakDays)
        assertEquals(120, s.user.totalPoints)
    }

    @Test
    fun `unknown fields are ignored and requests omit nulls`() {
        val u = decode<UserDto>("""{"id":"1","email":"a@b.co","displayName":"x","timezone":"Asia/Kolkata","streakDays":0,"totalPoints":0,"future":1}""")
        assertEquals("Asia/Kolkata", u.timezone)
        assertEquals("""{"timezone":"Asia/Kolkata"}""", ApiJson.encodeToString(UpdateMeRequest(timezone = "Asia/Kolkata")))
        assertEquals("""{"name":"n"}""", ApiJson.encodeToString(UpdateGroupRequest(name = "n")))
    }

    @Test
    fun `games`() {
        val games = decode<List<GameDto>>(
            """[{"id":"wordle","name":"Wordle","url":"https://x.test/w","requiresAccount":false,"completion":"SHARE_TEXT","resetRule":{"type":"LOCAL_MIDNIGHT"}},
               {"id":"mini","name":"Mini","url":"https://x.test/m","requiresAccount":true,"completion":"MANUAL","resetRule":{"type":"UTC_AT","time":"08:00"}},
               {"id":"new","name":"New","url":"https://x.test/n","requiresAccount":false,"completion":"SOMETHING_NEW","resetRule":{"type":"LOCAL_MIDNIGHT"}}]""",
        ).map { it.toDomain() }
        assertEquals(CompletionSignal.SHARE_TEXT, games[0].completion)
        assertEquals(CompletionSignal.MANUAL, games[1].completion)
        assertTrue(games[1].requiresAccount)
        // An unknown signal degrades to the weakest one instead of failing the whole catalog.
        assertEquals(CompletionSignal.MANUAL, games[2].completion)
    }

    @Test
    fun `group detail marks me and the creator`() {
        val json = """{"id":"$g","name":"Hostel","memberCount":2,"gameIds":["wordle","globle"],"isClan":true,
            "inviteCode":"K7M2QX9A","createdBy":"$me","createdAt":"2026-12-01T00:00:00Z",
            "members":[{"userId":"$me","displayName":"aarav","isCreator":true,"joinedAt":"2026-12-01T00:00:00Z","doneToday":2},
                       {"userId":"u2","displayName":"mira","isCreator":false,"joinedAt":"2026-12-02T00:00:00Z","doneToday":0}]}"""
        val dto = decode<GroupDto>(json)

        val asCreator = dto.toDomain(me)
        assertTrue(asCreator.createdByMe)
        assertEquals(listOf(true, false), asCreator.members.map { it.isMe })
        assertEquals(listOf(true, false), asCreator.members.map { it.isCreator })
        assertEquals("K7M2QX9A", asCreator.inviteCode)
        assertTrue(asCreator.isClan)
        assertEquals(listOf<Int?>(2, 0), asCreator.members.map { it.doneToday })

        val asMember = dto.toDomain("u2")
        assertFalse(asMember.createdByMe)
        assertEquals(listOf(false, true), asMember.members.map { it.isMe })
        assertFalse(dto.toDomain(null).createdByMe)
    }

    @Test
    fun `group summary and today entry`() {
        val s = decode<GroupSummaryDto>("""{"id":"$g","name":"Hostel","memberCount":4,"gameIds":["wordle"],"isClan":false}""").toDomain()
        assertEquals(4, s.memberCount)
        assertEquals(listOf("wordle"), s.gameIds)

        val t = decode<GroupTodayEntryDto>("""{"gameId":"wordle","done":true,"membersDone":3,"membersTotal":4,"bonusActive":true}""").toDomain()
        assertTrue(t.done)
        assertEquals(3, t.membersDone)
        assertEquals(4, t.membersTotal)
        assertTrue(t.bonusActive)
    }

    @Test
    fun `submit request carries every captured field`() {
        for (source in CaptureSource.entries) {
            val request = CapturedResult("wordle", "Wordle 1 3/6", source, 1_765_000_000_000).toRequest("Asia/Kolkata")
            val json = ApiJson.encodeToString(request).let { Json.parseToJsonElement(it).jsonObject }
            assertEquals(setOf("gameId", "text", "source", "capturedAt", "timezone"), json.keys)
            assertEquals(source.name, (json["source"] as kotlinx.serialization.json.JsonPrimitive).content)
        }
        val noZone = ApiJson.encodeToString(CapturedResult("wordle", "x", CaptureSource.PASTE, 5).toRequest(null))
        assertFalse(noZone.contains("timezone"))
    }

    @Test
    fun `submit response including a score with free-form detail`() {
        val r = decode<SubmitResultResponseDto>(
            """{"accepted":true,"duplicate":false,"puzzleId":"1234","score":{"points":60,"summary":"3/6","detail":{"guesses":3}},"chatUnlocked":true,"reason":null}""",
        )
        assertTrue(r.accepted)
        assertEquals("3/6", r.score?.summary)
        assertTrue(r.score?.detail is JsonObject)

        val rejected = decode<SubmitResultResponseDto>(
            """{"accepted":false,"duplicate":false,"puzzleId":null,"score":null,"chatUnlocked":false,"reason":"WRONG_PUZZLE"}""",
        )
        assertFalse(rejected.accepted)
        assertEquals("WRONG_PUZZLE", rejected.reason)
        assertNull(rejected.score)
    }

    @Test
    fun `today results`() {
        val list = decode<List<TodayResultDto>>(Fixtures.todayResults("wordle", "globle"))
        assertEquals(listOf("wordle", "globle"), list.map { it.gameId })
    }

    @Test
    fun `player leaderboard keeps me outside the page`() {
        val dto = decode<PlayerLeaderboardDto>(
            """{"period":"week","entries":[{"rank":1,"userId":"u1","displayName":"a","points":90,"streakDays":4}],
               "me":{"rank":57,"userId":"$me","displayName":"aarav","points":3,"streakDays":1}}""",
        )
        val board = dto.toDomain(Period.ALL)
        assertEquals(Period.WEEK, board.period)
        assertEquals(1, board.entries.size)
        assertEquals(57, board.me?.rank)
        assertNull(decode<PlayerLeaderboardDto>("""{"period":"all","entries":[],"me":null}""").toDomain(Period.ALL).me)
    }

    @Test
    fun `clan leaderboard has isMine per entry and a pinned me`() {
        val entry = """{"rank":%d,"groupId":"%s","name":"c","memberCount":5,"points":10,"streakDays":2,"isMine":%b}"""
        val dto = decode<ClanLeaderboardDto>(
            """{"period":"day","entries":[${entry.format(1, "g1", false)},${entry.format(2, "g2", true)}],"me":${entry.format(2, "g2", true)}}""",
        )
        val board = dto.toDomain(Period.ALL)
        assertEquals(Period.DAY, board.period)
        assertEquals(listOf(false, true), board.entries.map { it.isMine })
        assertEquals("g2", board.me?.groupId)
        assertEquals(2, board.me?.rank)
        assertTrue(board.me?.isMine == true)
        assertNull(decode<ClanLeaderboardDto>("""{"period":"all","entries":[],"me":null}""").toDomain(Period.ALL).me)
    }

    @Test
    fun `chat message and page`() {
        val m = decode<ChatMessageDto>(Fixtures.chatMessage).toDomain()
        assertEquals("101", m.id)
        assertEquals(ChatScope.GROUP, m.scope)
        assertEquals(g, m.groupId)
        assertEquals(Instant.parse("2026-12-11T10:15:30.123Z").toEpochMilli(), m.createdAtMillis)

        val page = decode<ChatPageDto>(Fixtures.chatPage(listOf(5, 4), nextBefore = "4")).toDomain()
        // Newest first, exactly as on the wire.
        assertEquals(listOf("5", "4"), page.messages.map { it.id })
        assertEquals("4", page.nextBefore)
        assertEquals(ChatScope.GLOBAL, page.messages.first().scope)
        assertNull(page.messages.first().groupId)
        assertNull(decode<ChatPageDto>(Fixtures.chatPage(emptyList(), null)).toDomain().nextBefore)
    }

    @Test
    fun `websocket frames encode with a type discriminator`() {
        assertEquals("""{"type":"auth","token":"t"}""", ApiJson.encodeToString<WsClientFrame>(WsAuth("t")))
        assertEquals(
            """{"type":"subscribe","ref":"1","gameId":"wordle","scope":"group","groupId":"$g"}""",
            ApiJson.encodeToString<WsClientFrame>(WsSubscribe("1", "wordle", "group", g)),
        )
        assertEquals(
            """{"type":"subscribe","gameId":"wordle","scope":"global"}""",
            ApiJson.encodeToString<WsClientFrame>(WsSubscribe(null, "wordle", "global")),
        )
        assertEquals("""{"type":"ping"}""", ApiJson.encodeToString<WsClientFrame>(WsPing))
    }

    @Test
    fun `websocket frames decode`() {
        assertEquals(WsReady(me), ApiJson.decodeFromString<WsServerFrame>("""{"type":"ready","userId":"$me"}"""))
        assertEquals(WsPong, ApiJson.decodeFromString<WsServerFrame>("""{"type":"pong"}"""))
        assertEquals(WsChatUnlocked("wordle"), ApiJson.decodeFromString<WsServerFrame>("""{"type":"chat_unlocked","gameId":"wordle"}"""))
        val sub = ApiJson.decodeFromString<WsServerFrame>("""{"type":"subscribed","ref":"1","gameId":"wordle","scope":"global","groupId":null}""")
        assertEquals(WsSubscribed("1", "wordle", "global", null), sub)
        val err = ApiJson.decodeFromString<WsServerFrame>("""{"type":"error","ref":"1","error":{"code":"CHAT_LOCKED","message":"no"}}""")
        assertEquals("CHAT_LOCKED", (err as WsError).error.code)
        val msg = ApiJson.decodeFromString<WsServerFrame>("""{"type":"message","message":${Fixtures.chatMessage}}""")
        assertEquals("gg", (msg as WsMessage).message.text)
    }
}
