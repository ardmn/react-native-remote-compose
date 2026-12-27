package com.remotecompose

import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.snapshots.SnapshotStateMap
import com.remotecompose.contract.ContractEvent
import com.remotecompose.contract.ErrorCode
import com.remotecompose.contract.ErrorEvent
import com.remotecompose.contract.Theme
import ee.schimke.composeai.rcplayer.compose.RcComposeSupportIssue
import ee.schimke.composeai.rcplayer.compose.RcComposeSupportSeverity
import ee.schimke.composeai.rcplayer.compose.RcTypefaceLoader
import ee.schimke.composeai.rcplayer.runtime.RcNamedValue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Test

/** What each change of props does to the loaded document, with and without another one loading. */
class PlayerContentUpdateTest {
    private val content = PlayerContent(RcTypefaceLoader.Default)

    /** The player shows it only with `lenient`. */
    private val document =
        preparedDocument(
            byteLength = 1,
            RcComposeSupportIssue(0, "AddMesh2D", "not drawn", RcComposeSupportSeverity.SKIPPABLE)
        )
    private val refusal = refusalOf("AddMesh2D")
    private val wrongType = wrongTypeOf(name = "number", type = "string")

    private val strict = RemoteComposeProps(lenient = false)
    private val lenient = RemoteComposeProps(lenient = true)
    private val text = listOf(HostValue.TextValue("number", "text"))
    private val number = listOf(HostValue.FloatValue("number", 1.0))
    private val anotherNumber = listOf(HostValue.FloatValue("number", 2.0))

    /** The props that the view has: null when a document has just been loaded. */
    private var props: RemoteComposeProps? = null

    /** The state that the host values were last written to: what the player of the document watches. */
    private var playerValues: SnapshotStateMap<*, *>? = null

    @Test
    fun `lenient shows and refuses the loaded document`() {
        load()

        update(strict, expected = listOf(refusal))
        update(lenient, expected = listOf(document.loadEvent()))
        update(strict, expected = listOf(refusal))
    }

    @Test
    fun `lenient leaves the document alone while another one loads`() {
        load()
        update(lenient, expected = listOf(document.loadEvent()))

        startAnotherLoad(lenient)

        update(strict, isLoading = true, expected = emptyList())
        update(strict.copy(namedValues = text), isLoading = true, expected = listOf(wrongType))
    }

    @Test
    fun `the shown document has the last host values and no others`() {
        val both = number + HostValue.FloatValue("other", 2.0)
        load()
        update(lenient.copy(namedValues = both), expected = listOf(document.loadEvent()))
        assertPlayerValues("USER:number" to 1f, "USER:other" to 2f)

        update(lenient.copy(namedValues = number), expected = emptyList())
        assertPlayerValues("USER:number" to 1f)

        update(lenient.copy(namedValues = text), expected = listOf(wrongType))
        assertPlayerValues()
    }

    @Test
    fun `each load has host values of its own, as the player before it still watches the old ones`() {
        load()
        update(lenient.copy(namedValues = number), expected = listOf(document.loadEvent()))
        val valuesBefore = playerValues

        load()
        update(lenient.copy(namedValues = anotherNumber), expected = listOf(document.loadEvent()))

        assertNotSame(valuesBefore, playerValues)
        assertPlayerValues("USER:number" to 2f)
        assertEquals(mapOf("USER:number" to RcNamedValue.FloatValue(1f)), valuesBefore?.toMap())
    }

    @Test
    fun `values given with another source reach the shown document only once they change`() {
        val next = lenient.copy(namedValues = anotherNumber)
        load()
        update(lenient.copy(namedValues = number), expected = listOf(document.loadEvent()))

        startAnotherLoad(next)
        update(next.copy(theme = Theme.DARK), isLoading = true, expected = emptyList())
        assertPlayerValues("USER:number" to 1f)

        update(next.copy(namedValues = text), isLoading = true, expected = listOf(wrongType))
        assertPlayerValues()
    }

    @Test
    fun `a wrong type that came with another source is reported when it reaches the shown document`() {
        val anotherText = listOf(HostValue.TextValue("number", "another text"))
        load()
        update(lenient.copy(namedValues = number), expected = listOf(document.loadEvent()))

        startAnotherLoad(lenient.copy(namedValues = text))

        update(lenient.copy(namedValues = anotherText), isLoading = true, expected = listOf(wrongType))
    }

    @Test
    fun `a document gets its host values once when it is shown`() {
        load()
        update(strict.copy(namedValues = text), expected = listOf(refusal))

        update(lenient.copy(namedValues = text), expected = listOf(wrongType, document.loadEvent()))
        update(strict.copy(namedValues = text), expected = listOf(refusal))
        update(lenient.copy(namedValues = text), expected = listOf(wrongType, document.loadEvent()))
    }

    @Test
    fun `a wrong type is reported again only after the value was right or gone`() {
        val otherIsOne = lenient.copy(namedValues = text + HostValue.FloatValue("other", 1.0))
        val otherIsTwo = lenient.copy(namedValues = text + HostValue.FloatValue("other", 2.0))
        val stillText = lenient.copy(namedValues = listOf(HostValue.TextValue("number", "another text")))
        load()
        update(otherIsOne, expected = listOf(wrongType, document.loadEvent()))

        update(otherIsTwo, expected = emptyList())
        update(stillText, expected = emptyList())
        update(lenient.copy(namedValues = number), expected = emptyList())
        update(stillText, expected = listOf(wrongType))
        update(lenient, expected = emptyList())
        update(stillText, expected = listOf(wrongType))
    }

    @Test
    fun `another wrong type of the same value is reported`() {
        load()
        update(lenient.copy(namedValues = text), expected = listOf(wrongType, document.loadEvent()))

        update(
            lenient.copy(namedValues = listOf(HostValue.ColorValue("number", argb = 0))),
            expected = listOf(wrongTypeOf(name = "number", type = "color"))
        )
    }

    @Test
    fun `the same wrong type of another value is reported`() {
        load()
        update(lenient.copy(namedValues = text), expected = listOf(wrongType, document.loadEvent()))

        update(
            lenient.copy(namedValues = text + HostValue.TextValue("other", "text")),
            expected = listOf(wrongTypeOf(name = "other", type = "string"))
        )
    }

    @Test
    fun `a document refused together with new host values reports only the refusal`() {
        load()
        update(lenient, expected = listOf(document.loadEvent()))

        update(strict.copy(namedValues = text), expected = listOf(refusal))
    }

    @Test
    fun `a document that stays shown with another lenient gets the new host values`() {
        val complete = preparedDocument(byteLength = 2)
        load(complete)
        update(strict, expected = listOf(complete.loadEvent()))

        update(lenient.copy(namedValues = text), expected = listOf(wrongType))
    }

    @Test
    fun `a document that stays shown with another lenient keeps its host values`() {
        val complete = preparedDocument(byteLength = 2)
        load(complete)
        update(strict.copy(namedValues = number), expected = listOf(complete.loadEvent()))
        val valuesBefore = playerValues

        update(lenient.copy(namedValues = number), expected = emptyList())
        assertPlayerValues("USER:number" to 1f)
        update(lenient.copy(namedValues = anotherNumber), expected = emptyList())
        assertPlayerValues("USER:number" to 2f)

        // The player watches the map it was given.
        assertSame(valuesBefore, playerValues)
    }

    @Test
    fun `a refused document takes no host values`() {
        load()
        update(strict, expected = listOf(refusal))

        update(strict.copy(namedValues = text), expected = emptyList())
    }

    @Test
    fun `a theme or the same props change nothing for the document`() {
        load()
        update(lenient.copy(namedValues = text), expected = listOf(wrongType, document.loadEvent()))

        update(lenient.copy(namedValues = text, theme = Theme.DARK), expected = emptyList())
        update(lenient.copy(namedValues = text, theme = Theme.DARK), expected = emptyList())
    }

    private fun wrongTypeOf(name: String, type: String) = ErrorEvent(
        code = ErrorCode.DOCUMENT,
        message = "Named value '$name' ($type) does not match the document's type"
    )

    private fun load(loaded: PreparedDocument = document) {
        content.load(loaded)
        props = null
    }

    /** The view keeps the props of another source for the end of its load. */
    private fun startAnotherLoad(next: RemoteComposeProps) {
        props = next
    }

    private fun update(next: RemoteComposeProps, isLoading: Boolean = false, expected: List<ContractEvent>) {
        var events = emptyList<ContractEvent>()
        Snapshot.observe(writeObserver = { if (it is SnapshotStateMap<*, *>) playerValues = it }) {
            events = content.update(props, next, isLoading)
        }
        props = next
        assertEquals(expected, events)
    }

    private fun assertPlayerValues(vararg expected: Pair<String, Float>) {
        assertEquals(expected.toMap().mapValues { RcNamedValue.FloatValue(it.value) }, playerValues?.toMap())
    }
}
