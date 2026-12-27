package com.remotecompose

import com.remotecompose.contract.ErrorCode
import com.remotecompose.contract.ErrorEvent
import com.remotecompose.contract.Theme
import ee.schimke.composeai.rcplayer.compose.RcComposeSupportIssue
import ee.schimke.composeai.rcplayer.compose.RcComposeSupportReport
import ee.schimke.composeai.rcplayer.compose.RcComposeSupportSeverity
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
    private val first = preparedDocument(byteLength = 1)
    private val second = preparedDocument(byteLength = 2)

    /** Has an operation that the player knows but cannot draw, which only `lenient` allows. */
    private val incomplete =
        preparedDocument(
            byteLength = 3,
            RcComposeSupportIssue(0, "DrawTextOnCircle", "not drawn", RcComposeSupportSeverity.SKIPPABLE)
        )
    private val refusal =
        ErrorEvent(
            code = ErrorCode.DOCUMENT,
            message = "Document is not renderable by the CMP player: DrawTextOnCircle[0]: not drawn"
        )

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
    fun `a change of lenient does not report the failure again`() {
        show(first)
        fail()

        content.check(lenient = true)
        assertNull(fail())

        content.check(lenient = false)
        assertNull(fail())
    }

    @Test
    fun `a refused document is shown once lenient allows it, without a new load`() {
        content.load(incomplete)

        assertEquals(refusal, content.check(lenient = false))
        assertEquals(incomplete.loadEvent(), content.check(lenient = true))
        assertEquals(refusal, content.check(lenient = false))
    }

    @Test
    fun `a failure is not reported again after the document was refused in between`() {
        content.load(incomplete)
        content.check(lenient = true)
        fail()

        content.check(lenient = false)
        content.check(lenient = true)

        assertNull(fail())
    }

    @Test
    fun `a new load reports its own failure, whatever it holds`() {
        show(first)
        fail()

        show(second)
        assertEquals(ErrorCode.DOCUMENT, fail()?.code)

        show(second)
        assertEquals(ErrorCode.DOCUMENT, fail()?.code)
    }

    @Test
    fun `nothing is shown or reported once no document is loaded`() {
        show(first)

        content.load(null)

        assertNull(content.check(lenient = true))
    }

    private fun fail(reason: String = "too many operations"): ErrorEvent? =
        content.errorFor(RcPlayerEvent.PlaybackFailure(reason))

    private fun show(document: PreparedDocument) {
        content.load(document)
        assertEquals(document.loadEvent(), content.check(lenient = false))
    }

    /** The byte length tells the documents' load events apart. */
    private fun preparedDocument(byteLength: Int, vararg issues: RcComposeSupportIssue) = PreparedDocument(
        document = RcDocument(header = RcHeader(RcVersion(1, 1, 0)), operations = emptyList()),
        capabilities = RcDocumentCapabilities(emptyMap(), emptySet()),
        support = RcComposeSupportReport(issues.toList()),
        byteLength = byteLength,
        loadNanos = 0,
        decodeNanos = 0
    )
}
