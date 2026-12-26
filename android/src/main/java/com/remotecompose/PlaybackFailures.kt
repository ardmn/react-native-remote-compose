package com.remotecompose

import com.remotecompose.contract.ErrorCode
import com.remotecompose.contract.ErrorEvent
import ee.schimke.composeai.rcplayer.runtime.RcPlayerEvent

/** Turns the player's failures to draw a whole frame into one `onRemoteError` per document. */
internal class PlaybackFailures {
    /** The player repeats a failure on every frame; only the first one of a document is reported. */
    private var reported = false

    fun documentChanged() {
        reported = false
    }

    /** The error to emit for [event], or null for any other event and for a repeated failure. */
    fun errorFor(event: RcPlayerEvent): ErrorEvent? {
        if (event !is RcPlayerEvent.PlaybackFailure || reported) return null
        reported = true
        return ErrorEvent(code = ErrorCode.DOCUMENT, message = "The document was drawn incompletely: ${event.reason}")
    }
}
