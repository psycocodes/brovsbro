package com.brovsbro.app.ui.navigation

object Routes {
    const val SIGN_IN = "sign-in"
    const val TODAY = "today"
    const val PROFILE = "profile"
    const val GROUPS = "groups"
    const val LEADERBOARD = "leaderboard"

    const val ARG_GAME_ID = "gameId"
    const val GAME = "game/{$ARG_GAME_ID}"
    const val CHAT = "chat/{$ARG_GAME_ID}"

    fun game(gameId: String) = "game/$gameId"
    fun chat(gameId: String) = "chat/$gameId"

    /** Destinations that show the bottom bar. */
    val topLevel = setOf(TODAY, GROUPS, LEADERBOARD)
}
