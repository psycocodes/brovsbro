package com.brovsbro.app.data.model

/**
 * Client-side models. These mirror what we *expect* from the backend; Kai owns the
 * real contract (docs/handouts/backend.md). Rename/reshape to match it when it lands.
 */

/** How the app knows a game is finished. Decided per game by backend config. */
enum class CompletionSignal {
    /** The game has a Share button; we capture its text (navigator.share / clipboard). */
    SHARE_TEXT,

    /** No usable share output; player confirms manually (weakest signal). */
    MANUAL,
}

data class Game(
    val id: String,
    val name: String,
    val url: String,
    val requiresAccount: Boolean,
    val completion: CompletionSignal,
)

data class GroupSummary(
    val id: String,
    val name: String,
    val memberCount: Int,
    val gameIds: List<String>,
    val isClan: Boolean,
)

data class LeaderboardEntry(
    val rank: Int,
    val displayName: String,
    val points: Int,
    val streakDays: Int,
)

enum class CaptureSource {
    WEB_SHARE,
    CLIPBOARD,
    MANUAL,

    /** Text shared into the app from another app (Android share sheet), e.g. from a Custom Tab. */
    SHARE_INTENT,

    /** Text the player pasted/read from the clipboard via the "Paste result" flow. */
    PASTE,
}

/** Raw result captured on device. Parsing and scoring happen on the backend. */
data class CapturedResult(
    val gameId: String,
    val text: String,
    val source: CaptureSource,
    val capturedAtMillis: Long,
)
