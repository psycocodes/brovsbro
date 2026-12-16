package com.brovsbro.app.ui.navigation

import com.brovsbro.app.data.model.CaptureSource

object Routes {
    const val SIGN_IN = "sign-in"
    const val TODAY = "today"
    const val PROFILE = "profile"
    const val GROUPS = "groups"
    const val LEADERBOARD = "leaderboard"

    const val ARG_GAME_ID = "gameId"
    const val GAME = "game/{$ARG_GAME_ID}"
    const val CHAT = "chat/{$ARG_GAME_ID}"

    const val ARG_SOURCE = "source"
    const val ARG_TEXT = "text"
    const val SUBMIT_RESULT = "submit-result?$ARG_SOURCE={$ARG_SOURCE}&$ARG_TEXT={$ARG_TEXT}"

    /** [encodedText] must already be URI-encoded (see `openSubmitResult`). */
    fun submitResult(encodedText: String, source: CaptureSource) =
        "submit-result?$ARG_SOURCE=${source.name}&$ARG_TEXT=$encodedText"

    // Distinct prefixes so "group-create" can never be read as a {groupId}.
    const val ARG_GROUP_ID = "groupId"
    const val GROUP_CREATE = "group-create"
    const val ARG_INVITE_CODE = "code"
    /** Optional [ARG_INVITE_CODE] prefills the code (invite links). Navigate with [groupJoin]. */
    const val GROUP_JOIN = "group-join?$ARG_INVITE_CODE={$ARG_INVITE_CODE}"

    /** [inviteCode] must be a normalized invite code (letters and digits only), so it needs no URI encoding. */
    fun groupJoin(inviteCode: String = "") = "group-join?$ARG_INVITE_CODE=$inviteCode"
    const val GROUP_DETAIL = "group/{$ARG_GROUP_ID}"

    fun groupDetail(groupId: String) = "group/$groupId"

    fun game(gameId: String) = "game/$gameId"
    fun chat(gameId: String) = "chat/$gameId"

    /** Destinations that show the bottom bar. */
    val topLevel = setOf(TODAY, GROUPS, LEADERBOARD)
}
