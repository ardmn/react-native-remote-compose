package com.remotecompose

import com.remotecompose.contract.Theme

/** Where a document comes from. */
internal sealed interface DocumentSource {
    data class Base64(val encoded: String) : DocumentSource

    /** AndroidX authoring JSON, converted on the device. */
    data class Json(val json: String) : DocumentSource

    /** [headers] are flattened as `[name, value, name, value, …]`, as the spec sends them. */
    data class Uri(val uri: String, val headers: List<String>) : DocumentSource
}

/** The view's props, as one immutable value: staged one setter at a time, applied together. */
internal data class RemoteComposeProps(
    val documentBase64: String? = null,
    val documentUri: String? = null,
    val documentHeaders: List<String> = emptyList(),
    val documentJson: String? = null,
    val namedValues: List<HostValue> = emptyList(),
    val theme: Theme = Theme.DEFAULT,
    val lenient: Boolean = false
) {
    /** The document to show, by the spec's priority: base64, then JSON, then uri; null for none. */
    val source: DocumentSource?
        get() = when {
            !documentBase64.isNullOrEmpty() -> DocumentSource.Base64(documentBase64)
            !documentJson.isNullOrEmpty() -> DocumentSource.Json(documentJson)
            !documentUri.isNullOrEmpty() -> DocumentSource.Uri(documentUri, documentHeaders)
            else -> null
        }

    /**
     * What to do about the document when these props replace [previous], the first of its values that
     * applies. While a load runs, the props belong to the document being loaded, which takes them
     * when it ends; only new host values also go to the one still on screen.
     */
    fun documentUpdate(previous: RemoteComposeProps?, isLoading: Boolean): DocumentUpdate = when {
        previous == null || source != previous.source -> DocumentUpdate.LOAD
        lenient != previous.lenient && !isLoading -> DocumentUpdate.CHECK
        namedValues != previous.namedValues -> DocumentUpdate.VALUES
        else -> DocumentUpdate.NONE
    }
}

/** How a change of props reaches the document. */
internal enum class DocumentUpdate {
    /** Load the source. */
    LOAD,

    /** Check the loaded document again with the new `lenient`, and set the host values. */
    CHECK,

    /** Set the host values of the shown document. */
    VALUES,
    NONE
}
