package com.brovsbro.app.data.model

/** Typed failures for `POST /results`; real API repos map HTTP errors and rejections onto these. */
sealed class ResultException(message: String) : Exception(message) {
    /** The server read the request but did not count the result (`accepted: false`). [reason] is the wire value. */
    class Rejected(val reason: String?) : ResultException(
        when (reason) {
            "WRONG_GAME" -> "That text looks like a different game's result"
            "WRONG_PUZZLE" -> "That is not today's puzzle"
            "UNPARSEABLE" -> "Couldn't read that result"
            else -> "The result was not accepted"
        },
    )

    /** 400 `VALIDATION_ERROR` (unknown game, text too long, ...). */
    class Invalid : ResultException("The result was rejected")

    class NotSignedIn : ResultException("Not signed in")

    class Network : ResultException("Network error")
}

/** The game catalog could not be loaded. */
class GameException : Exception("Could not load the game list")
