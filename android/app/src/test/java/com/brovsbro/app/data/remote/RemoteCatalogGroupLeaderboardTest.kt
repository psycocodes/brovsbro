package com.brovsbro.app.data.remote

import com.brovsbro.app.data.model.GameException
import com.brovsbro.app.data.model.GroupException
import com.brovsbro.app.data.model.LeaderboardException
import com.brovsbro.app.data.model.Period
import com.brovsbro.app.data.model.Session
import com.brovsbro.app.data.model.User
import com.brovsbro.app.data.repository.AuthRepository
import com.brovsbro.app.testutil.expectThrows
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Request shapes (paths, queries, bodies) and mapping for games, groups and leaderboards. */
class RemoteCatalogGroupLeaderboardTest {
    private val rig = ApiTestRig()
    private val me = Fixtures.USER_ID
    private val g = Fixtures.GROUP_ID

    /** Only `session` matters to the group repository. */
    private val auth = object : AuthRepository {
        override val session: StateFlow<Session?> = MutableStateFlow(Session("t", User(me, "a@b.co", "aarav", 0, 0)))
        override val sessionRestored: StateFlow<Boolean> = MutableStateFlow(true)
        override suspend fun startSignIn(email: String) = Unit
        override suspend fun verify(email: String, code: String) = Unit
        override suspend fun signOut() = Unit
        override suspend fun me(): User = session.value!!.user
        override suspend fun updateDisplayName(name: String): User = session.value!!.user
    }

    @After
    fun tearDown() = rig.close()

    private val groupJson = """{"id":"$g","name":"Hostel","memberCount":1,"gameIds":["wordle"],"isClan":false,
        "inviteCode":"K7M2QX9A","createdBy":"$me","createdAt":"2026-12-01T00:00:00Z",
        "members":[{"userId":"$me","displayName":"aarav","isCreator":true,"joinedAt":"2026-12-01T00:00:00Z","doneToday":2}]}"""

    // ---- games -------------------------------------------------------------------------------

    @Test
    fun `the catalog is fetched once and cached`() = runBlocking {
        val games = RemoteGameRepository(rig.api)
        rig.json("""[{"id":"wordle","name":"Wordle","url":"https://x.test","requiresAccount":false,"completion":"SHARE_TEXT","resetRule":{"type":"LOCAL_MIDNIGHT"}}]""")

        assertEquals(listOf("wordle"), games.games().map { it.id })
        assertNotNull(games.game("wordle"))
        assertNull(games.game("nope"))
        assertEquals(1, rig.server.requestCount)
        assertNull(rig.request().headers["Authorization"])
    }

    @Test
    fun `a failed catalog load is not cached`() = runBlocking {
        val games = RemoteGameRepository(rig.api)
        rig.apiError(500, "INTERNAL")
        expectThrows<GameException> { games.games() }
        rig.json("[]")
        assertTrue(games.games().isEmpty())
    }

    // ---- groups ------------------------------------------------------------------------------

    @Test
    fun `group calls hit the right endpoints and map`() = runBlocking {
        val groups = RemoteGroupRepository(rig.api, auth)

        rig.json("""[{"id":"$g","name":"Hostel","memberCount":3,"gameIds":["wordle"],"isClan":true}]""")
        assertEquals(3, groups.myGroups().single().memberCount)
        assertEquals("/groups", rig.request().url.encodedPath)

        rig.json(groupJson, code = 201)
        val created = groups.create("  Hostel ", listOf("wordle", "wordle"))
        assertTrue(created.createdByMe)
        val post = rig.request()
        assertEquals("""{"name":"Hostel","gameIds":["wordle"]}""", post.body!!.utf8())

        rig.json(groupJson)
        assertEquals("K7M2QX9A", groups.join("k7m2-qx9a").inviteCode)
        assertEquals("""{"inviteCode":"K7M2QX9A"}""", rig.request().body!!.utf8())

        rig.json(groupJson)
        assertTrue(groups.detail(g).members.single().isMe)
        assertEquals("/groups/$g", rig.request().url.encodedPath)

        rig.json("""[{"gameId":"wordle","done":false,"membersDone":1,"membersTotal":3,"bonusActive":false}]""")
        assertEquals(3, groups.today(g).single().membersTotal)
        assertEquals("/groups/$g/today", rig.request().url.encodedPath)

        rig.json(groupJson)
        groups.update(g, name = "New", isClan = true)
        val patch = rig.request()
        assertEquals("PATCH", patch.method)
        assertEquals("""{"name":"New","isClan":true}""", patch.body!!.utf8())
    }

    @Test
    fun `leave posts to the leave endpoint and accepts 204`() = runBlocking {
        val groups = RemoteGroupRepository(rig.api, auth)
        rig.noContent()
        groups.leave(g)
        val req = rig.request()
        assertEquals("POST", req.method)
        assertEquals("/groups/$g/leave", req.url.encodedPath)
    }

    @Test
    fun `group validation and errors`() = runBlocking {
        val groups = RemoteGroupRepository(rig.api, auth)
        expectThrows<GroupException.InvalidName> { groups.create("   ", listOf("wordle")) }
        expectThrows<GroupException.NoGames> { groups.create("x", emptyList()) }
        expectThrows<GroupException.InvalidInviteCode> { groups.join(" - ") }
        assertEquals(0, rig.server.requestCount)

        rig.apiError(404, "NOT_FOUND")
        expectThrows<GroupException.InvalidInviteCode> { groups.join("ZZZZ") }
        rig.apiError(403, "FORBIDDEN")
        expectThrows<GroupException.NotCreator> { groups.update(g, isClan = true) }
        rig.apiError(404, "NOT_FOUND")
        expectThrows<GroupException.NotFound> { groups.detail(g) }
        rig.apiError(404, "NOT_FOUND")
        expectThrows<GroupException.NotFound> { groups.leave(g) }
        rig.apiError(403, "FORBIDDEN")
        expectThrows<GroupException.CreatorCannotLeave> { groups.leave(g) }
        Unit
    }

    // ---- leaderboards ------------------------------------------------------------------------

    @Test
    fun `leaderboard calls pass period, limit and offset`() = runBlocking {
        val boards = RemoteLeaderboardRepository(rig.api)

        rig.json("""{"period":"week","entries":[{"rank":1,"userId":"u","displayName":"a","points":9,"streakDays":1}],"me":null}""")
        assertEquals(1, boards.players(Period.WEEK, limit = 10, offset = 20).entries.size)
        val players = rig.request()
        assertEquals("/leaderboards/players", players.url.encodedPath)
        assertEquals("week", players.url.queryParameter("period"))
        assertEquals("10", players.url.queryParameter("limit"))
        assertEquals("20", players.url.queryParameter("offset"))

        rig.json(
            """{"period":"all","entries":[{"rank":1,"groupId":"$g","name":"c","memberCount":2,"points":5,"streakDays":0,"isMine":true}],
                "me":{"rank":1,"groupId":"$g","name":"c","memberCount":2,"points":5,"streakDays":0,"isMine":true}}""",
        )
        val clans = boards.clans(Period.ALL)
        assertTrue(clans.entries.single().isMine)
        assertEquals(g, clans.me?.groupId)
        val clanRequest = rig.request()
        assertEquals("/leaderboards/clans", clanRequest.url.encodedPath)
        assertEquals("50", clanRequest.url.queryParameter("limit"))
        assertEquals("0", clanRequest.url.queryParameter("offset"))

        rig.json("""{"period":"day","entries":[],"me":null}""")
        boards.groupBoard(g, Period.DAY)
        val group = rig.request()
        assertEquals("/groups/$g/leaderboard", group.url.encodedPath)
        assertEquals("day", group.url.queryParameter("period"))
    }

    @Test
    fun `leaderboard errors`() = runBlocking {
        val boards = RemoteLeaderboardRepository(rig.api)
        rig.apiError(404, "NOT_FOUND")
        expectThrows<LeaderboardException.NotFound> { boards.groupBoard(g, Period.ALL) }
        rig.apiError(500, "INTERNAL")
        expectThrows<LeaderboardException.Network> { boards.players(Period.ALL) }
        Unit
    }
}
