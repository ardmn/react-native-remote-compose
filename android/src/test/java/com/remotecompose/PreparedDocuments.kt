package com.remotecompose

import com.remotecompose.contract.ErrorCode
import com.remotecompose.contract.ErrorEvent
import ee.schimke.composeai.rcplayer.compose.RcComposeSupportIssue
import ee.schimke.composeai.rcplayer.compose.RcComposeSupportReport
import ee.schimke.composeai.rcplayer.protocol.RcDocument
import ee.schimke.composeai.rcplayer.protocol.RcHeader
import ee.schimke.composeai.rcplayer.protocol.RcNamedVariable
import ee.schimke.composeai.rcplayer.protocol.RcVersion
import ee.schimke.composeai.rcplayer.runtime.RcDocumentCapabilities

/**
 * An empty document with the float variables `number` and `other`, and the player's [issues] with it. The byte
 * length tells the documents' load events apart.
 */
internal fun preparedDocument(byteLength: Int, vararg issues: RcComposeSupportIssue) = PreparedDocument(
    document = RcDocument(header = RcHeader(RcVersion(1, 1, 0)), operations = emptyList()),
    capabilities =
        RcDocumentCapabilities(
            mapOf("USER:number" to RcNamedVariable.FLOAT_TYPE, "USER:other" to RcNamedVariable.FLOAT_TYPE),
            emptySet()
        ),
    support = SupportCheck(RcComposeSupportReport(issues.toList())),
    byteLength = byteLength,
    loadNanos = 800_000_000,
    decodeNanos = 5_000_000
)

/** The error of a document refused for its first operation, [operation], that is "not drawn". */
internal fun refusalOf(operation: String) = ErrorEvent(
    code = ErrorCode.DOCUMENT,
    message = "Document is not renderable by the CMP player: $operation[0]: not drawn"
)
