package com.remotecompose

import com.remotecompose.contract.ErrorCode
import com.remotecompose.contract.ErrorEvent
import ee.schimke.composeai.rcplayer.runtime.RcPlayerEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** A frame the player could not draw whole reaches JS as one `onRemoteError` per document. */
class PlaybackFailuresTest {
    private val failures = PlaybackFailures()

    @Test
    fun `a playback failure is a document error with the player's reason`() {
        assertEquals(
            ErrorEvent(code = ErrorCode.DOCUMENT, message = "The document was drawn incompletely: too many operations"),
            failures.errorFor(RcPlayerEvent.PlaybackFailure("too many operations"))
        )
    }

    @Test
    fun `a failure repeated on later frames is reported once`() {
        failures.errorFor(RcPlayerEvent.PlaybackFailure("too many operations"))

        assertNull(failures.errorFor(RcPlayerEvent.PlaybackFailure("too many operations")))
    }

    @Test
    fun `the next document reports its own failure`() {
        failures.errorFor(RcPlayerEvent.PlaybackFailure("too many operations"))
        failures.documentChanged()

        assertEquals(
            ErrorEvent(code = ErrorCode.DOCUMENT, message = "The document was drawn incompletely: unknown shader"),
            failures.errorFor(RcPlayerEvent.PlaybackFailure("unknown shader"))
        )
    }

    @Test
    fun `other events are not errors and do not hide a later failure`() {
        assertNull(failures.errorFor(RcPlayerEvent.HostAction(1)))
        assertNull(failures.errorFor(RcPlayerEvent.DebugMessage("trace", 1f, 0)))

        assertEquals(
            ErrorCode.DOCUMENT,
            failures.errorFor(RcPlayerEvent.PlaybackFailure("too many operations"))?.code
        )
    }
}
