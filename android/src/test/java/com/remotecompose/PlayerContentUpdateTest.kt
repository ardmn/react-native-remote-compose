package com.remotecompose

import androidx.compose.runtime.snapshots.Snapshot
import com.remotecompose.contract.ContractEvent
import com.remotecompose.contract.ErrorCode
import com.remotecompose.contract.ErrorEvent
import com.remotecompose.contract.Theme
import ee.schimke.composeai.rcplayer.compose.RcComposeSupportIssue
import ee.schimke.composeai.rcplayer.compose.RcComposeSupportSeverity
import ee.schimke.composeai.rcplayer.compose.RcTypefaceLoader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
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

    @Test
    fun `lenient shows and refuses the loaded document`() {
        load(strict, expected = listOf(refusal))

        assertUpdate(strict, lenient, expected = listOf(document.loadEvent()))
        assertUpdate(lenient, strict, expected = listOf(refusal))
    }

    @Test
    fun `lenient leaves the document alone while another one loads`() {
        load(lenient, expected = listOf(document.loadEvent()))

        assertUpdate(lenient, strict, isLoading = true, expected = emptyList())
        assertUpdate(strict, strict.copy(namedValues = text), isLoading = true, expected = listOf(wrongType))
    }

    @Test
    fun `new host values reach the shown document, also while another one loads`() {
        load(lenient, expected = listOf(document.loadEvent()))

        assertUpdate(lenient, lenient.copy(namedValues = text), expected = listOf(wrongType))
        assertUpdate(lenient, lenient.copy(namedValues = text), isLoading = true, expected = listOf(wrongType))
    }

    @Test
    fun `a document gets its host values once when it is shown`() {
        val strictWithText = strict.copy(namedValues = text)
        val lenientWithText = lenient.copy(namedValues = text)
        load(strictWithText, expected = listOf(refusal))

        assertUpdate(strictWithText, lenientWithText, expected = listOf(wrongType, document.loadEvent()))
        assertUpdate(lenientWithText, strict, expected = listOf(refusal))
        assertUpdate(strict, lenientWithText, expected = listOf(wrongType, document.loadEvent()))
    }

    @Test
    fun `a wrong type is reported again only after the value was right or gone`() {
        val wrong = lenient.copy(namedValues = text + HostValue.FloatValue("other", 1.0))
        val otherChanged = lenient.copy(namedValues = text + HostValue.FloatValue("other", 2.0))
        val stillText = lenient.copy(namedValues = listOf(HostValue.TextValue("number", "another text")))
        val right = lenient.copy(namedValues = listOf(HostValue.FloatValue("number", 1.0)))
        load(wrong, expected = listOf(wrongType, document.loadEvent()))

        assertUpdate(wrong, otherChanged, expected = emptyList())
        assertUpdate(otherChanged, stillText, expected = emptyList())
        assertUpdate(stillText, right, expected = emptyList())
        assertUpdate(right, wrong, expected = listOf(wrongType))
        assertUpdate(wrong, lenient, expected = emptyList())
        assertUpdate(lenient, wrong, expected = listOf(wrongType))
    }

    @Test
    fun `another wrong type or another wrong value is reported`() {
        val color = lenient.copy(namedValues = listOf(HostValue.ColorValue("number", argb = 0)))
        val twoWrong = lenient.copy(namedValues = text + HostValue.TextValue("other", "text"))
        load(lenient.copy(namedValues = text), expected = listOf(wrongType, document.loadEvent()))

        assertUpdate(
            lenient.copy(namedValues = text),
            color,
            expected = listOf(wrongTypeOf(name = "number", type = "color"))
        )
        assertUpdate(color, twoWrong, expected = listOf(wrongType, wrongTypeOf(name = "other", type = "string")))
        assertUpdate(lenient.copy(namedValues = text), twoWrong, expected = listOf(wrongTypeOf("other", "string")))
    }

    @Test
    fun `a document refused together with new host values reports only the refusal`() {
        load(lenient, expected = listOf(document.loadEvent()))

        assertUpdate(lenient, strict.copy(namedValues = text), expected = listOf(refusal))
    }

    @Test
    fun `a document that stays shown with another lenient gets the new host values`() {
        val complete = preparedDocument(byteLength = 2)
        content.load(complete)
        assertEquals(listOf(complete.loadEvent()), content.update(previous = null, strict, isLoading = false))

        assertUpdate(strict, lenient.copy(namedValues = text), expected = listOf(wrongType))
    }

    @Test
    fun `a refused document takes no host values`() {
        load(strict, expected = listOf(refusal))

        assertUpdate(strict, strict.copy(namedValues = text), expected = emptyList())
    }

    @Test
    fun `a theme or the same props change nothing for the document`() {
        val props = lenient.copy(namedValues = text)
        load(props, expected = listOf(wrongType, document.loadEvent()))

        assertUpdate(props, props.copy(theme = Theme.DARK), expected = emptyList())
        assertUpdate(props, props.copy(), expected = emptyList())
    }

    @Test
    fun `a new theme leaves the shown document its values while another one loads`() {
        val one = lenient.copy(namedValues = listOf(HostValue.FloatValue("number", 1.0)))
        val valuesOfTheNext = lenient.copy(namedValues = listOf(HostValue.FloatValue("number", 2.0)))
        load(one, expected = listOf(document.loadEvent()))

        val writes =
            stateWritesOf {
                assertUpdate(
                    valuesOfTheNext,
                    valuesOfTheNext.copy(theme = Theme.DARK),
                    isLoading = true,
                    expected = emptyList()
                )
            }

        assertEquals(0, writes)
        assertNotEquals(0, stateWritesOf { assertUpdate(one, valuesOfTheNext, expected = emptyList()) })
    }

    /** How often [block] changes the state that the player is drawn from. */
    private fun stateWritesOf(block: () -> Unit): Int {
        var writes = 0
        Snapshot.observe(writeObserver = { writes++ }, block = block)
        return writes
    }

    private fun wrongTypeOf(name: String, type: String) = ErrorEvent(
        code = ErrorCode.DOCUMENT,
        message = "Named value '$name' ($type) does not match the document's type"
    )

    private fun load(props: RemoteComposeProps, expected: List<ContractEvent>) {
        content.load(document)
        assertEquals(expected, content.update(previous = null, props, isLoading = false))
    }

    private fun assertUpdate(
        previous: RemoteComposeProps,
        next: RemoteComposeProps,
        isLoading: Boolean = false,
        expected: List<ContractEvent>
    ) {
        assertEquals(expected, content.update(previous, next, isLoading))
    }
}
