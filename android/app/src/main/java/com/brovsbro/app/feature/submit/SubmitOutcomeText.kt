package com.brovsbro.app.feature.submit

import com.brovsbro.app.data.model.SubmitOutcome

/** One-line summary of a submit outcome, shared by the submit screen and the game screen. */
fun SubmitOutcome.summary(): String = when (this) {
    is SubmitOutcome.Accepted -> when {
        duplicate -> "Already submitted"
        score != null -> "Submitted · $score pts"
        else -> "Submitted"
    }
    SubmitOutcome.QueuedOffline -> "Saved — will send when you're back online"
}

/** Chat only opens once the server has counted the result. */
val SubmitOutcome.unlocksChat: Boolean
    get() = this is SubmitOutcome.Accepted && chatUnlocked
