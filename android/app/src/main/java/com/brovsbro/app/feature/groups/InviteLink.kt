package com.brovsbro.app.feature.groups

import com.brovsbro.app.data.model.normalizeInviteCode
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow

/** The custom scheme the backend's `/join/:code` page links to: `brovsbro://join/{CODE}`. */
const val INVITE_LINK_SCHEME = "brovsbro"
const val INVITE_LINK_HOST = "join"

/**
 * The invite code in a `brovsbro://join/{CODE}` link, normalized; null for any other link.
 * Takes the URI's parts so it stays a plain JVM function (unit tested).
 */
fun inviteCodeFromLink(scheme: String?, host: String?, pathSegments: List<String>): String? {
    if (!scheme.equals(INVITE_LINK_SCHEME, ignoreCase = true) || !host.equals(INVITE_LINK_HOST, ignoreCase = true)) return null
    return pathSegments.firstOrNull()?.let(::normalizeInviteCode)?.takeIf { it.isNotEmpty() }
}

/**
 * Hand-off from [com.brovsbro.app.MainActivity] (invite links) to the nav host, same idea as
 * `IncomingResultInbox`: buffered, so a link that launches the app cold is delivered once the nav
 * host is collecting (which it only does while signed in).
 */
class IncomingInviteInbox {
    private val channel = Channel<String>(Channel.BUFFERED)

    /** Normalized invite codes. */
    val events: Flow<String> = channel.receiveAsFlow()

    fun post(inviteCode: String) {
        channel.trySend(inviteCode)
    }
}
