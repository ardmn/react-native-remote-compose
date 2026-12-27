package com.remotecompose

import com.remotecompose.contract.ErrorCode
import com.remotecompose.contract.ErrorEvent
import com.remotecompose.contract.Theme
import ee.schimke.composeai.rcplayer.compose.RcTypefaceLoader
import ee.schimke.composeai.rcplayer.protocol.RcDocument
import ee.schimke.composeai.rcplayer.protocol.RcHeader
import ee.schimke.composeai.rcplayer.protocol.RcVersion
import ee.schimke.composeai.rcplayer.runtime.RcDocumentCapabilities
import ee.schimke.composeai.rcplayer.runtime.RcPlayerEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** A document that cannot be drawn whole reports it to JS once, whatever happens while it plays. */
class PlaybackFailuresSpaceTest {
    private val content = PlayerContent(RcTypefaceLoader.Default)
    private val first = DocumentSource.Base64("first")
    private val second = DocumentSource.Base64("second")

    @Test
    fun `a failure is a document error with the player's reason`() {
        show(first)

        assertEquals(
            ErrorEvent(code = ErrorCode.DOCUMENT, message = "The document was drawn incompletely: too many operations"),
            fail("too many operations")
        )
    }

    @Test
    fun `a later failure of the document is not reported`() {
        show(first)
        fail()

        assertNull(fail())
        assertNull(fail("unknown shader"))
    }

    @Test
    fun `other events are not errors and do not hide a later failure`() {
        show(first)

        assertNull(content.errorFor(RcPlayerEvent.HostAction(1)))
        assertNull(content.errorFor(RcPlayerEvent.DebugMessage("trace", 1f, 0)))
        assertEquals(ErrorCode.DOCUMENT, fail()?.code)
    }

    @Test
    fun `a theme change does not report the failure again`() {
        show(first)
        fail()

        content.setTheme(Theme.DARK)

        assertNull(fail())
    }

    @Test
    fun `the same document prepared again does not report the failure again`() {
        show(first)
        fail()

        show(first)
        assertNull(fail())

        content.show(prepared = null, source = first)
        show(first)
        assertNull(fail())
    }

    @Test
    fun `each other document reports its own failure`() {
        show(first)
        fail()

        show(second)
        assertEquals(ErrorCode.DOCUMENT, fail()?.code)

        show(first)
        assertEquals(ErrorCode.DOCUMENT, fail()?.code)
    }

    @Test
    fun `a document shown again after none reports its failure`() {
        show(first)
        fail()

        content.show(prepared = null, source = null)
        show(first)

        assertEquals(ErrorCode.DOCUMENT, fail()?.code)
    }

    private fun fail(reason: String = "too many operations"): ErrorEvent? =
        content.errorFor(RcPlayerEvent.PlaybackFailure(reason))

    private fun show(source: DocumentSource) {
        val document = RcDocument(header = RcHeader(RcVersion(1, 1, 0)), operations = emptyList())
        val prepared =
            PreparedDocument(
                document = document,
                capabilities = RcDocumentCapabilities(emptyMap(), emptySet()),
                byteLength = 0,
                loadNanos = 0,
                decodeNanos = 0
            )
        content.show(prepared, source)
    }
}
