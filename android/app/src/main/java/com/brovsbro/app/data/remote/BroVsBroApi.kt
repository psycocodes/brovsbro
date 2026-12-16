package com.brovsbro.app.data.remote

import java.util.concurrent.TimeUnit
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.Headers
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query

/**
 * The REST surface of `backend/api/openapi.yaml`, one method per operation. Non-2xx answers throw
 * `HttpException`; call through [apiCall]. Paths are relative to the base URL.
 */
interface BroVsBroApi {
    @Headers("$NO_AUTH_HEADER: 1")
    @POST("auth/start")
    suspend fun startLogin(@Body body: StartLoginRequest)

    @Headers("$NO_AUTH_HEADER: 1")
    @POST("auth/verify")
    suspend fun verifyLogin(@Body body: VerifyLoginRequest): AuthSessionDto

    /** Google id token in, same session shape as [verifyLogin]. */
    @Headers("$NO_AUTH_HEADER: 1")
    @POST("auth/google")
    suspend fun googleLogin(@Body body: GoogleLoginRequest): AuthSessionDto

    /** [authorization] is passed explicitly because the local session is already cleared when this runs. */
    @POST("auth/logout")
    suspend fun logout(@Header("Authorization") authorization: String)

    @GET("me")
    suspend fun getMe(): UserDto

    @PATCH("me")
    suspend fun updateMe(@Body body: UpdateMeRequest): UserDto

    @Headers("$NO_AUTH_HEADER: 1")
    @GET("games")
    suspend fun listGames(): List<GameDto>

    @GET("groups")
    suspend fun listMyGroups(): List<GroupSummaryDto>

    @POST("groups")
    suspend fun createGroup(@Body body: CreateGroupRequest): GroupDto

    @POST("groups/join")
    suspend fun joinGroup(@Body body: JoinGroupRequest): GroupDto

    @GET("groups/{id}")
    suspend fun getGroup(@Path("id") id: String): GroupDto

    @PATCH("groups/{id}")
    suspend fun updateGroup(@Path("id") id: String, @Body body: UpdateGroupRequest): GroupDto

    /** 204 with no body. */
    @POST("groups/{id}/leave")
    suspend fun leaveGroup(@Path("id") id: String)

    @GET("groups/{id}/today")
    suspend fun getGroupToday(@Path("id") id: String): List<GroupTodayEntryDto>

    @GET("groups/{id}/leaderboard")
    suspend fun getGroupLeaderboard(@Path("id") id: String, @Query("period") period: String): PlayerLeaderboardDto

    @POST("results")
    suspend fun submitResult(@Body body: SubmitResultRequest): SubmitResultResponseDto

    @GET("results/today")
    suspend fun listTodayResults(@Query("timezone") timezone: String?): List<TodayResultDto>

    @GET("leaderboards/players")
    suspend fun getPlayerLeaderboard(
        @Query("period") period: String,
        @Query("limit") limit: Int,
        @Query("offset") offset: Int,
    ): PlayerLeaderboardDto

    @GET("leaderboards/clans")
    suspend fun getClanLeaderboard(
        @Query("period") period: String,
        @Query("limit") limit: Int,
        @Query("offset") offset: Int,
    ): ClanLeaderboardDto

    @GET("chat/{gameId}/{scope}")
    suspend fun listChatMessages(
        @Path("gameId") gameId: String,
        @Path("scope") scope: String,
        @Query("groupId") groupId: String?,
        @Query("before") before: String?,
        @Query("limit") limit: Int?,
    ): ChatPageDto

    @POST("chat/{gameId}/{scope}")
    suspend fun postChatMessage(
        @Path("gameId") gameId: String,
        @Path("scope") scope: String,
        @Query("groupId") groupId: String?,
        @Body body: PostChatMessageRequest,
    ): ChatMessageDto
}

/** Builds the OkHttp client and Retrofit service from a base URL such as `http://10.0.2.2:3000`. */
object ApiClient {
    /** The shared HTTP client: bearer token + 401 handling via [AuthInterceptor], sane timeouts. */
    fun okHttpClient(
        tokenProvider: () -> String?,
        onUnauthorized: (token: String) -> Unit,
    ): OkHttpClient = OkHttpClient.Builder()
        .addInterceptor(AuthInterceptor(tokenProvider, onUnauthorized))
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .build()

    fun create(baseUrl: String, client: OkHttpClient): BroVsBroApi =
        Retrofit.Builder()
            // Retrofit needs a trailing slash so relative paths resolve under the base.
            .baseUrl(baseUrl.trimEnd('/') + "/")
            .client(client)
            .addConverterFactory(ApiJson.asConverterFactory("application/json; charset=UTF-8".toMediaType()))
            .build()
            .create(BroVsBroApi::class.java)
}
