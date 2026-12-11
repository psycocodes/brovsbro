package com.brovsbro.app.data.remote

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * `GET /chat/ws` frames (`WsClientMessage` / `WsServerMessage`): JSON text frames discriminated by
 * `type`. [ApiJson] writes the discriminator from the `@SerialName`s below.
 */

@Serializable
sealed interface WsClientFrame

@Serializable
@SerialName("auth")
data class WsAuth(val token: String) : WsClientFrame

@Serializable
@SerialName("subscribe")
data class WsSubscribe(
    /** Echoed in the matching `subscribed` or `error` frame. */
    val ref: String? = null,
    val gameId: String,
    val scope: String,
    val groupId: String? = null,
) : WsClientFrame

@Serializable
@SerialName("unsubscribe")
data class WsUnsubscribe(
    val gameId: String,
    val scope: String,
    val groupId: String? = null,
) : WsClientFrame

@Serializable
@SerialName("ping")
data object WsPing : WsClientFrame

@Serializable
sealed interface WsServerFrame

@Serializable
@SerialName("ready")
data class WsReady(val userId: String) : WsServerFrame

@Serializable
@SerialName("subscribed")
data class WsSubscribed(
    val ref: String? = null,
    val gameId: String,
    val scope: String,
    val groupId: String? = null,
) : WsServerFrame

@Serializable
@SerialName("unsubscribed")
data class WsUnsubscribed(
    val gameId: String,
    val scope: String,
    val groupId: String? = null,
) : WsServerFrame

@Serializable
@SerialName("message")
data class WsMessage(val message: ChatMessageDto) : WsServerFrame

@Serializable
@SerialName("chat_unlocked")
data class WsChatUnlocked(val gameId: String) : WsServerFrame

@Serializable
@SerialName("error")
data class WsError(val ref: String? = null, val error: ErrorBody) : WsServerFrame

@Serializable
@SerialName("pong")
data object WsPong : WsServerFrame
