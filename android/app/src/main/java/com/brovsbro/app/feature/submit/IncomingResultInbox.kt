package com.brovsbro.app.feature.submit

import com.brovsbro.app.data.model.CaptureSource
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow

/** Result text that reached the app from outside (share sheet or paste) and wants the submit screen. */
data class IncomingResult(val text: String, val source: CaptureSource)

/**
 * Hand-off from [com.brovsbro.app.MainActivity] (share intents) to the nav host. Buffered, so a
 * share that launches the app cold is delivered once the nav host starts collecting.
 */
class IncomingResultInbox {
    private val channel = Channel<IncomingResult>(Channel.BUFFERED)

    val events: Flow<IncomingResult> = channel.receiveAsFlow()

    fun post(result: IncomingResult) {
        channel.trySend(result)
    }
}
