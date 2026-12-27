package com.remotecompose

import com.remotecompose.contract.Theme
import org.junit.Assert.assertEquals
import org.junit.Test

/** Each change of props, with and without a load in progress, reaches the document in one way. */
class DocumentUpdateTest {
    private val shown =
        RemoteComposeProps(documentUri = "https://x/a.rc", namedValues = listOf(HostValue.IntValue("value", 1)))
    private val values = listOf(HostValue.TextValue("value", "one"))

    @Test
    fun `the first props load their document`() {
        assertUpdate(DocumentUpdate.LOAD, whileLoading = DocumentUpdate.LOAD, previous = null, next = shown)
    }

    @Test
    fun `another source is loaded, whatever else changes`() {
        val other = shown.copy(documentUri = "https://x/b.rc")

        assertUpdate(DocumentUpdate.LOAD, whileLoading = DocumentUpdate.LOAD, next = other)
        assertUpdate(
            DocumentUpdate.LOAD,
            whileLoading = DocumentUpdate.LOAD,
            next = other.copy(lenient = true, namedValues = values)
        )
        assertUpdate(DocumentUpdate.LOAD, whileLoading = DocumentUpdate.LOAD, next = shown.copy(documentUri = null))
    }

    @Test
    fun `lenient checks the loaded document, and leaves the old one alone during a load`() {
        assertUpdate(DocumentUpdate.CHECK, whileLoading = DocumentUpdate.NONE, next = shown.copy(lenient = true))
    }

    @Test
    fun `new host values reach the document on screen, also during a load`() {
        assertUpdate(
            DocumentUpdate.VALUES,
            whileLoading = DocumentUpdate.VALUES,
            next = shown.copy(namedValues = values)
        )
    }

    @Test
    fun `lenient with new host values checks, which sets them too`() {
        assertUpdate(
            DocumentUpdate.CHECK,
            whileLoading = DocumentUpdate.VALUES,
            next = shown.copy(lenient = true, namedValues = values)
        )
    }

    @Test
    fun `a theme or the same props do not touch the document`() {
        assertUpdate(DocumentUpdate.NONE, whileLoading = DocumentUpdate.NONE, next = shown.copy(theme = Theme.DARK))
        assertUpdate(DocumentUpdate.NONE, whileLoading = DocumentUpdate.NONE, next = shown.copy())
    }

    private fun assertUpdate(
        expected: DocumentUpdate,
        whileLoading: DocumentUpdate,
        previous: RemoteComposeProps? = shown,
        next: RemoteComposeProps
    ) {
        assertEquals(expected, next.documentUpdate(previous, isLoading = false))
        assertEquals(whileLoading, next.documentUpdate(previous, isLoading = true))
    }
}
