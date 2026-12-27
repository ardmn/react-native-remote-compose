package com.remotecompose

import com.remotecompose.contract.ContractEvent
import com.remotecompose.contract.ErrorCode
import com.remotecompose.contract.ErrorEvent
import com.remotecompose.contract.Theme
import ee.schimke.composeai.rcplayer.compose.RcComposeSupportIssue
import ee.schimke.composeai.rcplayer.compose.RcComposeSupportSeverity
import ee.schimke.composeai.rcplayer.compose.RcTypefaceLoader
import ee.schimke.composeai.rcplayer.runtime.RcPlayerEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A document that cannot be drawn whole reports it to JS once, whatever happens while it plays. */
class PlaybackFailuresSpaceTest {
    private val content = PlayerContent(RcTypefaceLoader.Default)

    /** The props that the view has: null when a document has just been loaded. */
    private var props: RemoteComposeProps? = null
    private val first = preparedDocument(byteLength = 1)
    private val second = preparedDocument(byteLength = 2)

    /** Has an operation that the player knows but cannot draw, which only `lenient` allows. */
    private val incomplete =
        preparedDocument(
            byteLength = 3,
            RcComposeSupportIssue(0, "AddMesh2D", "not drawn", RcComposeSupportSeverity.SKIPPABLE)
        )

    /** Has an operation that no player may skip. */
    private val unknown =
        preparedDocument(
            byteLength = 4,
            RcComposeSupportIssue(0, "Unknown", "not known", RcComposeSupportSeverity.BLOCKING)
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

        check(lenient = true)
        assertNull(fail())

        check(lenient = false)
        assertNull(fail())
    }

    @Test
    fun `lenient shows and hides a document with an operation that is not drawn`() {
        load(incomplete)

        assertEquals(refusalOf("AddMesh2D"), check(lenient = false))
        assertFalse(isShown())

        assertEquals(incomplete.loadEvent(), check(lenient = true))
        assertTrue(isShown())

        assertEquals(refusalOf("AddMesh2D"), check(lenient = false))
        assertFalse(isShown())
    }

    @Test
    fun `a document that is shown already does not load again`() {
        show(first)

        assertNull(check(lenient = true))
        assertTrue(isShown())
        assertNull(check(lenient = false))
        assertTrue(isShown())
    }

    @Test
    fun `lenient does not show a document with an operation the player does not know`() {
        load(unknown)

        for (lenient in listOf(false, true)) {
            assertEquals(ErrorCode.DOCUMENT, (check(lenient) as? ErrorEvent)?.code)
            assertFalse(isShown())
        }
    }

    @Test
    fun `a new load hides the old document until it is checked`() {
        show(first)

        load(second)
        assertFalse(isShown())

        assertEquals(second.loadEvent(), check(lenient = false))
        assertTrue(isShown())
    }

    @Test
    fun `a failure is not reported again after the document was refused in between`() {
        load(incomplete)
        check(lenient = true)
        fail()

        check(lenient = false)
        check(lenient = true)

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

        load(null)

        assertNull(check(lenient = true))
        assertFalse(isShown())
    }

    /** The only event of a check without host values, or null. */
    private fun check(lenient: Boolean): ContractEvent? =
        update(RemoteComposeProps(lenient = lenient)).also { assertTrue(it.size <= 1) }.firstOrNull()

    /** Only a shown document tells that a text does not fit its number. */
    private fun isShown(): Boolean {
        val before = props ?: return false
        val events = update(before.copy(namedValues = listOf(HostValue.TextValue("number", "text"))))
        update(before)
        return events.isNotEmpty()
    }

    private fun load(document: PreparedDocument?) {
        content.load(document)
        props = null
    }

    /** As the view does: the first props after a load have none before them. */
    private fun update(next: RemoteComposeProps): List<ContractEvent> {
        val events = content.update(props, next, isLoading = false)
        props = next
        return events
    }

    private fun fail(reason: String = "too many operations"): ErrorEvent? =
        content.errorFor(RcPlayerEvent.PlaybackFailure(reason))

    private fun show(document: PreparedDocument) {
        load(document)
        assertEquals(document.loadEvent(), check(lenient = false))
    }
}
